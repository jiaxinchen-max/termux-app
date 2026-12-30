import {AsyncLocalStorage} from 'node:async_hooks';
import {randomUUID} from 'node:crypto';
import {attemptMetrics,usageIdentity,usageCapabilities,refusesUsage} from './request-metrics.mjs';
import {requestPrefixes} from './request-prefix.mjs';
const capabilities=usageCapabilities();
import {thinkingBudget,correctionContext} from './reasoning-budget.mjs';

// Scoped to one provider attempt, including concurrent read-only agents.
const requestScope=new AsyncLocalStorage();
const requestOwner=new AsyncLocalStorage();
export const withRequestOwner=(owner,run)=>requestOwner.run(owner,run);
/** Isolated maintenance calls need HTTP status/Retry-After without joining a main attempt. */
export async function withResponseMetadata(run,{model,options={},onMetrics=()=>{},purpose='summary'}={}){
  const request_id=randomUUID(),identity=usageIdentity(model,options),prefixes=requestPrefixes();let downgraded=false;
  for(let attempt=0;;attempt++){
    const metadata={omitUsage:capabilities.omit(identity),metrics:attemptMetrics({request_id,attempt,purpose,prefixes,identity})};
    const response=await requestScope.run(metadata,run);
    await metadata.details;
    metadata.cancelled=!!options.signal?.aborted;
    onMetrics(metadata.metrics.finish(metadata.cancelled?'aborted':response.stopReason??'error'));
    if(!downgraded&&!metadata.omitUsage&&response.stopReason==='error'&&refusesUsage(response,metadata)){
      capabilities.refuse(identity);downgraded=true;options.onCompatibilityRetry?.();continue;
    }
    return {response,metadata};
  }
}
async function errorCode(response){
  const reader=response.clone().body?.getReader();if(!reader)return '';
  const chunks=[];let size=0;
  try{
    while(size<=16384){const {value,done}=await reader.read();if(done)break;size+=value.length;if(size>16384)return '';chunks.push(Buffer.from(value));}
    const value=JSON.parse(Buffer.concat(chunks).toString('utf8'));return [value?.error?.code,value?.error?.type].filter(v=>typeof v==='string').join(' ').slice(0,256);
  }catch{return '';}
  finally{void reader.cancel().catch(()=>{});}
}

/** Zero means no timer, including SDK requests and streamed response bodies. */
export function deadline(seconds,expire){
  if(!Number.isSafeInteger(seconds)||seconds<0)throw new Error('超时时间无效');
  if(!seconds)return ()=>{};
  const until=Date.now()+seconds*1000;let timer;
  function tick(){const remaining=until-Date.now();if(remaining<=0)expire();else timer=setTimeout(tick,Math.min(remaining,2147483647));}
  tick();return ()=>clearTimeout(timer);
}

/** The pinned OpenAI client treats 0 as an immediate timer, rather than unlimited.
 * Adapt just that method without changing upstream files or replacing its SSE parser.
 * The private dispatcher disables Undici's separate connect/header/body deadlines.
 */
