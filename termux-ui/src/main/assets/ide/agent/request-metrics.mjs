import {createHash} from 'node:crypto';
const integer=n=>Number.isSafeInteger(n)&&n>=0?n:null;
export const usageIdentity=(model,options)=>createHash('sha256').update(JSON.stringify([model?.baseUrl,model?.id,options?.apiKey])).digest('hex');
export function attemptMetrics({request_id,attempt,purpose='main',now=()=>performance.now(),prefixes,identity}){
  const start=now(),value={type:'request_metrics',request_id,attempt,purpose,first_response_ms:null,first_text_ms:null,
    first_thinking_ms:null,first_tool_ms:null,reasoning_tokens:null,request_prefix:null,
    client_request_id:null,provider_completion_id:null,image_count:null,image_tokens:null,
    input_tokens:null,output_tokens:null,cache_read_tokens:null,cache_write_tokens:null};
  const elapsed=()=>Math.max(0,Math.round(now()-start));
  const delta=(text,body=false)=>{if(typeof text!=='string'||!text.length)return;
    value.first_response_ms??=elapsed();if(body)value.first_text_ms??=elapsed();};
  const meaningful=(text,kind)=>{delta(text,kind==='text');if(typeof text==='string'&&text.length){
    if(kind==='thinking')value.first_thinking_ms??=elapsed();
    if(kind==='tool')value.first_tool_ms??=elapsed();
  }};
  return {value,delta,
    request(payload){
      value.client_request_id=request_id+'-'+attempt;
      if(Array.isArray(payload.messages)){
        value.image_count=0;
        for(const message of payload.messages){
          if(!Array.isArray(message?.content))continue;
          for(const part of message.content)if(part?.type==='image_url'&&typeof part.image_url?.url==='string')value.image_count++;
        }
      }
      if(prefixes)value.request_prefix=prefixes.observe(identity,payload,{request_id,attempt});
      return value.client_request_id;
    },
    chunk(chunk){
      if(value.provider_completion_id===null&&typeof chunk?.id==='string'&&
        /^chatcmpl-[A-Za-z0-9_-]{1,96}$/.test(chunk.id))value.provider_completion_id=chunk.id;
      for(const choice of chunk?.choices??[]){const d=choice.delta;
        meaningful(d?.content,'text');meaningful(d?.reasoning_content,'thinking');meaningful(d?.reasoning,'thinking');meaningful(d?.thinking,'thinking');
        for(const call of d?.tool_calls??[])meaningful(call.function?.arguments,'tool');
      }
      const raw=chunk?.usage;if(!raw||typeof raw!=='object')return;
      value.input_tokens=integer(raw.prompt_tokens);value.output_tokens=integer(raw.completion_tokens);
      const imageTokens=integer(raw.prompt_tokens_details?.image_tokens);
      value.image_tokens=value.input_tokens!==null&&imageTokens!==null&&imageTokens<=value.input_tokens?imageTokens:null;
      const reasoning=integer(raw.completion_tokens_details?.reasoning_tokens);
      value.reasoning_tokens=value.output_tokens!==null&&reasoning!==null&&reasoning<=value.output_tokens?reasoning:null;
      const cached=integer(raw.prompt_tokens_details?.cached_tokens??raw.prompt_cache_hit_tokens);
      const written=integer(raw.prompt_tokens_details?.cache_write_tokens);
      value.cache_write_tokens=written;
      value.cache_read_tokens=cached===null?null:written>0?Math.max(0,cached-written):cached;
      if(value.input_tokens===null||cached>value.input_tokens||written>value.input_tokens){value.cache_read_tokens=null;value.cache_write_tokens=null;}
    },
    event(event){if(['text_delta','thinking_delta','toolcall_delta'].includes(event.type))meaningful(event.delta,event.type==='text_delta'?'text':event.type==='thinking_delta'?'thinking':'tool');},
    finish(status){return {...value,status,elapsed_ms:elapsed(),uncached_input_tokens:
      value.input_tokens!==null&&value.cache_read_tokens!==null?value.input_tokens-value.cache_read_tokens:null};}
  };
}
// A capability refusal is short-lived; successful model-window metadata has no such TTL.
export function usageCapabilities(now=()=>performance.now()){
  const refused=new Map();
  return {omit(identity){const until=refused.get(identity);if(until===undefined)return false;if(until>now())return true;refused.delete(identity);return false;},
    refuse(identity){refused.delete(identity);refused.set(identity,now()+300000);while(refused.size>64)refused.delete(refused.keys().next().value);}};
}
export function refusesUsage(message,metadata){
  const status=metadata.status??Number(String(message?.errorMessage??'').match(/^(?:Error:\s*)?(400|422)\b/)?.[1]);
  const text=String(message?.errorMessage??'');
  return !metadata.cancelled&&!metadata.timedOut&&[400,422].includes(status)&&metadata.metrics.value.first_response_ms===null&&
    /\b(?:stream_options|include_usage)\b/i.test(text)&&/unsupported|not supported|does not support|unrecognized|unknown (?:parameter|field)|not permitted|extra (?:inputs|fields).*not permitted/i.test(text)&&
    !/context_length_exceeded|insufficient_quota|quota_exceeded/i.test(text);
}
