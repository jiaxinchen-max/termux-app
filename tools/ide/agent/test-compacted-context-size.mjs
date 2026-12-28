import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import http from 'node:http';
import readline from 'node:readline';
import {spawn} from 'node:child_process';
import {randomUUID} from 'node:crypto';
import {fileURLToPath} from 'node:url';
import {distinctToolchainGuide} from '../../../termux-ui/src/main/assets/ide/agent/context-guide.mjs';
import {memoryContext} from '../../../termux-ui/src/main/assets/ide/agent/context.mjs';
import {contextWindow,estimate} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
import {SNAPSHOT,contextSnapshots} from '../../../termux-ui/src/main/assets/ide/agent/context-snapshots.mjs';

const shared='# Project\n\n## Shared\n\nSAFE_SHARED_RULE\n\n',guide=shared+'## Builtin\n\nBUILTIN_ONLY_RULE\n',projectRules=shared+'## Project\n\nPROJECT_ONLY_RULE\n';
const user=content=>({role:'user',content,timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],stopReason:'stop',timestamp:2});
const rule=content=>({role:'custom',customType:SNAPSHOT,content,timestamp:3});
const good=async()=>({text:'目标与用户要求保留，继续核对工具执行结果。',stopReason:'stop'});
function directory(t){const root=fs.mkdtempSync('build/agent-tmp/context-size-');t.after(()=>fs.rmSync(root,{recursive:true,force:true}));return path.resolve(root);}
function control(t,extra={}){const root=directory(t),file=path.join(root,'checkpoint.json'),events=[];return {file,events,make:(options={})=>contextWindow({file,emit:e=>events.push(e),summarize:good,config:{contextTriggerTokens:0},...extra,...options})};}
const lastUsage=events=>events.findLast(e=>e.type==='context_usage');
function paired(view){const pending=new Set();for(const m of view){if(m.role==='assistant')for(const c of m.content)if(c.type==='toolCall')pending.add(c.id);if(m.role==='toolResult'){assert.ok(pending.delete(m.toolCallId));}}assert.equal(pending.size,0);}
function exchange(ids,text='result',image=false){return [{role:'assistant',stopReason:'toolUse',content:ids.map(id=>({type:'toolCall',id,name:image?'ide_screenshot':'read',arguments:{path:id}}))},...ids.toReversed().map(id=>({role:'toolResult',toolName:image?'ide_screenshot':'read',toolCallId:id,content:[{type:'text',text},...(image?[{type:'image',mimeType:'image/png',data:id}]:[])]}))];}