export function unlimitedRequests(OpenAI,dispatcher){
  // Observe the client's already-parsed stream. The pinned SDK still owns SSE parsing.
  const post=OpenAI.prototype.post;
  if(typeof post==='function')OpenAI.prototype.post=function(path,options){
    const metadata=requestScope.getStore();
    if(!metadata||path!=='/chat/completions'||!options?.body?.stream)return post.call(this,path,options);
    const body={...options.body};
    if(metadata.omitUsage)delete body.stream_options;
    else body.stream_options={...body.stream_options,include_usage:true};
    const traceId=metadata.metrics.request(body);
    const headers={...options.headers,'X-Client-Request-Id':traceId};
    const request=post.call(this,path,{...options,body,headers}),withResponse=request.withResponse.bind(request);
    request.withResponse=async()=>{
      const result=await withResponse(),source=result.data;
      if(!source?.[Symbol.asyncIterator])throw new Error('OpenAI SDK 流适配接口已变化');
      return {...result,data:{async *[Symbol.asyncIterator](){for await(const chunk of source){if(!options.signal?.aborted)metadata.metrics?.chunk(chunk);yield chunk;}}}};
    };
    return request;
  };
  const original=OpenAI.prototype.fetchWithTimeout;
  if(typeof original!=='function')throw new Error('OpenAI SDK 超时适配接口已变化');
  OpenAI.prototype.fetchWithTimeout=function(url,init,ms,controller){
    const metadata=requestScope.getStore();
    const signal=init?.signal?AbortSignal.any([init.signal,controller.signal]):controller.signal;
    const result=ms!==0?original.call(this,url,init,ms,controller):this.fetch.call(undefined,url,{...init,signal,dispatcher});
    if(!metadata)return result;
    return Promise.resolve(result).then(response=>{
      metadata.status=response.status;metadata.headers={'retry-after':response.headers?.get('retry-after'),'retry-after-ms':response.headers?.get('retry-after-ms')};
      if(response.status>=400)metadata.details=errorCode(response).then(code=>{metadata.code=code;});
      return response;
    },error=>{metadata.error=error;throw error;});
  };
}

export function retryDelay(retry,headers={},random=Math.random,wallNow=Date.now()){
  const base=Math.min(60000,2000*2**Math.min(5,Math.max(0,retry-1)));
  let delay=Math.min(60000,Math.round(base*(.8+.4*random())));
  for(const name of ['retry-after','retry-after-ms']){
    const raw=headers[name];if(typeof raw!=='string'||!raw.trim())continue;
    const number=Number(raw);let value;
    if(Number.isFinite(number)&&number>=0)value=number*(name==='retry-after'?1000:1);
    else if(name==='retry-after'&&/^[A-Za-z]{3},/.test(raw))value=Date.parse(raw)-wallNow;
    if(Number.isFinite(value)&&value>=0&&value<=Number.MAX_SAFE_INTEGER)delay=Math.max(delay,value);
  }
  return delay;
}
export function explicitContextOverflow(message,metadata={}){
  const text=String(message?.errorMessage??''),status=metadata.status;
  return !metadata.cancelled&&(!status||[400,413,422].includes(status))&&message?.stopReason==='error'&&
    /context_length_exceeded|context.{0,25}(?:exceed|too long|limit)|maximum.{0,20}(?:context|input).{0,20}(?:length|tokens)|prompt.{0,20}(?:long|exceed)|too many tokens|input.{0,25}(?:exceed|too long)/i.test(text)&&
    !/unsupported|unknown parameter|unrecognized parameter|invalid (?:parameter|value)|insufficient_quota|quota_exceeded/i.test(text);
}
export function retryDecision(message,metadata={}){
  if(metadata.cancelled)return {retry:false,reason:'已停止'};
  const text=String(message?.errorMessage||''),codes=[metadata.code];let error=metadata.error;
  for(let i=0;error&&i<6;i++,error=error.cause)codes.push(error.code);
  const details=codes.filter(Boolean).join(' ');
  if(/insufficient_quota|quota_exceeded|billing_hard_limit|CERT_|CERTIFICATE|UNABLE_TO_VERIFY|ERR_TLS|DEPTH_ZERO_SELF_SIGNED|ENOTFOUND|ERR_INVALID_URL|EPROTO/i.test(details+' '+text))return {retry:false,reason:'模型配置或额度错误'};
  if(metadata.timedOut)return {retry:true,reason:'模型 API 响应超时'};
  if(message?.stopReason==='aborted')return {retry:false,reason:'已停止'};
  const status=metadata.status>=400?metadata.status:Number(text.match(/^(?:Error:\s*)?(\d{3})\b/)?.[1]);
  if(status)return {retry:[408,429,500,502,503,504].includes(status),reason:'模型服务暂不可用（HTTP '+status+'）'};
  const network=/ECONNREFUSED|ECONNRESET|EAI_AGAIN|ENETUNREACH|EHOSTUNREACH|ETIMEDOUT|UND_ERR_(?:SOCKET|CONNECT_TIMEOUT|HEADERS_TIMEOUT|BODY_TIMEOUT)/.test(details)||
    /^(?:connection error\.?|fetch failed|terminated)$|network.?error|connection.?(?:refused|lost|reset)|socket hang up|other side closed|upstream.?connect|reset before headers|ended without|http2 request did not get a response|websocket.?(?:closed|error)|timed? out|timeout|overloaded|service.?unavailable/i.test(text);
  return {retry:network,reason:network?'模型连接暂时中断':'模型请求失败'};
}
export function retrySleep(ms,signal){
  return new Promise((resolve,reject)=>{
    let timer;const until=performance.now()+ms;
    const finish=error=>{clearTimeout(timer);signal?.removeEventListener('abort',abort);error?reject(error):resolve();};
    const abort=()=>finish(new Error('已停止'));
    const tick=()=>{const remaining=until-performance.now();if(remaining<=0)finish();else timer=setTimeout(tick,Math.min(remaining,2147483647));};
    if(signal?.aborted){abort();return;}signal?.addEventListener('abort',abort,{once:true});tick();
  });
}
function addUsage(total,usage){
  if(!usage)return;
  for(const [key,value] of Object.entries(usage))if(typeof value==='number'&&Number.isFinite(value))total[key]=(total[key]||0)+value;
  total.cost??={};for(const [key,value] of Object.entries(usage.cost||{}))if(typeof value==='number'&&Number.isFinite(value))total.cost[key]=(total.cost[key]||0)+value;
}

