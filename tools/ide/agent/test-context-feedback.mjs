import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {contextWindow,contextLimits} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
const user=text=>({role:'user',content:[{type:'text',text}],timestamp:1});
const answer=(text,extra={})=>({role:'assistant',content:[{type:'text',text}],stopReason:'stop',timestamp:2,...extra});
const good=async()=>({text:'目标和用户约束保留，实际文件状态应依据工具结果验证；下一步继续实现。',stopReason:'stop'});
function fixture(t){const dir=fs.mkdtempSync('build/agent-tmp/context-feedback-');t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));return path.join(dir,'checkpoint.json');}
test('automatic trigger scales with configured capacity including a million-token window',()=>{
 for(const window of [8192,131072,1000000,1048576,2097152]){
  const limits=contextLimits({contextWindow:window});assert.equal(limits.trigger,Math.floor(limits.capacity*.75));
  assert.equal(contextLimits({contextWindow:window,contextTriggerTokens:-1}).trigger,limits.trigger);
 }
 assert.equal(contextLimits({contextWindow:1000000,contextTriggerTokens:200000}).trigger,200000);
 assert.equal(contextLimits({contextWindow:1000000,contextTriggerTokens:0}).trigger,Infinity);
});
test('a million-token connection does not compact 64K of working text at old fixed thresholds',async()=>{
 let calls=0;const control=contextWindow({config:{contextWindow:1000000},summarize:async()=>{calls++;return good();}});
 const messages=[user('goal'),answer('a'.repeat(192000)),user('continue')];await control.transform(messages);assert.equal(calls,0);
});
test('failed and aborted reasoning cannot trigger maintenance or enter the next request',async()=>{
 let calls=0;const control=contextWindow({summarize:async()=>{calls++;return good();}});
 const failed=['aborted','error'].map(stopReason=>answer('UNFINISHED_CLAIM',{stopReason,content:[{type:'thinking',thinking:'INVALID_THOUGHT'.repeat(40000)},{type:'text',text:'UNFINISHED_CLAIM'},{type:'toolCall',id:'partial',name:'write',arguments:{path:'never-created'}}]}));
 const messages=[user('goal'),...failed,user('continue')],snapshot=structuredClone(messages),view=await control.transform(messages);
 assert.equal(calls,0);assert.deepEqual(view,[messages[0],messages.at(-1)]);assert.deepEqual(messages,snapshot);
});
test('summaries exclude all raw thinking and failed claims but retain verified tools and failure status',async()=>{
 let input='';const control=contextWindow({summarize:async args=>{input+=args.text;return good();}});
 const messages=[user('old goal'),{role:'assistant',stopReason:'toolUse',content:[{type:'thinking',thinking:'PRIVATE_REASONING'.repeat(3000)},{type:'text',text:'CLAIM_PENDING_VERIFICATION'},{type:'toolCall',id:'w',name:'write',arguments:{path:'engine.cpp',content:'int main(){}'}}]},
  {role:'toolResult',toolCallId:'w',toolName:'write',isError:false,content:[{type:'text',text:'Successfully wrote engine.cpp'}]},{role:'assistant',stopReason:'toolUse',content:[{type:'toolCall',id:'e',name:'edit',arguments:{path:'engine.cpp',oldText:'missing'}}]},{role:'toolResult',toolCallId:'e',toolName:'edit',isError:true,content:[{type:'text',text:'EDIT_DID_NOT_MATCH'}]},answer('FAILED_FILE_CLAIM',{stopReason:'aborted',content:[{type:'thinking',thinking:'DISCARDED_LOOP'},{type:'text',text:'FAILED_FILE_CLAIM'}]}),answer('old implementation notes '.repeat(5000)),user('latest command')];
 const snapshot=structuredClone(messages),view=await control.transform(messages,{force:true});
 assert.ok(input.includes('engine.cpp'));assert.ok(input.includes('"id":"w"'));assert.ok(input.includes('[toolResult:write#w 成功]'));assert.ok(!input.includes('PRIVATE_REASONING'));assert.ok(!input.includes('DISCARDED_LOOP'));assert.ok(!input.includes('FAILED_FILE_CLAIM'));
 assert.match(input,/aborted/);assert.match(input,/成功/);assert.match(input,/\[toolResult:edit#e 失败\]/);assert.ok(input.includes('EDIT_DID_NOT_MATCH'));assert.match(input,/未经.*验证/);assert.ok(view.some(m=>m.role==='user'&&m.content?.some(c=>c.text==='latest command')));assert.deepEqual(messages,snapshot);
});
test('successful provider reasoning is preserved in the recent request exchange',async()=>{
 const recent={role:'assistant',stopReason:'toolUse',content:[{type:'thinking',thinking:'PROVIDER_REQUIRED_REASONING',thinkingSignature:'reasoning_content'},{type:'toolCall',id:'r',name:'read',arguments:{path:'main.cpp'}}]};
 const messages=[user('goal'),recent,{role:'toolResult',toolName:'read',toolCallId:'r',content:[{type:'text',text:'code'}]}];
 assert.deepEqual(await contextWindow({summarize:good}).transform(messages),messages);
});
test('an existing checkpoint never bypasses the whole-request trigger on another 4K of text',async t=>{
 const file=fixture(t);let calls=0;const control=contextWindow({file,config:{contextTriggerTokens:32768},summarize:async()=>{calls++;return good();}});
 const messages=[user('goal'),answer('a'.repeat(120000)),user('continue')];await control.transform(messages);const count=calls;
 messages.push(answer('新增结果'.repeat(1600)),user('continue again'));await control.transform(messages);assert.equal(calls,count);
});
test('pending manual compaction below the automatic trigger waits until explicitly resumed',async t=>{
 const file=fixture(t);let calls=0;
 const messages=[user('goal'),answer('HEADER '+'a'.repeat(150000)),user('now')];
 const control=contextWindow({file,config:{contextWindow:1000000},summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 denied'}});
 await control.transform(messages,{force:true});assert.ok(JSON.parse(fs.readFileSync(file)).pending);
 let resumed=0;const next=contextWindow({file,config:{contextWindow:1000000},summarize:async()=>{resumed++;return good();}});
 await next.transform(messages);assert.equal(resumed,0);await next.transform(messages,{force:true});assert.ok(resumed>0);
});
test('legacy pending serialization restarts safely without applying old string offsets',async t=>{
 const file=fixture(t);let calls=0;const messages=[user('goal'),answer('HEADER '+'a'.repeat(150000)),user('now')];
 await contextWindow({file,summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 denied'}}).transform(messages,{force:true});
 const old=JSON.parse(fs.readFileSync(file));old.pending.serializer=1;old.pending.summary='OLD_PARTIAL_MARKER';fs.writeFileSync(file,JSON.stringify(old));let first;
 await contextWindow({file,summarize:async args=>{first??=args;return good();}}).transform(messages,{force:true});
 assert.equal(first.previous,'');assert.ok(first.text.includes('HEADER'));assert.ok(!first.text.includes('OLD_PARTIAL_MARKER'));
});
test('legacy committed memory containing old thinking is rebuilt without trusting its summary',async t=>{
 const file=fixture(t);const messages=[user('goal'),answer('a'.repeat(120000),{content:[{type:'thinking',thinking:'OLD_THINKING'},{type:'text',text:'a'.repeat(120000)}]}),user('continue')];
 await contextWindow({file,summarize:good}).transform(messages,{force:true});const old=JSON.parse(fs.readFileSync(file));delete old.committed.serializer;old.committed.summary='TAINTED_OLD_MARKER';fs.writeFileSync(file,JSON.stringify(old));
 let input='';const view=await contextWindow({file,summarize:async args=>{input+=args.previous+args.text;return good();}}).transform(messages,{force:true});
 assert.ok(!input.includes('TAINTED_OLD_MARKER'));assert.ok(!JSON.stringify(view).includes('TAINTED_OLD_MARKER'));assert.ok(!input.includes('OLD_THINKING'));assert.equal(JSON.parse(fs.readFileSync(file)).committed.serializer,2);
});
test('failed rebuild preserves the old checkpoint bytes and the original user history',async t=>{
 const file=fixture(t),messages=[user('goal'),answer('a'.repeat(120000),{content:[{type:'thinking',thinking:'UNTRUSTED_OLD_THOUGHT'},{type:'text',text:'a'.repeat(120000)}]}),user('now')];
 await contextWindow({file,summarize:good}).transform(messages,{force:true});const old=JSON.parse(fs.readFileSync(file));delete old.committed.serializer;old.committed.summary='TAINTED_OLD_MARKER';fs.writeFileSync(file,JSON.stringify(old));const bytes=fs.readFileSync(file,'utf8'),snapshot=structuredClone(messages);
 const view=await contextWindow({file,summarize:async()=>({stopReason:'error',errorMessage:'401 denied'})}).transform(messages,{force:true});
 assert.equal(fs.readFileSync(file,'utf8'),bytes);assert.deepEqual(messages,snapshot);assert.ok(!JSON.stringify(view).includes('TAINTED_OLD_MARKER'));
});

test('automatic million-token maintenance starts only after the computed whole-request threshold',async t=>{
 const file=fixture(t);let calls=0;const events=[];
 const control=contextWindow({file,config:{contextWindow:1000000},emit:e=>events.push(e),summarize:async()=>{calls++;return good();}});
 const messages=[user('preserve this goal'),answer('a'.repeat(2100000)),user('continue')];
 await control.transform(messages);assert.ok(calls>0);assert.equal(events.filter(e=>e.phase==='start').length,1);
 const oldCalls=calls;messages.push(answer('new completed work '.repeat(1000)),user('continue again'));
 await control.transform(messages);assert.equal(calls,oldCalls);
 assert.equal(events.filter(e=>e.phase==='start').length,1);
});