test('identical complete sections are reused while differing rules and source files remain exact',t=>{
  const root=directory(t);fs.writeFileSync(path.join(root,'AGENTS.md'),projectRules);
  const memory=memoryContext({project:root,toolchainGuide:guide,userMemory:path.join(root,'u.md'),projectMemory:path.join(root,'m.md')},p=>path.resolve(root,p),x=>x);
  const prompt=memory.prompt();assert.equal(prompt.split('SAFE_SHARED_RULE').length-1,1);
  for(const text of ['BUILTIN_ONLY_RULE','PROJECT_ONLY_RULE',projectRules,'已复用项目根 AGENTS.md'])assert.ok(prompt.includes(text));
  assert.equal(fs.readFileSync(path.join(root,'AGENTS.md'),'utf8'),projectRules);assert.equal(memory.prompt(),prompt);
  fs.writeFileSync(path.join(root,'AGENTS.md'),projectRules.replace('SAFE_SHARED_RULE','CHANGED_PROJECT_RULE'));
  assert.ok(memory.prompt().includes('SAFE_SHARED_RULE'));assert.ok(memory.prompt().includes('CHANGED_PROJECT_RULE'));
});
test('an entirely identical guide has no empty ancestor headings and handles CRLF without changing source',()=>{
  assert.deepEqual(distinctToolchainGuide(guide,guide),{text:'',removed:2});
  assert.deepEqual(distinctToolchainGuide(guide,guide.replace(/\n/g,'\r\n')),{text:'',removed:2});
  const remaining=distinctToolchainGuide(guide,projectRules);assert.equal(remaining.removed,1);assert.equal(remaining.text,'# Project\n\n## Builtin\n\nBUILTIN_ONLY_RULE\n');
});
test('identical lines do not replace a changed chapter, path, or ancestor condition',()=>{
  for(const project of [guide.replace('SAFE_SHARED_RULE','SAFE_SHARED_RULE\nEXTRA_CONDITION'),guide.replace('# Project','# Other'),
    'Only examples below.\n'+guide,guide.replace('# Project\n\n','# Project\n\nOnly in tests.\n\n')]){
    const result=distinctToolchainGuide(guide,project);assert.ok(result.text.includes('SAFE_SHARED_RULE'));
  }
  const changed=distinctToolchainGuide('# P\n\n## Rule\n\nUse /real/path.\n','# P\n\n## Rule\n\nUse /other/path.\n');assert.equal(changed.removed,0);
});
test('fenced examples, quoted documents, wrappers and ambiguous headings cannot erase rules',()=>{
  for(const project of ['```md\n'+guide+'```\n','~~~md\n'+guide+'~~~\n',guide.split('\n').map(x=>'> '+x).join('\n'),
    '<details>\n'+guide+'</details>\n',guide+'```\nunclosed',guide+shared,guide+'Title\n=====\n']){
    assert.deepEqual(distinctToolchainGuide(guide,project),{text:guide,removed:0});
  }
  const code='# P\n\n## Rule\n\n```sh\n# a comment\n## not a chapter\n```\n';
  assert.deepEqual(distinctToolchainGuide(code,code),{text:'',removed:1});
});
test('nested rules and reference memories cannot replace a project-wide guide',t=>{
  const root=directory(t),nested=path.join(root,'src');fs.mkdirSync(nested);
  fs.writeFileSync(path.join(root,'AGENTS.md'),'# Custom root\n\nROOT_RULE\n');fs.writeFileSync(path.join(nested,'AGENTS.md'),guide);
  fs.writeFileSync(path.join(root,'m.md'),guide);fs.writeFileSync(path.join(root,'u.md'),guide);
  const memory=memoryContext({project:root,toolchainGuide:guide,userMemory:path.join(root,'u.md'),projectMemory:path.join(root,'m.md')},p=>path.resolve(root,p),x=>x);memory.discover(nested);
  const prompt=memory.prompt();assert.ok(prompt.includes('IDE 内置工具链说明\n'+guide));assert.equal(prompt.split('SAFE_SHARED_RULE').length-1,4);
});
test('deduplicated snapshot changes append only once and never mutate a sent prefix',t=>{
  const root=directory(t),config={project:root,toolchainGuide:guide,userMemory:path.join(root,'u.md'),projectMemory:path.join(root,'m.md')};fs.writeFileSync(path.join(root,'AGENTS.md'),projectRules);
  const messages=[user('goal')],journal=[],owned={agent:{state:{messages}},sessionManager:{appendCustomMessageEntry(...args){journal.push(args);return journal.length;},getEntry(){return {timestamp:new Date(1).toISOString()};}}};
  const snapshot=contextSnapshots(owned,memoryContext(config,p=>path.resolve(root,p),x=>x));snapshot(messages);const prefix=structuredClone(messages);
  snapshot(messages);assert.equal(journal.length,1);fs.writeFileSync(path.join(root,'AGENTS.md'),projectRules+'\nNew rule.\n');snapshot(messages);
  assert.deepEqual(messages.slice(0,-1),prefix);assert.equal(journal.length,2);
});
test('ordinary compaction uses an 8K recent target without mutating history and reopens unchanged',async t=>{
  const f=control(t),messages=[user('EXACT_CURRENT_USER'),rule('EXACT_RULE'),...Array.from({length:24},(_,i)=>answer('result '+i+' '+ 'a'.repeat(3000)))],raw=structuredClone(messages);
  const view=await f.make().transform(messages,{force:true}),usage=lastUsage(f.events);
  assert.ok(usage.breakdown.recent<8192);assert.ok(view.some(m=>m.content==='EXACT_CURRENT_USER'));assert.ok(view.some(m=>m.content==='EXACT_RULE'));
  assert.deepEqual(messages,raw);assert.deepEqual(await f.make({summarize:()=>assert.fail('do not resummarize')}).transform(messages),view);
});
test('latest parallel exchanges are retained whole even when they exceed the 8K target',async t=>{
  const f=control(t),messages=[user('CURRENT_USER'),answer('a'.repeat(60000)),...exchange(['a','b'],'x'.repeat(15000))];
  const view=await f.make().transform(messages,{force:true});paired(view);
  assert.deepEqual(view.slice(-3),messages.slice(-3));assert.ok(lastUsage(f.events).breakdown.recent>8192);
});
test('a trailing metadata snapshot does not make the latest oversized parallel exchange disposable',async t=>{
  const f=control(t),messages=[user('CURRENT_USER'),answer('a'.repeat(60000)),...exchange(['a','b'],'x'.repeat(15000)),rule('LATEST_RULE')];
  const view=await f.make().transform(messages,{force:true});paired(view);assert.deepEqual(view.slice(-3),messages.slice(-4,-1));assert.deepEqual(view[0],messages.at(-1));
  assert.ok(lastUsage(f.events).breakdown.recent>8192);
  await assert.rejects(f.make({config:{contextWindow:8192}}).transform(messages),/超过模型可用上下文/);
});
test('the 8K target does not introduce automatic maintenance below the threshold',async()=>{
  const messages=[user('goal'),answer('a'.repeat(60000)),user('continue')],events=[];
  await contextWindow({config:{contextWindow:1000000},summarize:()=>assert.fail('not over threshold'),emit:e=>events.push(e)}).transform(messages);
  assert.ok(lastUsage(events).breakdown.recent>8192);assert.equal(lastUsage(events).breakdown.summary,0);
});
test('screenshot-triggered compaction keeps two complete image exchanges even with a longer tail',async t=>{
  const f=control(t),messages=[user('current'),...Array.from({length:9},(_,i)=>exchange(['frame-'+i],'shot',true)).flat(),answer('x'.repeat(40000))];
  const view=await f.make().transform(messages);paired(view);assert.equal(view.flatMap(m=>m.content??[]).filter(c=>c.type==='image').length,2);
  assert.deepEqual(view.filter(m=>m.role==='toolResult').map(m=>m.toolCallId),['frame-7','frame-8']);assert.ok(lastUsage(f.events).breakdown.recent>8192);
  assert.equal(f.events.find(e=>e.phase==='complete').reason,'screenshots');
});
test('breakdown covers exactly the returned view with images, snapshots and failed-message filtering',async()=>{
  const fixed={system:'system',tools:[{name:'read',parameters:{type:'object'}}]},events=[];
  const messages=[user('goal'),rule('rules'),...exchange(['a'],'pixels',true),{...answer('discarded'),stopReason:'error'}];
  const view=await contextWindow({fixed:()=>fixed,summarize:good,emit:e=>events.push(e)}).transform(messages),usage=lastUsage(events),parts=usage.breakdown;
  assert.equal(usage.localTokens,estimate(fixed)+estimate(view));assert.equal(Object.values(parts).reduce((a,b)=>a+b),usage.localTokens);assert.equal(usage.tokens,usage.localTokens);
  assert.equal(parts.summary,0);assert.equal(parts.rules,estimate(messages[1])+4);assert.ok(parts.recent>=4096);assert.ok(!JSON.stringify(usage).includes('pixels'));assert.ok(!JSON.stringify(usage).includes('discarded'));
});
test('calibrated totals keep their local components and new views never reuse old components',async t=>{
  const f=control(t),control_=f.make(),messages=[user('goal'),rule('rules'),answer('a'.repeat(90000)),answer('tail')];
  let view=await control_.transform(messages,{force:true}),usage=lastUsage(f.events);assert.equal(usage.breakdown.summary,estimate(view[1])+4);
  control_.observe({input:usage.localTokens*2});messages.push(user('NEW_USER'),rule('NEW_RULE'));
  view=await control_.transform(messages);usage=lastUsage(f.events);assert.equal(usage.source,'calibrated');assert.ok(usage.tokens>usage.localTokens);
  assert.equal(usage.localTokens,estimate({})+estimate(view));assert.equal(usage.breakdown.rules,estimate(messages.at(-1))+4);
});

