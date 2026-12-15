import {test} from 'node:test';
import assert from 'node:assert/strict';
import {deadline,unlimitedRequests,requestTransport,retryDelay,retryDecision,recoveringTransport,withRequestOwner} from '../../../termux-ui/src/main/assets/ide/agent/request-policy.mjs';

test('unset deadlines survive a day; explicit and large deadlines do not overflow',t=>{
  t.mock.timers.enable({apis:['setTimeout','Date'],now:0});let hits=0;
  deadline(0,()=>hits++);t.mock.timers.tick(86400000);assert.equal(hits,0);
  deadline(1,()=>hits++);t.mock.timers.tick(1000);assert.equal(hits,1);
  deadline(2147484,()=>hits++);t.mock.timers.tick(2147483647);assert.equal(hits,1);t.mock.timers.tick(353);assert.equal(hits,2);
});
test('SDK zero bypasses its immediate timer while retaining cancellation and dispatcher',async()=>{
  class Client{fetchWithTimeout(){throw new Error('SDK timer should not run');}}
  const dispatcher={};unlimitedRequests(Client,dispatcher);let received;
  const client=new Client();client.fetch=async(url,init)=>{received=init;return 'ok';};const user=new AbortController(),sdk=new AbortController();
  assert.equal(await client.fetchWithTimeout('http://fixture',{signal:user.signal},0,sdk),'ok');assert.equal(received.dispatcher,dispatcher);assert.equal(received.signal.aborted,false);user.abort();assert.equal(received.signal.aborted,true);
});
test('optional API budget covers stream completion, not only response headers',async()=>{
  let received;const transport=(m,c,options)=>{received=options;const done=new Promise(resolve=>options.signal.addEventListener('abort',()=>resolve('aborted'),{once:true}));return {result:()=>done};};
  const stream=requestTransport(transport,1)({},{});assert.equal(received.timeoutMs,0);assert.equal(received.signal.aborted,false);assert.equal(await stream.result(),'aborted');assert.match(received.signal.reason.message,/超时/);
});
test('unlimited requests still honor manual stop',async()=>{
  const user=new AbortController();let signal;
  const stream=requestTransport((m,c,o)=>{signal=o.signal;const done=new Promise(resolve=>signal.addEventListener('abort',()=>resolve(),{once:true}));return {result:()=>done};})({}, {}, {signal:user.signal});
  assert.equal(signal.aborted,false);user.abort();await stream.result();assert.equal(signal.aborted,true);
});

