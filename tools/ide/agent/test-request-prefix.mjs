import {test} from 'node:test';
import assert from 'node:assert/strict';
import {requestPrefixes} from '../../../termux-ui/src/main/assets/ide/agent/request-prefix.mjs';

const user=content=>({role:'user',content});
const attempt=(request_id='request-a',attempt=0)=>({request_id,attempt});
test('observes append, historical rewrite and truncation at message boundaries',()=>{
  const tracker=requestPrefixes(),body={model:'test',messages:[{role:'system',content:'fixed'},user('first')]};
  const initial=tracker.observe('model-a',body,attempt());assert.equal(initial.state,'initial');assert.equal(initial.shared_messages,null);
  const same=tracker.observe('model-a',structuredClone(body),attempt('request-b'));
  assert.equal(same.state,'identical');assert.equal(same.shared_messages,2);assert.equal(same.fixed_unchanged,true);
  body.messages.push({role:'assistant',content:'done'},user('continue'));
  const appended=tracker.observe('model-a',body,attempt('request-c',1));
  assert.equal(appended.state,'appended');assert.equal(appended.shared_messages,2);assert.equal(appended.first_changed_message,null);
  assert.equal(appended.previous_request_id,'request-b');assert.equal(appended.previous_attempt,0);
  body.messages[1]=user('changed history');
  const rewritten=tracker.observe('model-a',body,attempt());assert.equal(rewritten.state,'rewritten');assert.equal(rewritten.first_changed_message,1);
  body.messages.pop();const shorter=tracker.observe('model-a',body,attempt());assert.equal(shorter.state,'truncated');assert.equal(shorter.first_changed_message,3);
});
test('canonical hashing ignores object key order but detects tool/image contents and fixed template changes',()=>{
  const tracker=requestPrefixes(),body={model:'test',messages:[{content:[{type:'image_url',image_url:{url:'data:image/png;base64,AAAA'}}],role:'user'}],tools:[{type:'function',function:{name:'read',parameters:{type:'object'}}}]};
  const first=tracker.observe('a',body,attempt());
  const reordered={...body,messages:[{role:'user',content:[{image_url:{url:'data:image/png;base64,AAAA'},type:'image_url'}]}]};
  assert.equal(tracker.observe('a',reordered,attempt()).messages_fingerprint,first.messages_fingerprint);
  const before=structuredClone(reordered);reordered.tools=[{type:'function',function:{name:'write'}}];
  const tools=tracker.observe('a',reordered,attempt());assert.equal(tools.fixed_unchanged,false);assert.equal(tools.state,'identical');
  reordered.messages[0].content[0].image_url.url='data:image/png;base64,BBBB';
  assert.equal(tracker.observe('a',reordered,attempt()).first_changed_message,0);
  assert.equal(before.messages[0].content[0].image_url.url,'data:image/png;base64,AAAA');
});
test('stores only private digests, uses independent secrets and separates model identities',()=>{
  const a=requestPrefixes(),b=requestPrefixes(),payload={model:'test',messages:[user('PRIVATE_PATH_AND_CONTENT')]};
  const snapshot=structuredClone(payload),one=a.observe('secret-identity-a',payload,attempt()),two=b.observe('secret-identity-a',payload,attempt());
  assert.notEqual(one.messages_fingerprint,two.messages_fingerprint);assert.notEqual(one.fixed_fingerprint,two.fixed_fingerprint);
  assert.equal(a.observe('secret-identity-b',payload,attempt()).state,'initial');
  assert.doesNotMatch(JSON.stringify(one),/PRIVATE_PATH|secret-identity|data:|content/);assert.deepEqual(payload,snapshot);
});
test('bounded identity history evicts only old baselines; oversized requests do not stop inference',()=>{
  const tracker=requestPrefixes({maxMessages:2,maxIdentities:2}),body={messages:[user('one')]};
  tracker.observe('a',body,attempt());tracker.observe('b',body,attempt());tracker.observe('a',body,attempt());tracker.observe('c',body,attempt());
  assert.equal(tracker.observe('a',body,attempt()).state,'identical');assert.equal(tracker.observe('b',body,attempt()).state,'initial');
  assert.deepEqual(tracker.observe('b',{messages:[user('one'),user('two'),user('three')]},attempt()),{state:'unavailable',reason:'message_limit'});
  assert.equal(tracker.observe('b',body,attempt()).state,'initial');
});
test('unhashable diagnostic input cannot fail the provider request or retain a stale baseline',()=>{
  const tracker=requestPrefixes(),body={messages:[user('valid')]};tracker.observe('a',body,attempt());
  const circular={};circular.content=circular;
  assert.equal(tracker.observe('a',{messages:[circular]},attempt()).state,'unavailable');
  assert.equal(tracker.observe('a',body,attempt()).state,'initial');
});
