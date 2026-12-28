import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import http from 'node:http';
import readline from 'node:readline';
import {spawn} from 'node:child_process';
import {randomUUID} from 'node:crypto';
import {fileURLToPath} from 'node:url';
import {contextWindow,estimate} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
import {SNAPSHOT,isSnapshot} from '../../../termux-ui/src/main/assets/ide/agent/context-snapshots.mjs';

const user=text=>({role:'user',content:[{type:'text',text}],timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],stopReason:'stop',timestamp:2});
const rule=text=>({role:'custom',customType:SNAPSHOT,content:text,timestamp:3});
const exchange=(id,image=false)=>[{role:'assistant',stopReason:'toolUse',content:['a','b'].map(n=>({type:'toolCall',id:id+n,name:image?'ide_screenshot':'read',arguments:{}}))},
  ...['b','a'].map(n=>({role:'toolResult',toolCallId:id+n,toolName:image?'ide_screenshot':'read',content:[{type:'text',text:'result'},...(image?[{type:'image',mimeType:'image/png',data:id+n}]:[])]}))];
function fixture(t,options={}){
  const root=fs.mkdtempSync('build/agent-tmp/cache-prefix-');t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
  const file=path.join(root,'checkpoint.json'),events=[];let summaries=0;
  return {file,events,make:extra=>contextWindow({file,config:{contextTriggerTokens:0},emit:e=>events.push(e),
    summarize:async()=>({text:'历史摘要 '+(++summaries),stopReason:'stop'}),...options,...extra})};
}
const summary=view=>view.find(m=>m.content?.[0]?.text?.startsWith('以下是较早会话'));
function paired(view){const calls=new Set();for(const m of view){if(m.role==='assistant')for(const c of m.content)if(c.type==='toolCall')calls.add(c.id);if(m.role==='toolResult')assert.ok(calls.delete(m.toolCallId));}assert.equal(calls.size,0);}

test('the first request hoists only the latest complete rule without changing user or tool order',async t=>{
  const f=fixture(t),messages=[user('task'),rule('superseded'),answer('work'),rule('CURRENT_RULE'),...exchange('last')],original=structuredClone(messages);
  const view=await f.make().transform(messages);assert.deepEqual(view[0],messages[3]);
  assert.deepEqual(view.slice(1),messages.filter(m=>!isSnapshot(m)));assert.equal(view.filter(isSnapshot).length,1);paired(view);assert.deepEqual(messages,original);
  messages.push(answer('next'),user('continue'));assert.deepEqual((await f.make().transform(messages)).slice(0,view.length),view);
});
test('unchanged rules survive repeated manual compactions and checkpoint reopening ahead of each summary',async t=>{
  const f=fixture(t),control=f.make(),messages=[user('EXACT_USER'),rule('EXACT_RULE'),...Array.from({length:24},(_,i)=>answer('history '+i+' '+ 'a'.repeat(3000)))];
  const first=await control.transform(messages);let previous;
  for(let i=0;i<3;i++){
    const original=structuredClone(messages),view=await control.transform(messages,{force:true});
    assert.deepEqual(view[0],first[0]);assert.equal(summary(view),view[1]);if(previous)assert.notDeepEqual(summary(view),summary(previous));
    assert.ok(view.some(m=>m.content?.[0]?.text==='EXACT_USER'));assert.deepEqual(messages,original);
    assert.deepEqual(await f.make({summarize:()=>assert.fail('checkpoint must reopen')}).transform(messages),view);
    const usage=f.events.findLast(e=>e.type==='context_usage');assert.equal(usage.breakdown.summary,estimate(view[1])+4);
    assert.equal(usage.breakdown.rules,estimate(view[0])+4);assert.equal(usage.localTokens,estimate({})+estimate(view));
    previous=view;messages.push(...Array.from({length:10},(_,n)=>answer('later '+i+' '+n+' '+ 'b'.repeat(3000))));
  }
});
test('rule updates replace the header immediately while user anchors stay fixed until the next compaction',async t=>{
  const f=fixture(t),control=f.make(),messages=[user('FIRST_USER'),rule('OLD_RULE'),answer('a'.repeat(60000)),answer('tail')];
  const first=await control.transform(messages,{force:true});messages.push(user('NEW_USER'),rule('NEW_RULE'),...exchange('new'));
  const original=structuredClone(messages),view=await control.transform(messages);assert.equal(view[0].content,'NEW_RULE');assert.equal(view.filter(isSnapshot).length,1);
  assert.deepEqual(view.slice(1,first.length),first.slice(1));assert.ok(view.some(m=>m.content?.[0]?.text==='NEW_USER'));paired(view);assert.deepEqual(messages,original);
  messages.push(answer('done'));const next=await control.transform(messages);assert.deepEqual(next.slice(0,view.length),view);
});
test('token and screenshot compactions preserve the unchanged rule header and complete recent image batches',async t=>{
  for(const screenshots of [false,true]){
    const f=fixture(t,{config:{contextWindow:131072,contextTriggerTokens:screenshots?0:10000}}),control=f.make(),messages=[user('task'),rule('RULES')];
    const first=await control.transform(messages);
    messages.push(...(screenshots?Array.from({length:5},(_,i)=>exchange('frame'+i,true)).flat():Array.from({length:16},()=>answer('x'.repeat(3000)))));
    const original=structuredClone(messages),view=await control.transform(messages);assert.deepEqual(view[0],first[0]);assert.equal(summary(view),view[1]);paired(view);assert.deepEqual(messages,original);
    assert.equal(f.events.find(e=>e.phase==='complete').reason,screenshots?'screenshots':'tokens');
    if(screenshots)assert.equal(view.flatMap(m=>m.content??[]).filter(c=>c.type==='image').length,2);
  }
});
test('failed and cancelled compactions retain latest rules and exact raw messages',async t=>{
  const f=fixture(t),messages=[user('task'),rule('OLD'),answer('a'.repeat(60000)),rule('LATEST'),answer('tail')],original=structuredClone(messages);
  const view=await f.make({summarize:async()=>({stopReason:'error',errorMessage:'401 fixture'})}).transform(messages,{force:true});
  assert.equal(view[0].content,'LATEST');assert.deepEqual(view.slice(1),messages.filter(m=>!isSnapshot(m)));assert.deepEqual(messages,original);
  const abort=new AbortController();await assert.rejects(f.make({summarize:async()=>{abort.abort();return {text:'cancelled',stopReason:'stop'};}}).transform(messages,{force:true,signal:abort.signal}));
  assert.deepEqual(messages,original);assert.ok(!fs.existsSync(f.file));
});

