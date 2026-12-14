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
  const original=OpenAI.prototype.fetchWithTimeout;
  if(typeof original!=='function')throw new Error('OpenAI SDK 超时适配接口已变化');
  OpenAI.prototype.fetchWithTimeout=function(url,init,ms,controller){
    if(ms!==0)return original.call(this,url,init,ms,controller);
    const signal=init?.signal?AbortSignal.any([init.signal,controller.signal]):controller.signal;
    return this.fetch.call(undefined,url,{...init,signal,dispatcher});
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
