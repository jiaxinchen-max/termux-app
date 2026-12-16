import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {contextWindow,contextLimits,textTokens,estimate} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';

const user=(text,timestamp=1)=>({role:'user',content:[{type:'text',text}],timestamp});
const assistant=(text,timestamp=2)=>({role:'assistant',content:[{type:'text',text}],timestamp,stopReason:'stop',usage:{input:0,output:0}});
const history=()=>[...Array.from({length:12},(_,i)=>[user('原要求：保留文件名。'+i,i*2),assistant('旧的调查过程和代码。'.repeat(220),i*2+1)]).flat(),user('当前要求：不推送、不重放命令，保留图片。',99)];
const good=async()=>({text:'目标：完成当前用户任务。\n约束：保留文件名，未授权推送。\n已完成：完成调查。\n验证：未验证。\n下一步：继续实现。',stopReason:'stop'});
function fixture(t,options={}){
  const dir=fs.mkdtempSync(path.join('build/agent-tmp/','context-test-'));t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  const file=path.join(dir,'checkpoint.json'),events=[];let calls=0;
  const make=(extra={})=>contextWindow({file,emit:e=>events.push(e),summarize:async args=>{calls++;return good(args);},...options,...extra});
  return {file,events,make,get calls(){return calls;}};
}
test('zero usage compacts before the next request, preserves current request and original history',async t=>{
  const f=fixture(t),messages=history(),original=structuredClone(messages),view=await f.make().transform(messages);
  assert.ok(f.calls>0);assert.deepEqual(messages,original);assert.deepEqual(view.at(-1),messages.at(-1));
  assert.ok(estimate(view)<estimate(messages)/2);assert.ok(fs.existsSync(f.file));
  const done=f.events.find(e=>e.phase==='complete');assert.ok(done.after<done.before);assert.equal(f.events.at(-1).source,'estimated');
});
test('CJK, tool schemas and images contribute without counting base64 as text',()=>{
  assert.ok(textTokens('中'.repeat(100))>textTokens('a'.repeat(100))*4);
  assert.equal(estimate({type:'image',data:'a'.repeat(100000)}),4096);
  assert.ok(estimate({tools:[{description:'说明'.repeat(1000)}]})>3000);
  assert.throws(()=>contextLimits({contextWindow:8192,maxTokens:8192}));
  assert.throws(()=>contextLimits({contextWindow:131072,contextTriggerTokens:-1}));
});
test('checkpoint reopens without another summary and invalid prefix never discards changed history',async t=>{
  const f=fixture(t),messages=history(),a=await f.make().transform(messages),count=f.calls;
  assert.deepEqual(await f.make().transform(messages),a);assert.equal(f.calls,count);
  messages[0]=user('different original requirement');await f.make().transform(messages);
  assert.ok(f.events.some(e=>e.phase==='invalid'));assert.ok(f.calls>count);
});
test('checks between tool rounds, keeping parallel calls and results together and pinning current image',async t=>{
  const f=fixture(t),control=f.make(),messages=history();await control.transform(messages);
  const current=messages.at(-1);current.content.push({type:'image',mimeType:'image/png',data:'original'});
  for(let i=0;i<8;i++){
    messages.push({role:'assistant',content:[{type:'toolCall',id:'a'+i,name:'read',arguments:{path:'src/a'}},{type:'toolCall',id:'b'+i,name:'read',arguments:{path:'src/b'}}],timestamp:100+i*3,stopReason:'toolUse'});
    messages.push({role:'toolResult',toolCallId:'a'+i,toolName:'read',content:[{type:'text',text:'代码'.repeat(3000)}],timestamp:101+i*3});
    messages.push({role:'toolResult',toolCallId:'b'+i,toolName:'read',content:[{type:'text',text:'读取结果'}],timestamp:102+i*3});
    const view=await control.transform(messages),calls=new Set();
    for(const m of view){if(m.role==='assistant')for(const c of m.content)if(c.type==='toolCall')calls.add(c.id);if(m.role==='toolResult')assert.ok(calls.has(m.toolCallId));}
    assert.ok(view.some(m=>m.role==='user'&&m.content.some(c=>c.data==='original')));
    assert.equal(view.at(-1).toolCallId,'b'+i);
  }
  assert.ok(f.events.filter(e=>e.phase==='complete').length>1);
});
test('older tool screenshots leave the request view; user attachments and stored images are unchanged',async()=>{
  const messages=[user('picture')];messages[0].content.push({type:'image',data:'user'});
  for(let i=0;i<5;i++)messages.push({role:'toolResult',toolName:'ide_screenshot',content:[{type:'image',data:'tool'+i}]});
  const snapshot=structuredClone(messages),view=await contextWindow({config:{contextTriggerTokens:0},summarize:good}).transform(messages);
  assert.deepEqual(messages,snapshot);assert.equal(view.filter(m=>m.role==='toolResult').flatMap(m=>m.content).filter(c=>c.type==='image').length,2);
  assert.equal(view[0].content[1].data,'user');
});
test('failed summary is visible, rolls back, and is not retried on every adjacent request',async t=>{
  for(const result of [{text:'',stopReason:'stop'},{text:'incomplete',stopReason:'length'},{text:'中'.repeat(3000),stopReason:'stop'}]){
    const f=fixture(t,{summarize:async()=>result}),control=f.make(),messages=history();
    assert.equal((await control.transform(messages)).length,messages.length);assert.ok(!fs.existsSync(f.file));
    assert.ok(f.events.some(e=>e.phase==='failed'));const count=f.events.length;
    await control.transform(messages);assert.equal(f.events.slice(count).filter(e=>e.phase==='failed').length,0);
  }
});
test('summary transport failure preserves a previous committed checkpoint',async t=>{
  const f=fixture(t),messages=history();await f.make().transform(messages);const saved=fs.readFileSync(f.file,'utf8');
  messages.push(assistant('later'.repeat(30000),101),user('continue',102));
  const control=f.make({summarize:async()=>{throw new Error('offline');}});await control.transform(messages);
  assert.equal(fs.readFileSync(f.file,'utf8'),saved);assert.ok(f.events.some(e=>e.phase==='failed'));
});
test('manual cancellation aborts summary and never replaces a successful checkpoint',async t=>{
  const f=fixture(t),messages=history();await f.make().transform(messages);const saved=fs.readFileSync(f.file,'utf8');
  messages.push(assistant('later'.repeat(30000),101),user('continue',102));const abort=new AbortController();
  const control=f.make({summarize:async()=>{abort.abort(new Error('stop'));abort.signal.throwIfAborted();}});
  await assert.rejects(control.transform(messages,{force:true,signal:abort.signal}),/stop/);assert.equal(fs.readFileSync(f.file,'utf8'),saved);
});
test('old huge history is summarized in bounded blocks with its previous summary',async t=>{
  let blocks=0;const f=fixture(t,{summarize:async({text,previous,maxTokens})=>{assert.ok(textTokens(text)<=12002);assert.equal(maxTokens,2048);if(blocks++)assert.ok(previous);return good();}});
  const messages=[user('initial'),assistant('a'.repeat(240000)),user('continue')];
  await f.make().transform(messages);assert.ok(blocks>4);assert.ok(f.events.some(e=>e.phase==='complete'));
});
test('zero proactive threshold still permits manual compaction and protects hard capacity',async t=>{
  const f=fixture(t,{config:{contextTriggerTokens:0}}),control=f.make(),messages=history();
  await control.transform(messages);assert.equal(f.calls,0);await control.transform(messages,{force:true});assert.ok(f.calls>0);
  const current=[user('中'.repeat(100000))];await assert.rejects(control.transform(current),/超过模型可用上下文/);assert.equal(current[0].content[0].text.length,100000);
});
test('positive input usage calibrates estimates, while zero usage is ignored',async()=>{
  const events=[],control=contextWindow({emit:e=>events.push(e),summarize:good}),messages=[user('hello')];
  await control.transform(messages);const first=events.at(-1).tokens;control.observe({input:first*2});
  await control.transform(messages);assert.equal(events.at(-1).source,'calibrated');assert.ok(events.at(-1).tokens>=first*2);
  control.observe({input:0});await control.transform(messages);assert.equal(events.at(-1).source,'calibrated');
});
test('corrupt checkpoint is reported and a failed replacement does not hide full history',async t=>{
  const f=fixture(t,{summarize:async()=>{throw new Error('no summary');}});fs.writeFileSync(f.file,'broken');
  const messages=history(),view=await f.make().transform(messages);assert.equal(view.length,messages.length);
  assert.ok(f.events.some(e=>e.phase==='invalid'));assert.equal(fs.readFileSync(f.file,'utf8'),'broken');
});
test('existing SDK summaries enter the new rolling summary rather than being silently lost',async t=>{
  let input='';const f=fixture(t,{summarize:async args=>{input+=args.text;return good();}});
  const messages=[{role:'compactionSummary',summary:'保留既有决定：不改变 API 协议。',timestamp:0},...history()];
  await f.make().transform(messages);assert.ok(input.includes('不改变 API 协议'));
});
test('a failed atomic save leaves the original context usable',async t=>{
  const f=fixture(t);fs.mkdirSync(f.file);const messages=history(),view=await f.make().transform(messages);
  assert.equal(view.length,messages.length);assert.ok(fs.statSync(f.file).isDirectory());assert.ok(f.events.some(e=>e.phase==='failed'));
});
test('non-shrinking summaries are rejected and a pre-aborted request never starts summarization',async t=>{
  const f=fixture(t),control=f.make(),messages=[user('original'),assistant('answer')];
  await control.transform(messages,{force:true});assert.ok(!fs.existsSync(f.file));assert.ok(f.events.some(e=>e.phase==='failed'));
  const abort=new AbortController();abort.abort(new Error('cancelled'));const count=f.calls;
  await assert.rejects(control.transform(history(),{signal:abort.signal}),/cancelled/);assert.equal(f.calls,count);
});
test('images read from source files are not treated as replaceable GUI screenshots',async()=>{
  const messages=Array.from({length:4},(_,i)=>({role:'toolResult',toolName:'read',content:[{type:'image',data:'source'+i}]}));
  const view=await contextWindow({summarize:good}).transform(messages);
  assert.equal(view.flatMap(m=>m.content).filter(c=>c.type==='image').length,4);
});