test('pinned SDK preserves actual wire rules across two summaries, appends history and updates changed rules',{skip:!process.env.AGENT_TEST_ENGINE},async t=>{
  const f=fixture(t),root=path.resolve(path.dirname(f.file)),project=path.join(root,'project'),conversation=path.join(root,randomUUID());
  fs.mkdirSync(project);fs.mkdirSync(path.join(conversation,'sdk'),{recursive:true});fs.writeFileSync(path.join(project,'AGENTS.md'),'EXACT_CURRENT_PROJECT_RULE');
  const messages=[user('ORIGINAL_REQUEST'),...Array.from({length:24},(_,i)=>answer('history '+i+' '+ 'a'.repeat(3000))),...exchange('last')];
  const rows=[{type:'session',version:3,id:randomUUID(),timestamp:new Date().toISOString(),cwd:project}];let parentId=null;
  for(const message of messages){const id=randomUUID();rows.push({type:'message',id,parentId,timestamp:new Date().toISOString(),message:{...message,...(message.role==='assistant'?{
    api:'openai-completions',provider:'termux-ide',model:'fixture',usage:{input:1,output:1,totalTokens:2,cacheRead:0,cacheWrite:0,cost:{input:0,output:0,total:0,cacheRead:0,cacheWrite:0}}}:{})}});parentId=id;}
  const journal=path.join(conversation,'sdk/history.jsonl'),original=rows.map(row=>JSON.stringify(row)).join('\n')+'\n';fs.writeFileSync(journal,original);
  const requests=[],server=http.createServer(async(req,res)=>{
    let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);requests.push(body);
    res.writeHead(200,{'content-type':'text/event-stream'});
    const delta=(content,finish_reason=null)=>'data: '+JSON.stringify({id:'fixture',object:'chat.completion.chunk',created:1,model:'fixture',choices:[{index:0,delta:{role:'assistant',content},finish_reason}]})+'\n\n';
    res.end(delta(body.max_tokens===1024?'独立摘要 '+requests.length:'已完成验证。'+'x'.repeat(18000))+delta('','stop')+'data: [DONE]\n\n');
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));t.after(()=>{server.closeAllConnections();server.close();});
  const bridge=fileURLToPath(new URL('../../../termux-ui/src/main/assets/ide/agent/bridge.mjs',import.meta.url)),child=spawn(process.execPath,[bridge],{stdio:['pipe','pipe','pipe']});t.after(()=>child.kill());
  const events=[];let errors='';child.stderr.on('data',chunk=>errors+=chunk);const lines=readline.createInterface({input:child.stdout});lines.on('line',line=>events.push(JSON.parse(line)));t.after(()=>lines.close());
  const send=value=>child.stdin.write(JSON.stringify(value)+'\n');
  const wait=async predicate=>{const end=Date.now()+20000;while(!predicate()){if(child.exitCode!==null||Date.now()>end)throw new Error('fixture timeout: '+errors+'; event types '+events.map(e=>e.type).join(','));await new Promise(resolve=>setTimeout(resolve,15));}};
  send({type:'configure',engine:process.env.AGENT_TEST_ENGINE,project,state:conversation,conversation,userMemory:path.join(root,'u.md'),projectMemory:path.join(root,'m.md'),
    environment:'FIXTURE_ENV',apiKey:'fake-local-only',baseUrl:`http://127.0.0.1:${server.address().port}/v1`,model:'fixture',mode:'plan',tools:['read'],maxTokens:0,contextWindow:131072,contextTriggerTokens:0});
  await wait(()=>events.some(e=>e.type==='ready'));
  let done=0;
  const step=async value=>{const target=++done;send(value);await wait(()=>events.filter(e=>e.type==='done').length===target);};
  await step({type:'prompt',text:'BEFORE_COMPACTION',images:[]});await step({type:'compact'});
  await step({type:'prompt',text:'AFTER_FIRST_COMPACTION',images:[]});await step({type:'compact'});
  await step({type:'prompt',text:'AFTER_SECOND_COMPACTION',images:[]});await step({type:'prompt',text:'APPEND_ONLY',images:[]});
  assert.equal(requests.length,6,'four mains and exactly two maintenance requests');
  const mains=requests.filter(r=>r.max_tokens!==1024);assert.equal(mains.length,4);
  const snapshotIndex=mains[0].messages.findIndex(m=>JSON.stringify(m).includes('[当前上下文快照]'));assert.ok(snapshotIndex>=1);
  const prefix=mains[0].messages.slice(0,snapshotIndex+1);
  for(const main of mains){assert.deepEqual(main.messages.slice(0,prefix.length),prefix);assert.deepEqual(main.tools,mains[0].tools);
    assert.equal(JSON.stringify(main.messages).split('EXACT_CURRENT_PROJECT_RULE').length-1,1);}
  for(const main of mains.slice(1,3))assert.match(JSON.stringify(main.messages[prefix.length]),/以下是较早会话/);
  assert.notDeepEqual(mains[1].messages[prefix.length],mains[2].messages[prefix.length]);
  assert.deepEqual(mains[3].messages.slice(0,mains[2].messages.length),mains[2].messages);
  fs.writeFileSync(path.join(project,'AGENTS.md'),'REVISED_PROJECT_RULE');await step({type:'prompt',text:'CURRENT_USER_STAYS',images:[]});
  const changed=requests.at(-1);assert.ok(JSON.stringify(changed.messages[snapshotIndex]).includes('REVISED_PROJECT_RULE'));
  assert.ok(!JSON.stringify(changed.messages).includes('EXACT_CURRENT_PROJECT_RULE'));assert.deepEqual(changed.tools,mains[0].tools);
  assert.ok(JSON.stringify(changed.messages).includes('CURRENT_USER_STAYS'));assert.ok(fs.readFileSync(journal,'utf8').startsWith(original));
  assert.ok(!events.some(e=>['approval','ide_request','tool_start','error'].includes(e.type)));
  t.diagnostic(JSON.stringify({mainRequests:5,summaryRequests:2,sharedLeadingMessages:prefix.length,sharedPrefixBytes:Buffer.byteLength(JSON.stringify(prefix)),actualCacheTokens:'not measured'}));
  child.stdin.end();await new Promise(resolve=>child.on('exit',resolve));
});
