import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {contextWindow} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
const user=text=>({role:'user',content:[{type:'text',text}],timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],timestamp:2,stopReason:'stop'});
const good=async()=>({text:'保留当前任务、真实工具结果及约束；未验证内容待检查。',stopReason:'stop'});
function fileFor(t){const dir=fs.mkdtempSync('build/agent-tmp/context-recovery-');t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));return path.join(dir,'checkpoint.json');}
async function legacy(t){
 const file=fileFor(t),messages=[user('preserve goal'),{...answer('FACT_HEADER '+'x'.repeat(240000)),content:[{type:'thinking',thinking:'UNTRUSTED_THOUGHT'},{type:'text',text:'FACT_HEADER '+'x'.repeat(240000)}]},user('latest command')];
 await contextWindow({file,summarize:good}).transform(messages,{force:true});
 const old=JSON.parse(fs.readFileSync(file));delete old.committed.serializer;old.committed.summary='UNTRUSTED_LEGACY_SUMMARY';fs.writeFileSync(file,JSON.stringify(old));return {file,messages,end:old.committed.cut};
}
test('an idle engine accepts a recovered window before the next request without replacing history',async()=>{
 let calls=0;const events=[],messages=[user('goal'),answer('a'.repeat(600000)),user('continue')],before=structuredClone(messages);
 const control=contextWindow({summarize:async()=>{calls++;return {stopReason:'error',errorMessage:'401 no summary'};},emit:e=>events.push(e)});
 await assert.rejects(control.transform(messages),/当前本地窗口 131072/);
 const oldCalls=calls;control.configure({contextWindow:1048576,contextTriggerTokens:-1,contextWindowSource:'detected'});
 assert.deepEqual(await control.transform(messages),messages);assert.equal(calls,oldCalls);assert.deepEqual(messages,before);
 assert.equal(events.at(-1).window,1048576);assert.equal(events.at(-1).windowSource,'detected');assert.equal(control.limits.trigger,702258);
});
test('hot updates enforce smaller windows and rejected updates leave the prior policy intact',async()=>{
 const control=contextWindow({config:{contextWindow:1048576,contextTriggerTokens:0},summarize:good}),messages=[user('a'.repeat(150000))];
 await control.transform(messages);control.configure({contextWindow:32768});
 await assert.rejects(control.transform(messages),/当前本地窗口 32768/);assert.equal(control.limits.trigger,Infinity);
 assert.throws(()=>control.configure({contextWindow:8192,maxTokens:9000}));assert.equal(control.limits.window,32768);
});
test('legacy migration completes below a recovered million-token trigger without trusting old reasoning',async t=>{
 const {file,messages,end}=await legacy(t);const snapshot=structuredClone(messages);let input='';const events=[];
 const view=await contextWindow({file,config:{contextWindow:1048576},emit:e=>events.push(e),summarize:async args=>{input+=args.previous+args.text;return good();}}).transform(messages);
 assert.ok(input.includes('FACT_HEADER'));assert.ok(!input.includes('UNTRUSTED_'));assert.ok(events.some(e=>e.reason==='serializer_upgrade'));
 const saved=JSON.parse(fs.readFileSync(file));assert.equal(saved.committed.cut,end);assert.equal(saved.committed.serializer,2);assert.equal(saved.rebuild,undefined);
 assert.deepEqual(view.at(-1),messages.at(-1));assert.deepEqual(messages,snapshot);
});
test('a failed first migration preserves bytes and retries after a window refresh',async t=>{
 const {file,messages}=await legacy(t),bytes=fs.readFileSync(file,'utf8');let online=false,calls=0;
 const control=contextWindow({file,config:{contextWindow:1048576},summarize:async()=>{calls++;return online?good():{stopReason:'error',errorMessage:'401 temporarily unavailable'};}});
 await control.transform(messages);assert.equal(fs.readFileSync(file,'utf8'),bytes);const first=calls;
 online=true;control.configure({contextWindow:1048576,contextWindowSource:'detected'});await control.transform(messages);
 assert.ok(calls>first);assert.equal(JSON.parse(fs.readFileSync(file)).committed.serializer,2);
});
test('explicitly disabled proactive maintenance defers legacy migration until manual compaction',async t=>{
 const {file,messages}=await legacy(t);let calls=0;
 const control=contextWindow({file,config:{contextWindow:1048576,contextTriggerTokens:0},summarize:async()=>{calls++;return good();}});
 const view=await control.transform(messages);assert.equal(calls,0);assert.ok(!JSON.stringify(view).includes('UNTRUSTED_LEGACY_SUMMARY'));
 await control.transform(messages,{force:true});assert.ok(calls>0);assert.equal(JSON.parse(fs.readFileSync(file)).committed.serializer,2);
});
test('migration target and verified cursor survive an interruption and another engine',async t=>{
 const {file,messages,end}=await legacy(t);let calls=0;
 await contextWindow({file,config:{contextWindow:1048576},summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 interrupted'}}).transform(messages);
 const partial=JSON.parse(fs.readFileSync(file));assert.equal(partial.rebuild.end,end);assert.ok(partial.pending.cursor>0);assert.equal(partial.pending.serializer,2);
 let first;const events=[];
 await contextWindow({file,config:{contextWindow:1048576},emit:e=>events.push(e),summarize:async args=>{first??=args;return good();}}).transform(messages);
 assert.ok(first.previous);assert.ok(!first.text.includes('FACT_HEADER'));assert.ok(!JSON.stringify(first).includes('UNTRUSTED_'));
 const saved=JSON.parse(fs.readFileSync(file));assert.equal(saved.committed.cut,end);assert.equal(saved.rebuild,undefined);assert.equal(saved.pending,null);assert.ok(events.some(e=>e.phase==='complete'));
});
test('a stale migration digest never applies an old cut to changed user requirements',async t=>{
 const {file,messages}=await legacy(t);let calls=0;
 await contextWindow({file,config:{contextWindow:1048576},summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 interrupted'}}).transform(messages);
 messages[0]=user('CORRECTED_REQUIREMENT');let requested=0;
 const view=await contextWindow({file,config:{contextWindow:1048576},summarize:async()=>{requested++;return good();}}).transform(messages);
 assert.equal(requested,0);assert.equal(view[0].content[0].text,'CORRECTED_REQUIREMENT');
});
test('connection failures expose only allowed cause codes and distinguish local capacity blocking',async()=>{
 const metadata={error:{cause:{code:'UND_ERR_SOCKET',cause:{code:'DO_NOT_EXPOSE_ARBITRARY_CAUSE'}}}},events=[];
 const control=contextWindow({emit:e=>events.push(e),sleep:async()=>{},summarize:async()=>({stopReason:'error',errorMessage:'Connection error.',metadata})});
 await assert.rejects(control.transform([user('goal'),answer('x'.repeat(600000)),user('continue')]),error=>{
  assert.match(error.message,/模型连接暂时中断.*UND_ERR_SOCKET/);assert.match(error.message,/当前本地窗口 131072/);assert.match(error.message,/本轮未发送到模型/);assert.ok(!error.message.includes('DO_NOT_EXPOSE'));return true;
 });
 assert.equal(events.filter(e=>e.phase==='recovering').length,2);
});
