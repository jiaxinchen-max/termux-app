import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {contextWindow,contextLimits,textTokens,estimate,summaryTransport,summaryContext} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';

const user=(text,timestamp=1)=>({role:'user',content:[{type:'text',text}],timestamp});
const assistant=(text,timestamp=2)=>({role:'assistant',content:[{type:'text',text}],timestamp,stopReason:'stop',usage:{input:0,output:0}});
const history=()=>[...Array.from({length:12},(_,i)=>[user('原要求：保留文件名。'+i,i*2),assistant('旧的调查过程和代码。'.repeat(220),i*2+1)]).flat(),user('当前要求：不推送、不重放命令，保留图片。',99)];
const good=async()=>({text:'目标：完成当前用户任务。\n约束：保留文件名，未授权推送。\n已完成：完成调查。\n验证：未验证。\n下一步：继续实现。',stopReason:'stop'});
function fixture(t,options={}){
  const dir=fs.mkdtempSync(path.join('build/agent-tmp/','context-test-'));t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  const file=path.join(dir,'checkpoint.json'),events=[];let calls=0;
  const make=(extra={})=>contextWindow({file,emit:e=>events.push(e),summarize:async args=>{calls++;return good(args);},config:{contextTriggerTokens:32768},...options,...extra});
  return {file,events,make,get calls(){return calls;}};
}
test('maintenance explicitly disables thinking even when the interactive model uses provider defaults',async()=>{
  for(const format of ['reasoning_effort','qwen','qwen-chat-template']){
    const model={id:'test',reasoning:false,compat:{thinkingFormat:format,supportsReasoningEffort:false}},snapshot=structuredClone(model);let request;
    const send=summaryTransport((m,c,o)=>({result:async()=>{request={model:m,options:o};return {stopReason:'stop'};}}));
    await send(model,{}, {maxTokens:2048});
    assert.equal(request.model.reasoning,true);assert.equal(request.model.compat.supportsReasoningEffort,format==='reasoning_effort');
    assert.equal(request.options.reasoning,'off');assert.equal(request.options.maxTokens,2048);assert.equal(request.options.maxRetries,0);assert.deepEqual(model,snapshot);
  }
});
test('only an explicit unsupported reasoning field gets one compatibility retry, remembered for later blocks',async()=>{
  let calls=0;const seen=[],model={reasoning:false,compat:{thinkingFormat:'reasoning_effort'}};
  const send=summaryTransport((m,c,o)=>({result:async()=>{seen.push(m);return ++calls===1?{stopReason:'error',errorMessage:"400 Unsupported parameter: 'reasoning_effort'"}:{stopReason:'stop'};}}));
  assert.equal((await send(model,{},{})).stopReason,'stop');assert.equal(calls,2);
  await send(model,{},{});assert.equal(calls,3);assert.equal(seen[0].reasoning,true);assert.equal(seen[1].reasoning,false);assert.equal(seen[2].compat.supportsReasoningEffort,false);
});
test('summary compatibility never retries other failures, cancellation, or more than once',async()=>{
  for(const message of ['401 reasoning_effort unsupported','429 reasoning_effort unsupported','500 reasoning_effort unsupported','400 context length exceeded',"400 Invalid parameter: max_tokens"]){
    let calls=0;const send=summaryTransport(()=>({result:async()=>{calls++;return {stopReason:'error',errorMessage:message};}}));
    await send({compat:{thinkingFormat:'reasoning_effort'}},{},{});assert.equal(calls,1,message);
  }
  const abort=new AbortController();let calls=0;
  const send=summaryTransport(()=>({result:async()=>{calls++;abort.abort();return {stopReason:'error',errorMessage:'400 reasoning_effort unsupported'};}}));
  await send({compat:{thinkingFormat:'reasoning_effort'}},{},{signal:abort.signal});assert.equal(calls,1);
  let repeats=0;const rejects=summaryTransport(()=>({result:async()=>{repeats++;return {stopReason:'error',errorMessage:'400 reasoning_effort unsupported'};}}));
  assert.equal((await rejects({compat:{thinkingFormat:'reasoning_effort'}},{},{})).stopReason,'error');assert.equal(repeats,2);
});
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
  assert.throws(()=>contextLimits({contextWindow:131072,contextTriggerTokens:-2}));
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
function screenshots(start,count,{parallel=false}={}){
  const calls=Array.from({length:count},(_,n)=>({type:'toolCall',id:'shot-'+(start+n),name:'ide_screenshot',arguments:{}}));
  const result=call=>({role:'toolResult',toolCallId:call.id,toolName:call.name,content:[{type:'image',data:call.id}]});
  return parallel?[{role:'assistant',stopReason:'toolUse',content:calls},...calls.map(result)]:
    calls.flatMap(call=>[{role:'assistant',stopReason:'toolUse',content:[call]},result(call)]);
}
const toolImages=view=>view.filter(m=>m.role==='toolResult').flatMap(m=>m.content).filter(c=>c.type==='image').map(c=>c.data);
function assertPaired(view){
  const pending=new Set();for(const m of view){
    for(const c of m.role==='assistant'?m.content:[])if(c.type==='toolCall')pending.add(c.id);
    if(m.role==='toolResult'){assert.ok(pending.has(m.toolCallId));pending.delete(m.toolCallId);}
  }assert.equal(pending.size,0);
}
test('each screenshot append retains the entire previous request prefix up to the image bound',async()=>{
  const messages=[user('picture')];messages[0].content.push({type:'image',data:'user'});
  const control=contextWindow({config:{contextTriggerTokens:0},summarize:()=>{assert.fail('below screenshot bound');}});let before=[];
  for(let i=0;i<8;i++){
    messages.push(...screenshots(i,1));const snapshot=structuredClone(messages),view=await control.transform(messages);
    assert.deepEqual(view.slice(0,before.length),before);assert.deepEqual(messages,snapshot);
    assert.deepEqual(toolImages(view),Array.from({length:i+1},(_,n)=>'shot-'+n));assert.equal(view[0].content[1].data,'user');before=structuredClone(view);
  }
});
test('ninth screenshot compacts at complete exchanges, retains recent two and reopens its checkpoint',async t=>{
  const f=fixture(t,{config:{contextTriggerTokens:0}}),messages=[user('keep current attachment'),...screenshots(0,9)];
  messages[0].content.push({type:'image',data:'user'});const snapshot=structuredClone(messages);
  const view=await f.make().transform(messages);assert.deepEqual(toolImages(view),['shot-7','shot-8']);
  assertPaired(view);assert.deepEqual(messages,snapshot);assert.ok(view.some(m=>m.role==='user'&&m.content.some(c=>c.data==='user')));
  assert.ok(f.events.some(e=>e.phase==='complete'&&e.reason==='screenshots'));const calls=f.calls;
  assert.deepEqual(await f.make().transform(messages),view);assert.equal(f.calls,calls);
});
test('a known window keeps 16 screenshots append-only before compacting at a complete exchange',async t=>{
  const config={contextWindow:131072,contextWindowSource:'detected'};
  const f=fixture(t,{config}),control=f.make(),messages=[user('goal')];
  let prior=[];
  for(let i=0;i<16;i++){
    messages.push(...screenshots(i,1));
    const view=await control.transform(messages);
    assert.deepEqual(view.slice(0,prior.length),prior);
    assert.equal(toolImages(view).length,i+1);
    prior=view;
  }
  assert.equal(f.calls,0);
  messages.push(...screenshots(16,1));
  const compacted=await control.transform(messages);
  assert.deepEqual(toolImages(compacted),['shot-15','shot-16']);
  assertPaired(compacted);
  assert.equal(f.calls,1);
  assert.deepEqual(await f.make().transform(messages),compacted);
});
test('a known window still compacts at nine images when the active trigger leaves insufficient room',async t=>{
  const config={contextWindow:131072,contextWindowSource:'cached',contextTriggerTokens:50000};
  const f=fixture(t,{config}),messages=[user('goal'),...screenshots(0,9)];
  assert.deepEqual(toolImages(await f.make().transform(messages)),['shot-7','shot-8']);
  assert.equal(f.events.find(e=>e.phase==='complete').reason,'screenshots');
});
test('screenshot compaction retains the full parallel batch that owns the newest two images',async t=>{
  const f=fixture(t,{config:{contextTriggerTokens:0}}),messages=[user('goal'),...screenshots(0,6),...screenshots(6,4,{parallel:true})];
  const view=await f.make().transform(messages);assertPaired(view);assert.deepEqual(toolImages(view),['shot-6','shot-7','shot-8','shot-9']);
});
test('an indivisible oversized screenshot batch stops sending without changing history',async t=>{
  const f=fixture(t,{config:{contextTriggerTokens:0}}),messages=[user('goal'),...screenshots(0,9,{parallel:true})],snapshot=structuredClone(messages);
  await assert.rejects(f.make().transform(messages),/运行截图超过请求上限.*原始历史已保留/);assert.deepEqual(messages,snapshot);
  assert.ok(!fs.existsSync(f.file));assert.ok(!f.events.some(e=>e.phase==='complete'));
});
test('failed screenshot compaction preserves every image and can be explicitly retried',async t=>{
  let available=false;const f=fixture(t,{config:{contextTriggerTokens:0},summarize:async()=>available?good():{stopReason:'error',errorMessage:'401 unavailable'}});
  const control=f.make(),messages=[user('goal'),...screenshots(0,9)],snapshot=structuredClone(messages);
  await assert.rejects(control.transform(messages),/运行截图超过请求上限.*401/);assert.deepEqual(messages,snapshot);assert.ok(!fs.existsSync(f.file));
  assert.ok(f.events.some(e=>e.phase==='failed'&&e.reason==='screenshots'));
  available=true;const view=await control.transform(messages,{force:true});assert.deepEqual(toolImages(view),['shot-7','shot-8']);assertPaired(view);
});
test('a later screenshot summary failure stops this request even after a safe partial commit reduces image count',async t=>{
  let calls=0;const f=fixture(t,{config:{contextTriggerTokens:0},summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 unavailable'}});
  const messages=[user('goal'),...screenshots(0,9)];messages[2].content.push({type:'text',text:'a'.repeat(90000)});messages[4].content.push({type:'text',text:'b'.repeat(20000)});
  const snapshot=structuredClone(messages);await assert.rejects(f.make().transform(messages),/运行截图超过请求上限.*401/);
  assert.deepEqual(messages,snapshot);assert.ok(JSON.parse(fs.readFileSync(f.file,'utf8')).committed.cut>0);
  const view=await f.make({summarize:good}).transform(messages,{force:true});assertPaired(view);assert.ok(toolImages(view).length<=8);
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
test('SDK error results preserve the real failure and redact credentials instead of reporting empty summary',async t=>{
  const f=fixture(t,{redact:value=>value.replaceAll('private-key','[REDACTED]'),summarize:async()=>({text:'',stopReason:'error',errorMessage:'HTTP 400: reasoning_effort none unsupported; private-key'})});
  const messages=history();await f.make().transform(messages);
  const failure=f.events.find(e=>e.phase==='failed');
  assert.match(failure.text,/HTTP 400: reasoning_effort none unsupported/);assert.ok(!failure.text.includes('private-key'));
  assert.ok(!failure.text.includes('摘要为空'));assert.ok(!fs.existsSync(f.file));
});
test('summary truncation, empty text and oversized text report distinct reasons without leaking thinking',async t=>{
  const cases=[
    [{text:'',stopReason:'length',thinkingChars:6000,outputTokens:2048},/输出额度用尽.*2048.*思考字符.*6000/],
    [{text:'',stopReason:'stop',thinkingChars:120},/正文为空.*思考字符.*120/],
    [{text:'中'.repeat(3000),stopReason:'stop'},/摘要过长.*6000.*2048/]
  ];
  for(const [result,reason] of cases){
    const f=fixture(t,{summarize:async()=>({...result,thinking:'private thinking'})});
    await f.make().transform(history());const failure=f.events.find(e=>e.phase==='failed');
    assert.match(failure.text,reason);assert.ok(!failure.text.includes('private thinking'));assert.ok(!fs.existsSync(f.file));
  }
});
test('a new user command retries immediately after summary failure while tool rounds keep cooldown',async t=>{
  let available=false,calls=0;const f=fixture(t,{summarize:async()=>{calls++;if(!available)throw new Error('offline');return good();}});
  const control=f.make(),messages=history(),original=structuredClone(messages);
  assert.equal((await control.transform(messages)).length,messages.length);assert.equal(calls,1);
  messages.push({role:'assistant',content:[{type:'toolCall',id:'r',name:'read',arguments:{path:'src/main.c'}}],stopReason:'toolUse'},
    {role:'toolResult',toolCallId:'r',toolName:'read',content:[{type:'text',text:'结果'}]});
  await control.transform(messages);assert.equal(calls,1);
  available=true;messages.push(user('继续',100));
  const view=await control.transform(messages);
  assert.ok(calls>1);assert.ok(estimate(view)<estimate(messages)/2);
  assert.deepEqual(messages.slice(0,original.length),original);assert.deepEqual(view.at(-1),messages.at(-1));
});
test('hard capacity failure can recover on a short new command without rebuilding the session',async t=>{
  let available=false,calls=0;const f=fixture(t,{summarize:async()=>{calls++;if(!available)throw new Error('offline');return good();}});
  const control=f.make(),messages=history();for(const m of messages)if(m.role==='assistant')m.content[0].text=m.content[0].text.repeat(4);
  const original=structuredClone(messages);
  await assert.rejects(control.transform(messages),/超过模型可用上下文/);assert.equal(calls,1);assert.ok(!fs.existsSync(f.file));
  available=true;messages.push(user('继续',100));const view=await control.transform(messages);
  assert.ok(calls>1);assert.ok(estimate(view)<control.limits.capacity);assert.deepEqual(messages.slice(0,original.length),original);
});
test('manual cancellation aborts summary and never replaces a successful checkpoint',async t=>{
  const f=fixture(t),messages=history();await f.make().transform(messages);const saved=fs.readFileSync(f.file,'utf8');
  messages.push(assistant('later'.repeat(30000),101),user('continue',102));const abort=new AbortController();
  const control=f.make({summarize:async()=>{abort.abort(new Error('stop'));abort.signal.throwIfAborted();}});
  await assert.rejects(control.transform(messages,{force:true,signal:abort.signal}),/stop/);assert.equal(fs.readFileSync(f.file,'utf8'),saved);
});
test('large history batches use bounded 32K inputs and shorter output with their previous summary',async t=>{
  let blocks=0;const f=fixture(t,{summarize:async({text,previous,maxTokens})=>{assert.ok(textTokens(text)<=32768);assert.equal(maxTokens,1024);if(blocks++)assert.ok(previous);return good();}});
  const messages=[user('initial'),assistant('a'.repeat(240000)),user('continue')];
  await f.make().transform(messages);assert.equal(blocks,3);assert.ok(f.events.some(e=>e.phase==='complete'));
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

test('a late failure durably saves sub-block progress without hiding an unfinished message',async t=>{
  let calls=0;const f=fixture(t,{summarize:async()=>++calls===1?{text:'已处理第一块，目标与约束保留。',stopReason:'stop'}:{stopReason:'error',errorMessage:'401 invalid key'}});
  const messages=[user('first'),assistant('HEADER '+ 'a'.repeat(150000)+' TAIL'),user('now')],original=structuredClone(messages);
  const view=await f.make().transform(messages);
  assert.deepEqual(view,messages);assert.deepEqual(messages,original);
  const saved=JSON.parse(fs.readFileSync(f.file,'utf8'));assert.ok(saved.pending.cursor>0);assert.ok(!saved.committed);
  let resumed;await f.make({summarize:async args=>{resumed??=args;return good();}}).transform(messages);
  assert.ok(resumed.previous.includes('第一块'));assert.ok(!resumed.text.includes('HEADER'));assert.ok(resumed.text.includes('a'));
  assert.ok(JSON.parse(fs.readFileSync(f.file,'utf8')).committed.cut>0);
});
test('safe prefixes commit before a later failure and are reused after appending a command',async t=>{
  let calls=0;const f=fixture(t,{summarize:async()=>++calls<3?good():{stopReason:'error',errorMessage:'403 forbidden'}}),messages=[user('old'),...Array.from({length:5},()=>assistant('a'.repeat(60000))),user('now')];
  const view=await f.make().transform(messages),state=JSON.parse(fs.readFileSync(f.file,'utf8'));
  assert.ok(state.committed.cut>0);assert.ok(view.length<messages.length);assert.deepEqual(view.at(-1),messages.at(-1));
  messages.push(user('new command'));let previous;
  await f.make({summarize:async args=>{previous??=args.previous;return good();}}).transform(messages);
  assert.ok(previous.includes('目标'));assert.deepEqual(messages.at(-1),user('new command'));
});
test('changed unfinished source invalidates only pending progress, never the raw history',async t=>{
  let calls=0;const f=fixture(t,{summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 key'}});
  const messages=[user('first'),assistant('a'.repeat(150000)),user('now')];await f.make().transform(messages);
  assert.ok(fs.existsSync(f.file));messages[1]=assistant('CHANGED '+ 'b'.repeat(150000));let first;
  await f.make({summarize:async args=>{first??=args;return good();}}).transform(messages);
  assert.equal(first.previous,'');assert.ok(first.text.includes('CHANGED'));assert.ok(f.events.some(e=>e.phase==='invalid'));
});
test('input capacity repair shrinks a block and resumes all remaining text',async t=>{
  const seen=[];let accepted='';const f=fixture(t,{summarize:async args=>{
    seen.push(textTokens(args.text));if(textTokens(args.text)>4000)return {stopReason:'error',errorMessage:'400 maximum context length exceeded'};
    accepted+=args.text;return good();
  }}),messages=[user('goal'),assistant('a'.repeat(120000)+'END_OF_OLD'),user('current')];
  await f.make().transform(messages);assert.ok(seen[0]>4000);assert.ok(accepted.includes('END_OF_OLD'));
  assert.ok(f.events.some(e=>e.phase==='recovering'));assert.ok(f.events.some(e=>e.phase==='complete'));
});
test('output truncation uses a shorter prompt then an independently bounded allowance',async t=>{
  const requests=[];const f=fixture(t,{summaryOutputLimit:()=>4096,summarize:async args=>{
    requests.push({maxTokens:args.maxTokens,compact:args.compact});return args.maxTokens<2048?{stopReason:'length',text:'truncated'}:good();
  }});
  await f.make().transform(history());assert.equal(requests[0].maxTokens,1024);
  assert.ok(requests.some(r=>r.compact));assert.ok(requests.some(r=>r.maxTokens===2048));assert.ok(requests.every(r=>r.maxTokens<=2048));assert.ok(f.events.some(e=>e.phase==='complete'));
});
test('all recovery and compatibility attempts share one budget at the unprocessed cursor',async t=>{
  let calls=0;const f=fixture(t,{summarize:async args=>{
    calls++;args.onCompatibilityRetry();return {stopReason:'length',text:'bad'};
  }});await f.make().transform(history());assert.equal(calls,3);assert.ok(f.events.some(e=>e.phase==='failed'));
  assert.ok(!fs.existsSync(f.file));
});
test('transient retries respect Retry-After and authentication never enters retry',async t=>{
  const delays=[];let calls=0;const f=fixture(t,{sleep:async ms=>delays.push(ms),summarize:async()=>++calls===1?{stopReason:'error',errorMessage:'429 busy',metadata:{status:429,headers:{'retry-after':'2'}}}:good()});
  await f.make().transform(history());assert.deepEqual(delays,[2000]);assert.ok(f.events.some(e=>e.phase==='complete'));
  const forbidden=fixture(t,{summarize:async()=>({stopReason:'error',errorMessage:'401 unauthorized'})});let n=0;
  await forbidden.make({summarize:async()=>{n++;return {stopReason:'error',errorMessage:'401 unauthorized'};}}).transform(history());assert.equal(n,1);
});
test('stopping backoff preserves saved progress and emits no final failure',async t=>{
  const abort=new AbortController();let calls=0;
  const f=fixture(t,{sleep:async(ms,signal)=>{abort.abort(new Error('stop'));signal.throwIfAborted();},summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'503 overloaded'}});
  await assert.rejects(f.make().transform([user('x'),assistant('a'.repeat(150000)),user('now')],{signal:abort.signal}),/stop/);
  assert.ok(JSON.parse(fs.readFileSync(f.file,'utf8')).pending.cursor>0);assert.ok(!f.events.some(e=>e.phase==='failed'));
});
test('existing memory waits below the original trigger; zero still disables maintenance',async t=>{
  const f=fixture(t),messages=history();await f.make().transform(messages);const saved=JSON.parse(fs.readFileSync(f.file,'utf8')),oldCut=saved.committed.cut;
  messages.push(assistant('新增已验证结果。'.repeat(800)),user('继续'));
  const control=f.make();assert.ok(estimate(messages.slice(oldCut))<32768);const count=f.calls;
  await control.transform(messages);assert.equal(f.calls,count);assert.equal(JSON.parse(fs.readFileSync(f.file,'utf8')).committed.cut,oldCut);
  const off=f.make({config:{contextTriggerTokens:0}}),before=f.calls;
  messages.push(assistant('以后'.repeat(2500)),user('继续'));await off.transform(messages);assert.equal(f.calls,before);
});
test('a giant parallel tool group is never partly replaced by an unfinished summary',async t=>{
  let calls=0;const f=fixture(t,{summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 key'}});
  const messages=[user('old'),{role:'assistant',stopReason:'toolUse',content:[{type:'toolCall',id:'x',name:'read',arguments:{}},{type:'toolCall',id:'y',name:'read',arguments:{}}]},
    {role:'toolResult',toolCallId:'x',toolName:'read',content:[{type:'text',text:'a'.repeat(150000)}]},
    {role:'toolResult',toolCallId:'y',toolName:'read',content:[{type:'text',text:'tail'}]},assistant('done'),user('now')];
  const view=await f.make().transform(messages);assert.ok(view.some(m=>m.toolCallId==='x'));assert.ok(view.some(m=>m.toolCallId==='y'));
  assert.ok(view.some(m=>m.content?.some(c=>c.type==='toolCall'&&c.id==='x')));
});
test('small-window summary requests reserve both the exact prompt and output',async t=>{
  const f=fixture(t,{config:{contextWindow:8192,contextTriggerTokens:6000},summarize:async args=>{
    assert.ok(estimate(summaryContext(args.previous,args.text,args.compact))+args.maxTokens<=Math.floor(8192*.9));return good();
  }});
  await f.make().transform(history());assert.ok(f.events.some(e=>e.phase==='complete'));
});
test('long server backoff ends maintenance without sleeping or looping',async t=>{
  let calls=0;const f=fixture(t,{sleep:async()=>assert.fail('must not sleep'),summarize:async()=>{calls++;return {stopReason:'error',errorMessage:'429 wait',metadata:{status:429,headers:{'retry-after':'61'}}};}});
  await f.make().transform(history());assert.equal(calls,1);assert.ok(f.events.find(e=>e.phase==='failed').text.includes('超过 30 秒'));
});
test('authentication and invalid parameters win over misleading context-limit wording',async t=>{
  for(const reason of ['401 maximum context length exceeded','400 Invalid parameter: context length limit','403 context limit','400 insufficient_quota context limit']){
    let calls=0;const f=fixture(t,{summarize:async()=>{calls++;return {stopReason:'error',errorMessage:reason};}});
    await f.make().transform(history());assert.equal(calls,1,reason);
  }
});
test('writing the next progress fails without advancing the previously durable cursor',async t=>{
  let calls=0,saved;const f=fixture(t,{summarize:async()=>{
    if(++calls===2){saved=fs.readFileSync(f.file,'utf8');fs.renameSync(f.file,f.file+'.saved');fs.mkdirSync(f.file);}return good();
  }}),messages=[user('old'),assistant('a'.repeat(150000)),user('current')];
  const view=await f.make().transform(messages);assert.deepEqual(view,messages);assert.ok(saved);
  fs.rmdirSync(f.file);fs.renameSync(f.file+'.saved',f.file);let first;
  const cursor=JSON.parse(saved).pending.cursor;
  await f.make({summarize:async args=>{first??=args;return good();}}).transform(messages);
  assert.ok(textTokens(first.text)>0&&textTokens(first.text)<=32768);assert.ok(cursor>0);assert.ok(f.events.some(e=>e.phase==='failed'));
});
test('UTF-16 progress never divides a surrogate pair when resuming an image-heavy history',async t=>{
  let calls=0;const messages=[user('old'),assistant('😀'.repeat(40000)),user('now')];
  const f=fixture(t,{summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 key'}});
  await f.make().transform(messages);const state=JSON.parse(fs.readFileSync(f.file,'utf8'));assert.ok(state.pending.cursor>0);
  let resumed;await f.make({summarize:async args=>{resumed??=args.text;return good();}}).transform(messages);
  assert.ok(!/^[\uDC00-\uDFFF]/.test(resumed));
});
test('a malformed pending cursor at the end is rejected instead of spinning without progress',async t=>{
  let calls=0;const f=fixture(t,{summarize:async()=>++calls===1?good():{stopReason:'error',errorMessage:'401 key'}});
  const messages=[user('old'),assistant('a'.repeat(150000)),user('now')];await f.make().transform(messages);
  const state=JSON.parse(fs.readFileSync(f.file,'utf8'));state.pending.cursor=('[user]\nold\n\n[assistant 未经工具验证的模型陈述]\n'+'a'.repeat(150000)).length;
  fs.writeFileSync(f.file,JSON.stringify(state));let previous;
  await f.make({summarize:async args=>{previous??=args.previous;return good();}}).transform(messages);
  assert.equal(previous,'');assert.ok(f.events.some(e=>e.phase==='invalid'));
});