// The same public stream contract used by pi-ai; no SSE parser in the adapter.
function eventStream(){
  const queue=[];let wake,finish,ended=false;const result=new Promise(resolve=>finish=resolve);
  return {push(e){queue.push(e);if(e.type==='done'||e.type==='error'){ended=true;finish(e.message??e.error);}wake?.();},end(){ended=true;wake?.();},result:()=>result,
    async *[Symbol.asyncIterator](){while(queue.length||!ended){if(queue.length)yield queue.shift();else await new Promise(resolve=>wake=resolve);}}};
}
const message=(text='',stopReason='stop')=>({role:'assistant',content:text?[{type:'text',text}]:[],stopReason,usage:{input:1,output:2,totalTokens:3,cost:{total:0}}});
function response(events){const s=eventStream();queueMicrotask(()=>{for(const e of events)s.push(e);s.end();});return s;}
const fail=(text='terminated')=>({type:'error',error:{...message('','error'),errorMessage:text}});
test('backoff is bounded, jittered, overflow-safe and respects server headers',()=>{
  assert.deepEqual([1,2,3,4,5,6,2000].map(n=>retryDelay(n,{},()=>.5)),[2000,4000,8000,16000,32000,60000,60000]);
  assert.equal(retryDelay(1,{},()=>0),1600);assert.equal(retryDelay(6,{},()=>1),60000);
  assert.equal(retryDelay(2,{'retry-after':'120','retry-after-ms':'130000'},()=>0),130000);
  assert.equal(retryDelay(1,{'retry-after':'Thu, 01 Jan 1970 00:02:00 GMT'},()=>.5,0),120000);
  for(const value of ['-1','NaN','Infinity','1e999','nonsense'])assert.equal(retryDelay(1,{'retry-after':value},()=>.5),2000);
});
test('only transient failures retry; quota, TLS and cancellation win over generic errors',()=>{
  for(const status of [408,429,500,502,503,504])assert.equal(retryDecision(message('','error'),{status}).retry,true);
  for(const status of [400,401,403,404,422,501])assert.equal(retryDecision(message('','error'),{status}).retry,false);
  assert.equal(retryDecision({...message('','error'),errorMessage:'Connection error.'}).retry,true);
  assert.equal(retryDecision({...message('','error'),errorMessage:'terminated'}).retry,true);
  assert.equal(retryDecision({...message('','error'),errorMessage:'example code contains 500'}).retry,false);
  assert.equal(retryDecision({...message('','error'),errorMessage:'fetch failed'},{error:{cause:{code:'CERT_HAS_EXPIRED'}}}).retry,false);
  assert.equal(retryDecision({...message('','error'),errorMessage:'Connection error.'},{error:{cause:{code:'ENOTFOUND'}}}).retry,false);
  assert.equal(retryDecision(message('','error'),{status:429,code:'insufficient_quota'}).retry,false);
  assert.equal(retryDecision(message('','aborted'),{timedOut:true}).retry,true);
  assert.equal(retryDecision(message('','aborted'),{cancelled:true,timedOut:true}).retry,false);
});
test('temporary failures stay in one logical stream and retry without a count limit',async()=>{
  let count=0,logical=0;const waits=[],states=[];
  const transport=(m,c,o)=>{assert.equal(o.maxRetries,0);assert.equal(o.timeoutMs,0);count++;return count<10?response([fail()]):response([{type:'start',partial:message()},{type:'text_delta',delta:'ok',contentIndex:0,partial:message('ok')},{type:'done',message:message('ok')}]);};
  const stream=recoveringTransport(transport,eventStream,{onRequest:()=>logical++,onState:e=>states.push(e),sleep:async ms=>waits.push(ms),random:()=>.5})({},{});
  const events=[];for await(const e of stream)events.push(e);
  assert.equal(count,10);assert.equal(logical,1);assert.equal(events.filter(e=>e.type==='start').length,1);assert.equal(events.filter(e=>e.type==='error').length,0);
  assert.equal((await stream.result()).content[0].text,'ok');assert.equal(waits.length,9);assert.equal(waits.at(-1),60000);
  assert.equal(new Set(states.map(e=>e.request_id)).size,1);
});
test('stream restart replaces the partial slot and retains failed-attempt usage',async()=>{
  let n=0;const states=[],original={messages:[{role:'user',content:'image prompt'}]};
  const transport=(m,c)=>{assert.equal(c,original);n++;const partial=message(n===1?'discarded table':'new table');return response([{type:'start',partial},{type:'text_delta',delta:partial.content[0].text,contentIndex:0,partial},n===1?{...fail(),error:{...fail().error,usage:partial.usage}}:{type:'done',message:partial}]);};
  const stream=recoveringTransport(transport,eventStream,{sleep:async()=>{},onState:e=>states.push(e)})({},original);
  const events=[];for await(const e of stream)events.push(e);
  assert.equal(events.filter(e=>e.type==='start').length,1);assert.equal(events.filter(e=>e.type==='done').length,1);
  assert.equal((await stream.result()).content[0].text,'new table');assert.equal((await stream.result()).usage.totalTokens,3);assert.equal((await stream.result()).retryUsage.totalTokens,3);
  assert.equal(states.filter(e=>e.phase==='waiting').length,1);assert.equal(original.messages.length,1);
});
test('stop cancels backoff and prevents the next network attempt',async()=>{
  const stop=new AbortController();let count=0;
  const stream=recoveringTransport(()=>{count++;return response([fail()]);},eventStream,{onState:e=>{if(e.phase==='waiting')stop.abort();}})({}, {}, {signal:stop.signal});
  for await(const e of stream){}assert.equal(count,1);assert.equal((await stream.result()).stopReason,'aborted');
});
test('per-attempt timeout retries but caller cancellation never retries',async()=>{
  let count=0;
  const transport=(m,c,o)=>{count++;if(count===2)return response([{type:'done',message:message('recovered')}]);const s=eventStream();o.signal.addEventListener('abort',()=>{s.push({...fail(),error:{...message('','aborted'),errorMessage:'Request was aborted'}});s.end();},{once:true});return s;};
  const stream=recoveringTransport(transport,eventStream,{seconds:1,sleep:async()=>{}})({},{});
  for await(const e of stream){}assert.equal(count,2);assert.equal((await stream.result()).content[0].text,'recovered');
});
test('a terminal error is delivered once and no failed tool call is finalized',async()=>{
  let attempts=0;const stream=recoveringTransport(()=>{attempts++;return response([fail('401 unauthorized')]);},eventStream,{sleep:async()=>assert.fail('must not retry')})({},{});
  const events=[];for await(const e of stream)events.push(e);assert.equal(attempts,1);assert.equal(events.filter(e=>e.type==='error').length,1);
});
test('transport status and quota metadata are isolated across concurrent owners',async()=>{
  class Client{fetchWithTimeout(){throw new Error('unexpected timeout');}}
  unlimitedRequests(Client,{});
  const waits=[],owners=[],counts=new Map();const client=new Client();
  client.fetch=async name=>new Response(JSON.stringify({error:{message:'limit reached',code:name==='quota'?'insufficient_quota':'rate_limit'}}),{status:429,headers:{'retry-after':'75'}});
  const transport=(model,context,options)=>{
    const s=eventStream();void(async()=>{
      const n=(counts.get(model.id)||0)+1;counts.set(model.id,n);
      if(n===1){await client.fetchWithTimeout(model.id,{signal:options.signal},0,new AbortController());s.push(fail('429 limit reached'));}
      else s.push({type:'done',message:message(model.id)});s.end();
    })();return s;
  };
  const run=recoveringTransport(transport,eventStream,{onRequest:owner=>owners.push(owner.id),sleep:async ms=>waits.push(ms)});
  const quota=withRequestOwner({id:'quota-owner'},()=>run({id:'quota'},{})),temporary=withRequestOwner({id:'temporary-owner'},()=>run({id:'temporary'},{}));
  const drain=async s=>{for await(const e of s){}return s.result();};
  const results=await Promise.all([drain(quota),drain(temporary)]);
  assert.equal(counts.get('quota'),1);assert.equal(counts.get('temporary'),2);assert.equal(results[0].stopReason,'error');assert.equal(results[1].stopReason,'stop');assert.deepEqual(waits,[75000]);assert.deepEqual(owners,['quota-owner','temporary-owner']);
});
test('overflow is passed unchanged to SDK compaction and retry budgets count logical requests',async()=>{
  let requests=0,wire=0;const run=recoveringTransport(()=>{wire++;return response([fail('maximum context length')]);},eventStream,{onRequest:()=>{if(++requests>1)throw new Error('logical request limit');},isOverflow:()=>true,sleep:async()=>assert.fail('overflow must not retry')});
  for(let i=0;i<2;i++){const stream=run({},{});for await(const e of stream){}assert.equal((await stream.result()).stopReason,'error');}
  assert.equal(wire,1);assert.equal(requests,2);
});
