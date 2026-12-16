import {test} from 'node:test';
import assert from 'node:assert/strict';
import {deadline,unlimitedRequests,requestTransport,retryDelay,retryDecision,recoveringTransport,withRequestOwner,withResponseMetadata} from '../../../termux-ui/src/main/assets/ide/agent/request-policy.mjs';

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
test('maintenance HTTP metadata stays isolated across concurrent summary calls',async()=>{
  class Client{fetchWithTimeout(){throw new Error('unexpected timeout');}}
  unlimitedRequests(Client,{});const client=new Client();
  client.fetch=async url=>new Response(JSON.stringify({error:{code:url==='quota'?'insufficient_quota':'unavailable'}}),{status:url==='quota'?429:503,headers:{'retry-after':url==='quota'?'60':'2'}});
  const run=url=>withResponseMetadata(async()=>{
    const response=await client.fetchWithTimeout(url,{},0,new AbortController());await response.text();return {stopReason:'error'};
  });
  const [quota,temporary]=await Promise.all([run('quota'),run('temporary')]);
  assert.equal(quota.metadata.status,429);assert.equal(quota.metadata.code,'insufficient_quota');
  assert.equal(temporary.metadata.status,503);assert.equal(temporary.metadata.headers['retry-after'],'2');
  assert.equal(retryDecision(temporary.response,temporary.metadata).retry,true);
  assert.equal(retryDecision(quota.response,quota.metadata).retry,false);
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

// Deterministic clock: exercise real budget accounting without waiting minutes.
import {thinkingBudget,correctionContext} from '../../../termux-ui/src/main/assets/ide/agent/reasoning-budget.mjs';
function clock(){
  let time=0,id=0;const timers=new Map();
  return {now:()=>time,schedule:(fn,ms)=>{timers.set(++id,{fn,at:time+ms});return id;},unschedule:key=>timers.delete(key),
    advance(ms){time+=ms;for(const [key,timer] of [...timers])if(timer.at<=time){timers.delete(key);timer.fn();}},get pending(){return timers.size;}};
}
const flush=()=>new Promise(resolve=>setImmediate(resolve));
const collect=async stream=>{const events=[];for await(const e of stream)events.push(e);return {events,message:await stream.result()};};
function thinkingStream(options){
  const stream=eventStream(),partial={...message(),content:[{type:'thinking',thinking:'same logic'}]};
  options.signal.addEventListener('abort',()=>{stream.push({...fail(),error:{...partial,stopReason:'aborted',errorMessage:'Request was aborted'}});stream.end();},{once:true});
  queueMicrotask(()=>{stream.push({type:'start',partial});stream.push({type:'thinking_delta',delta:'same logic',contentIndex:0,partial});});return stream;
}
test('visible thinking accumulates across pauses; text, tools and disabled budgets do not run timers',()=>{
  const c=clock();let hits=0;const budget=thinkingBudget(1,()=>hits++,c);
  budget.observe({type:'thinking_delta',delta:'a'});c.advance(600);budget.pause();c.advance(5000);assert.equal(hits,0);
  budget.observe({type:'thinking_delta',delta:'b'});c.advance(399);assert.equal(hits,0);c.advance(1);assert.equal(hits,1);budget.dispose();assert.equal(c.pending,0);
  for(const event of [{type:'text_delta',delta:'code'},{type:'toolcall_delta',delta:'arguments'}]){
    const b=thinkingBudget(1,()=>hits++,c);b.observe({type:'thinking_delta',delta:'a'});c.advance(100);b.observe(event);c.advance(5000);b.dispose();
  }
  const off=thinkingBudget(0,()=>hits++,c);off.observe({type:'thinking_delta',delta:'a'});c.advance(1e9);assert.equal(hits,1);assert.equal(c.pending,0);
});
test('one correction preserves completed context and images without finalizing failed thinking',async()=>{
  const c=clock(),task={corrections:0},states=[],contexts=[];let calls=0;
  const original={messages:[{role:'user',content:[{type:'image',data:'attachment'},{type:'text',text:'goal'}]},{role:'assistant',content:[{type:'toolCall',id:'done'}]},{role:'toolResult',toolCallId:'done',content:'completed edit'}]};
  const run=recoveringTransport((m,context,o)=>{contexts.push(context);return ++calls===1?thinkingStream(o):response([{type:'start',partial:message()},{type:'done',message:message('new strategy')}]);},eventStream,{reasoning:()=>({seconds:1,task}),budgetFactory:(s,cb)=>thinkingBudget(s,cb,c),onState:e=>states.push(e),sleep:()=>assert.fail('must not enter network retry')});
  const promise=collect(run({},original));await flush();c.advance(1000);const {events,message:final}=await promise;
  assert.equal(calls,2);assert.equal(task.corrections,1);assert.equal(events.filter(e=>e.type==='start').length,1);assert.equal(events.filter(e=>e.type==='error').length,0);assert.equal(final.content[0].text,'new strategy');
  assert.equal(contexts[0],original);assert.equal(contexts[1].messages.length,4);assert.equal(contexts[1].messages[0],original.messages[0]);assert.equal(contexts[1].messages[2],original.messages[2]);assert.equal(original.messages.length,3);
  assert.match(contexts[1].messages.at(-1).content[0].text,/换一种/);assert.ok(!JSON.stringify(contexts[1]).includes('same logic'));assert.equal(states.filter(e=>e.phase==='correcting').length,1);assert.equal(c.pending,0);
});
test('a second exhausted budget pauses; the allowance is shared across logical requests',async()=>{
  const c=clock(),task={corrections:0},states=[];let calls=0;
  const run=recoveringTransport((m,context,o)=>{calls++;return thinkingStream(o);},eventStream,{reasoning:()=>({seconds:1,task}),budgetFactory:(s,cb)=>thinkingBudget(s,cb,c),onState:e=>states.push(e)});
  const first=collect(run({},{}));await flush();c.advance(1000);await flush();assert.equal(calls,2);c.advance(1000);const a=await first;
  assert.equal(a.message.stopReason,'aborted');assert.equal(a.message.reasoningBudgetExhausted,true);assert.match(a.message.errorMessage,/纠偏额度已用完/);assert.deepEqual(a.message.content,[]);assert.equal(calls,2);
  const second=collect(withRequestOwner({id:'child'},()=>run({},{})));await flush();c.advance(1000);const b=await second;
  assert.equal(calls,3);assert.match(b.message.errorMessage,/额度已用完/);assert.equal(task.corrections,1);assert.equal(states.filter(e=>e.phase==='paused').length,2);assert.equal(c.pending,0);
});
test('network retries retain accumulated thinking time without consuming the correction allowance',async()=>{
  const c=clock(),task={corrections:0};let calls=0,first;const states=[];
  const run=recoveringTransport((m,context,o)=>{calls++;if(calls===1){first=thinkingStream(o);return first;}if(calls===2)return thinkingStream(o);return response([{type:'done',message:message('ok')}]);},eventStream,{reasoning:()=>({seconds:1,task}),budgetFactory:(s,cb)=>thinkingBudget(s,cb,c),sleep:async()=>c.advance(5000),onState:e=>states.push(e)});
  const done=collect(run({},{}));await flush();c.advance(600);first.push(fail());first.end();await flush();assert.equal(calls,2);assert.equal(task.corrections,0);
  c.advance(400);await done;assert.equal(calls,3);assert.equal(task.corrections,1);assert.equal(states.filter(e=>e.phase==='waiting').length,1);assert.equal(c.pending,0);
});
test('caller stop wins over a thinking timeout and never consumes a correction',async()=>{
  const c=clock(),task={corrections:0},stop=new AbortController();let calls=0;
  const run=recoveringTransport((m,ctx,o)=>{calls++;return thinkingStream(o);},eventStream,{reasoning:()=>({seconds:1,task}),budgetFactory:(s,cb)=>thinkingBudget(s,cb,c)});
  const done=collect(run({}, {}, {signal:stop.signal}));await flush();c.advance(1000);stop.abort();const result=await done;
  assert.equal(calls,1);assert.equal(task.corrections,0);assert.equal(result.message.stopReason,'aborted');assert.equal(c.pending,0);
});
test('long code streams and unfinished tool arguments do not consume visible thinking time',async()=>{
  const c=clock(),task={corrections:0};let stream;
  const run=recoveringTransport(()=>{stream=eventStream();return stream;},eventStream,{reasoning:()=>({seconds:1,task}),budgetFactory:(s,cb)=>thinkingBudget(s,cb,c)});
  const done=collect(run({},{}));await flush();stream.push({type:'start',partial:message()});stream.push({type:'thinking_delta',delta:'brief',partial:message()});await flush();c.advance(100);
  stream.push({type:'toolcall_delta',delta:'{"content":"large code',partial:message()});await flush();c.advance(1e6);stream.push({type:'done',message:message('code completed')});stream.end();
  const result=await done;assert.equal(result.message.stopReason,'stop');assert.equal(task.corrections,0);assert.equal(c.pending,0);
});
