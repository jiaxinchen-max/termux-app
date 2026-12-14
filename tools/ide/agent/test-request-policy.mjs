import {test} from 'node:test';
import assert from 'node:assert/strict';
import {deadline,unlimitedRequests,requestTransport} from '../../../termux-ui/src/main/assets/ide/agent/request-policy.mjs';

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