test('real pinned SDK sends compacted paired history and one copy of shared rules with an append-stable next request',{skip:!process.env.AGENT_TEST_ENGINE},async t=>{
  const root=directory(t),project=path.join(root,'project'),conversation=path.join(root,randomUUID());fs.mkdirSync(project);fs.mkdirSync(path.join(conversation,'sdk'),{recursive:true});fs.writeFileSync(path.join(project,'AGENTS.md'),projectRules);
  const messages=[user('CURRENT_USER'),...Array.from({length:24},(_,i)=>answer('OLD_'+i+' '+'a'.repeat(3000))),...exchange(['left','right'])];
  const rows=[{type:'session',version:3,id:randomUUID(),timestamp:new Date().toISOString(),cwd:project}];let parentId=null;
  for(const message of messages){const id=randomUUID();rows.push({type:'message',id,parentId,timestamp:new Date().toISOString(),message:{...message,...(message.role==='assistant'?{api:'openai-completions',provider:'termux-ide',model:'fixture',usage:{input:1,output:1,totalTokens:2,cacheRead:0,cacheWrite:0,cost:{input:0,output:0,total:0,cacheRead:0,cacheWrite:0}}}:{})}});parentId=id;}
  fs.writeFileSync(path.join(conversation,'sdk/history.jsonl'),rows.map(row=>JSON.stringify(row)).join('\n')+'\n');
  const requests=[],server=http.createServer(async(req,res)=>{let raw='';for await(const chunk of req)raw+=chunk;requests.push(JSON.parse(raw));res.writeHead(200,{'content-type':'text/event-stream'});const delta=(content,finish_reason=null)=>'data: '+JSON.stringify({id:'fixture',object:'chat.completion.chunk',created:1,model:'fixture',choices:[{index:0,delta:{role:'assistant',content},finish_reason}]})+'\n\n';res.end(delta('已保留目标与约束，继续验证。')+delta('','stop')+'data: [DONE]\n\n');});
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));t.after(()=>{server.closeAllConnections();server.close();});
  const bridge=fileURLToPath(new URL('../../../termux-ui/src/main/assets/ide/agent/bridge.mjs',import.meta.url)),child=spawn(process.execPath,[bridge],{stdio:['pipe','pipe','pipe']});t.after(()=>child.kill());
  let errors='';child.stderr.on('data',chunk=>errors+=chunk);const events=[],lines=readline.createInterface({input:child.stdout});lines.on('line',line=>events.push(JSON.parse(line)));t.after(()=>lines.close());
  const send=value=>child.stdin.write(JSON.stringify(value)+'\n');
  const wait=async(predicate)=>{const end=Date.now()+20000;while(!predicate()){if(child.exitCode!==null||Date.now()>end)throw new Error(errors+' '+JSON.stringify(events));await new Promise(r=>setTimeout(r,15));}};
  send({type:'configure',engine:process.env.AGENT_TEST_ENGINE,project,state:conversation,conversation,userMemory:path.join(root,'u.md'),projectMemory:path.join(root,'m.md'),toolchainGuide:guide,environment:'FIXTURE_ENV',apiKey:'fake-local-only',baseUrl:`http://127.0.0.1:${server.address().port}/v1`,model:'fixture',mode:'plan',tools:[],maxTokens:0,contextWindow:131072,contextTriggerTokens:0});
  await wait(()=>events.some(e=>e.type==='ready'));assert.equal(requests.length,0);send({type:'compact'});await wait(()=>events.filter(e=>e.type==='done').length===1);
  assert.equal(requests.length,1,'one summary, no extra maintenance');assert.ok(lastUsage(events).breakdown.recent<8192);
  send({type:'prompt',text:'NEW_REQUEST',images:[]});await wait(()=>events.filter(e=>e.type==='done').length===2);assert.equal(requests.length,2);
  const wire=requests[1].messages,serialized=JSON.stringify(wire);assert.equal(serialized.split('SAFE_SHARED_RULE').length-1,1);for(const text of ['PROJECT_ONLY_RULE','BUILTIN_ONLY_RULE','NEW_REQUEST'])assert.ok(serialized.includes(text));
  const calls=wire.flatMap(m=>m.tool_calls??[]).map(c=>c.id);assert.deepEqual(calls,['left','right']);assert.deepEqual(wire.filter(m=>m.role==='tool').map(m=>m.tool_call_id),['right','left']);
  send({type:'prompt',text:'NEXT_REQUEST',images:[]});await wait(()=>events.filter(e=>e.type==='done').length===3);assert.equal(requests.length,3);assert.deepEqual(requests[2].messages.slice(0,wire.length),wire);
  assert.ok(!events.some(e=>['approval','ide_request','tool_start'].includes(e.type)));child.stdin.end();await new Promise(resolve=>child.on('exit',resolve));
});