/** One logical SDK response, many abortable attempts. SDK alone parses SSE and executes tools. */
export function recoveringTransport(transport,createStream,{seconds=0,onState=()=>{},onRequest=()=>{},sleep=retrySleep,random=Math.random,isOverflow=()=>false,reasoning=()=>({seconds:0,task:{corrections:0}}),budgetFactory=thinkingBudget,onMetrics=()=>{},onOverflow=()=>{}}={}){
  const mainPrefixes=requestPrefixes(),children=new WeakMap();
  return(model,context,options={})=>{
    const output=createStream(),request_id=randomUUID(),usage={},owner=requestOwner.getStore();let started=false,last;
    if(owner&&!children.has(owner))children.set(owner,requestPrefixes());
    const prefixes=owner?children.get(owner):mainPrefixes;
    let activeController,budget,exhausted=false,corrected=false,downgraded=false,networkRetries=0,currentContext=context;
    const identity=usageIdentity(model,options);
    const state=event=>onState(event,owner);
    const failure=(error,reason='error')=>({...last,role:'assistant',api:model.api,provider:model.provider,model:model.id,content:last?.content||[],timestamp:Date.now(),stopReason:reason,errorMessage:String(error?.message||error),usage:last?.usage||{}});
    // Keep failed-attempt accounting separate: SDK uses the final input usage to
    // estimate context size, so summing retries there would trigger false compaction.
    const final=(message,type)=>{const value={...message,...(corrected?{reasoningCorrection:1}:{}),...(Object.keys(usage).length?{retryUsage:usage}:{})};output.push(type==='done'?{type:'done',reason:value.stopReason,message:value}:{type:'error',reason:value.stopReason,error:value});output.end();};
    void(async()=>{
      try{
        onRequest(owner);
        const protection=reasoning(owner);
        const newBudget=()=>budgetFactory(protection.seconds,()=>{exhausted=true;activeController?.abort(new Error('可见思考预算已用尽'));});
        budget=newBudget();
        for(let attempt=0;;attempt++){
          if(options.signal?.aborted){final(failure('已停止','aborted'),'error');return;}
          const metadata={omitUsage:capabilities.omit(identity),metrics:attemptMetrics({request_id,attempt,purpose:owner?'subagent':'main',prefixes,identity})};let terminal;
          state({type:'request_state',phase:'attempt',request_id,attempt,correction:corrected?1:0});
          activeController=new AbortController();
          const signal=options.signal?AbortSignal.any([options.signal,activeController.signal]):activeController.signal;
          const once=requestTransport(transport,seconds,()=>{metadata.timedOut=true;});
          try{
            const stream=requestScope.run(metadata,()=>once(model,currentContext,{...options,signal,maxRetries:0}));
            for await(const event of stream){
              if(!options.signal?.aborted&&!exhausted)metadata.metrics.event(event);
              if(event.type==='error'||event.type==='done'){terminal=event;last=event.message??event.error;break;}
              if(options.signal?.aborted||exhausted)continue;
              budget.observe(event);
              if(exhausted)continue;
              if(event.partial)last=event.partial;
              if(event.type==='start'){
                state({type:'request_state',phase:'connected',request_id,attempt});
                if(started)output.push({type:'text_start',contentIndex:0,partial:event.partial});
                else{started=true;output.push(event);}
              }else output.push(event);
            }
            if(!terminal)last=failure('stream ended without final response');
          }catch(error){last=failure(error);metadata.error??=error;}
          finally{budget.pause();activeController=undefined;}
          await metadata.details;
          metadata.cancelled=!!options.signal?.aborted;
          onMetrics(metadata.metrics.finish(metadata.cancelled?'aborted':exhausted?'correcting':last?.stopReason??'error'),owner);
          if(metadata.cancelled){final({...last,stopReason:'aborted',errorMessage:'已停止'},'error');return;}
          if(exhausted){
            addUsage(usage,last?.usage);
            // This allowance belongs to the user turn, shared with read-only children.
            if(protection.task.corrections>=1){
              const reason='思考时限再次用尽，自动纠偏额度已用完。工程进度已保留，请调整要求或模型后继续。';
              state({type:'request_state',phase:'paused',request_id,attempt,reason});
              // An aborted marker also prevents SDK auto-compaction from resuming a paused turn.
              last=undefined;final({...failure(reason,'aborted'),reasoningBudgetExhausted:true},'error');return;
            }
            protection.task.corrections++;corrected=true;
            state({type:'request_state',phase:'correcting',request_id,attempt,reason:'思考时限已到，正在更换策略继续（1/1）'});
            currentContext=correctionContext(context);last=undefined;networkRetries=0;
            budget.dispose();exhausted=false;budget=newBudget();continue;
          }
          if(terminal?.type==='done'){last={...last,providerInputTokens:metadata.metrics.value.input_tokens};final(last,'done');return;}
          const overflow=isOverflow(last,model);
          if(overflow&&explicitContextOverflow(last,metadata))onOverflow({type:'context_overflow',request_id,attempt},owner);
          if(!overflow&&!downgraded&&!metadata.omitUsage&&refusesUsage(last,metadata)){
            capabilities.refuse(identity);downgraded=true;addUsage(usage,last?.usage);last=undefined;
            state({type:'request_state',phase:'waiting',request_id,attempt,retry:++networkRetries,delay_ms:0,reason:'服务不支持流式用量，移除可选字段后重试'});continue;
          }
          const decision=overflow?{retry:false}:retryDecision(last,metadata);
          if(!decision.retry){final(last,'error');return;}
          addUsage(usage,last.usage);last=undefined;
          const retry=++networkRetries,delay_ms=retryDelay(retry,metadata.headers,random);
          state({type:'request_state',phase:'waiting',request_id,attempt,retry,delay_ms,reason:decision.reason});
          await sleep(delay_ms,options.signal);
        }
      }catch(error){final(failure(error,options.signal?.aborted?'aborted':'error'),'error');}
      finally{budget?.dispose();}
    })();
    return output;
  };
}

export function requestTransport(transport,seconds=0,onTimeout=()=>{}){
  return(model,context,options)=>{
    const controller=new AbortController();
    const signal=options?.signal?AbortSignal.any([options.signal,controller.signal]):controller.signal;
    const cancel=deadline(seconds,()=>{onTimeout();controller.abort(new Error('模型 API 响应超时'));});
    try{
      const stream=transport(model,context,{...options,signal,timeoutMs:0});
      void stream.result().finally(cancel).catch(()=>{});return stream;
    }catch(error){cancel();throw error;}
  };
}
