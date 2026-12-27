// Uses only a local simulated service; install the pinned SDK in a disposable engine directory.
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import {spawn} from 'node:child_process';
import readline from 'node:readline';
const repo=path.resolve(path.dirname(new URL(import.meta.url).pathname),'../../..');
const engine=process.env.AGENT_TEST_ENGINE;
if(!engine)throw new Error('Set AGENT_TEST_ENGINE to an installed pi-coding-agent 0.73.1 test engine');
const root=fs.mkdtempSync(path.join(os.tmpdir(),'long-session-sdk-'));
const project=path.join(root,'project');fs.mkdirSync(project);fs.writeFileSync(path.join(project,'AGENTS.md'),'CURRENT_RULE_A');
for(const dir of ['state','conversation'])fs.mkdirSync(path.join(root,dir));
const requests=[];let refusal=false,screenshotsRemaining=0;
const server=http.createServer(async(req,res)=>{
  let body='';for await(const chunk of req)body+=chunk;
  const payload=JSON.parse(body);requests.push(payload);const n=requests.length;
  if(refusal){refusal=false;res.writeHead(400,{'content-type':'application/json'});res.end(JSON.stringify({error:{message:'Unknown parameter: stream_options',type:'invalid_request_error',code:'unsupported_parameter'}}));return;}
  res.writeHead(200,{'content-type':'text/event-stream'});
  const send=(delta,finish_reason=null)=>res.write('data: '+JSON.stringify({id:'fixture',object:'chat.completion.chunk',created:1,model:'fixture',choices:[{index:0,delta,finish_reason}]})+'\n\n');
  if(screenshotsRemaining&&payload.tools?.some(t=>t.function?.name==='ide_screenshot')){
    send({role:'assistant',tool_calls:[{index:0,id:'shot-'+screenshotsRemaining--,type:'function',function:{name:'ide_screenshot',arguments:'{}'}}]});send({},'tool_calls');
  }
  else if(n===1){send({role:'assistant',tool_calls:[{index:0,id:'call-1',type:'function',function:{name:'read',arguments:'{"path":"AGENTS.md"}'}}]});send({},'tool_calls');}
  else{send({role:'assistant',reasoning_content:'visible thought'});send({content:n===2?'verified history '.repeat(15000):'done-'+n});send({},'stop');}
  res.write('data: '+JSON.stringify({id:'fixture',choices:[],usage:{prompt_tokens:1000+n,completion_tokens:10,prompt_tokens_details:{cached_tokens:500},completion_tokens_details:{reasoning_tokens:4}}})+'\n\n');res.end('data: [DONE]\n\n');
});
await new Promise(r=>server.listen(0,'127.0.0.1',r));
const config={type:'configure',apiKey:'fixture-key-no-service',model:'fixture',baseUrl:`http://127.0.0.1:${server.address().port}/v1`,project,
  engine,state:path.join(root,'state'),conversation:path.join(root,'conversation'),userMemory:path.join(root,'user.md'),projectMemory:path.join(root,'memory.md'),
  mode:'plan',tools:['read','memory'],maxTokens:0,environment:'constant test environment',contextWindow:1048576,contextWindowSource:'cached'};
let child,events=[],stderr='',lines,pending;
function launch(){
  child=spawn(process.execPath,[path.join(repo,'termux-ui/src/main/assets/ide/agent/bridge.mjs')],{stdio:['pipe','pipe','pipe']});
  child.stderr.on('data',b=>stderr+=b);lines=readline.createInterface({input:child.stdout});
  lines.on('line',line=>{const e=JSON.parse(line);events.push(e);
    // A local tool double: no device capture or input is performed.
    if(e.type==='ide_request'&&e.tool==='ide_screenshot')child.stdin.write(JSON.stringify({type:'ide_response',id:e.id,
      result:{data:'/9j/AA==',mime_type:'image/jpeg',width:1,height:1,frame_id:e.id}})+'\n');
    pending?.();});child.stdin.write(JSON.stringify(config)+'\n');
}
async function wait(type,from=0){
  const until=performance.now()+20000;
  while(!events.slice(from).some(e=>e.type===type)){
    if(child.exitCode!==null)throw new Error('bridge exited '+child.exitCode+' '+stderr+' '+JSON.stringify(events));
    if(performance.now()>until)throw new Error('timeout '+type+' '+stderr+' '+JSON.stringify(events));
    await new Promise(r=>{const timer=setTimeout(r,30);pending=()=>{clearTimeout(timer);r();};});pending=undefined;
  }
}
async function prompt(text){const from=events.length;child.stdin.write(JSON.stringify({type:'prompt',text,images:[]})+'\n');await wait('done',from);assert.ok(!events.slice(from).some(e=>e.type==='error'),JSON.stringify(events.slice(from)));}
async function stop(){const current=child;current.stdin.end();await new Promise(r=>current.on('exit',r));lines.close();}
try{
  launch();await wait('ready');await prompt('first');await prompt('continue');
  assert.equal(requests.length,3);for(const req of requests)assert.deepEqual(req.stream_options,{include_usage:true});
  assert.deepEqual(requests[1].messages.slice(0,requests[0].messages.length),requests[0].messages);
  assert.deepEqual(requests[2].messages.slice(0,requests[1].messages.length),requests[1].messages);
  const snapshots=req=>req.messages.filter(m=>JSON.stringify(m.content).includes('[当前上下文快照]'));
  assert.equal(snapshots(requests[2]).length,1,'same tool loop cannot append duplicate snapshots');
  fs.writeFileSync(path.join(project,'AGENTS.md'),'CURRENT_RULE_B');await prompt('use current rule');
  assert.equal(snapshots(requests[3]).length,2);assert.ok(JSON.stringify(requests[3].messages.at(-1)).includes('CURRENT_RULE_B'));
  assert.deepEqual(requests[3].messages.slice(0,requests[2].messages.length),requests[2].messages);
  const metrics=events.filter(e=>e.type==='request_metrics');assert.equal(metrics.length,4);assert.equal(metrics.at(-1).input_tokens,1004);assert.equal(metrics.at(-1).cache_read_tokens,500);
  assert.deepEqual(metrics.map(e=>e.request_prefix.state),['initial','appended','appended','appended']);
  for(let i=1;i<metrics.length;i++){
    const prefix=metrics[i].request_prefix;assert.equal(prefix.shared_messages,requests[i-1].messages.length);
    assert.equal(prefix.first_changed_message,null);assert.equal(prefix.fixed_unchanged,true);
    assert.equal(prefix.previous_request_id,metrics[i-1].request_id);assert.equal(prefix.previous_attempt,metrics[i-1].attempt);
  }
  assert.equal(metrics.at(-1).reasoning_tokens,4);assert.equal(metrics.at(-1).uncached_input_tokens,504);
  assert.ok(metrics[0].first_tool_ms>=0);assert.equal(metrics[0].first_thinking_ms,null);
  assert.ok(metrics[1].first_thinking_ms>=0);
  assert.ok(metrics.every(e=>e.first_response_ms!==null&&e.first_text_ms===null||e.first_text_ms>=0));
  const compactStart=events.length;child.stdin.write(JSON.stringify({type:'compact'})+'\n');await wait('done',compactStart);
  assert.ok(events.slice(compactStart).some(e=>e.type==='context_compaction'&&e.phase==='complete'),'manual compaction completed');
  const checkpoint=JSON.parse(fs.readFileSync(path.join(config.conversation,'context-checkpoint.json')));assert.ok(checkpoint.committed);
  assert.equal(checkpoint.version,3);assert.ok(Array.isArray(checkpoint.committed.anchors));
  await prompt('first request after compaction');const compacted=requests.at(-1);
  await prompt('new user after compaction');const appendedUser=requests.at(-1);
  assert.deepEqual(appendedUser.messages.slice(0,compacted.messages.length),compacted.messages);
  fs.writeFileSync(path.join(project,'AGENTS.md'),'CURRENT_RULE_C');await prompt('new rule after compaction');
  assert.deepEqual(requests.at(-1).messages.slice(0,appendedUser.messages.length),appendedUser.messages);
  assert.deepEqual(events.filter(e=>e.type==='request_metrics'&&e.purpose==='main').slice(-2).map(e=>e.request_prefix.state),['appended','appended']);
  const summaryRequests=requests.filter(r=>!r.tools?.length);assert.ok(summaryRequests.length>0);
  assert.ok(summaryRequests.every(r=>r.max_tokens===1024||r.max_completion_tokens===1024));
  await stop();events=[];launch();await wait('ready');await prompt('after restart');
  const restored=requests.at(-1);
  assert.ok(!events.some(e=>e.type==='context_compaction'&&e.phase==='invalid'),JSON.stringify(events.filter(e=>e.type==='context_compaction')));
  assert.equal(snapshots(restored).length,2,'frozen checkpoint snapshot and newly appended snapshot both survive');
  assert.ok(JSON.stringify(snapshots(restored)[0]).includes('CURRENT_RULE_B'));
  assert.ok(JSON.stringify(snapshots(restored).at(-1)).includes('CURRENT_RULE_C'));
  assert.ok(!events.some(e=>e.type==='context_compaction'&&e.phase==='invalid'),'restored snapshot timestamps preserve checkpoint digest');
  assert.equal(restored.messages[0].content,requests[3].messages[0].content);
  assert.equal(events.find(e=>e.type==='request_metrics').request_prefix.state,'initial','restart never reuses private fingerprint key');
  refusal=true;await prompt('capability fallback');assert.ok(requests.at(-2).stream_options);assert.equal(requests.at(-1).stream_options,undefined);
  assert.deepEqual(events.filter(e=>e.type==='request_metrics').slice(-2).map(e=>e.attempt),[0,1]);
  const retry=events.filter(e=>e.type==='request_metrics').slice(-2);
  assert.equal(retry[1].request_prefix.state,'identical');assert.equal(retry[1].request_prefix.previous_request_id,retry[0].request_id);
  assert.equal(retry[1].request_prefix.previous_attempt,0);
  await stop();events=[];const imageStart=requests.length;
  config.conversation=path.join(root,'screenshots');fs.mkdirSync(config.conversation);config.tools=['ide_screenshot'];config.contextTriggerTokens=0;
  screenshotsRemaining=9;launch();await wait('ready');await prompt('inspect nine frames');
  const imageRequests=requests.slice(imageStart).filter(r=>r.tools?.some(t=>t.function?.name==='ide_screenshot'));
  const imageCount=r=>r.messages.flatMap(m=>Array.isArray(m.content)?m.content:[]).filter(c=>c.type==='image_url').length;
  assert.deepEqual(imageRequests.map(imageCount),[0,1,2,3,4,5,6,7,8,2]);
  for(let i=1;i<9;i++)assert.deepEqual(imageRequests[i].messages.slice(0,imageRequests[i-1].messages.length),imageRequests[i-1].messages);
  assert.ok(events.some(e=>e.type==='context_compaction'&&e.phase==='complete'&&e.reason==='screenshots'));
  const imageMetrics=events.filter(e=>e.type==='request_metrics'&&e.purpose==='main');
  assert.deepEqual(imageMetrics.map(e=>e.request_prefix.state),['initial',...Array(8).fill('appended'),'rewritten']);
  assert.ok(events.some(e=>e.type==='request_metrics'&&e.purpose==='summary'));
  console.log(JSON.stringify({passed:true,sdk:'pi-coding-agent 0.73.1 / openai 6.26.0',httpRequests:requests.length,
    checks:['parsed SSE usage and reasoning counts','stable wire prefix and private diagnostics','single snapshot across tools','rules refresh','journal restart',
      'compaction checkpoint restart','stable user and rules append after compaction','1024-token maintenance output',
      'strict capability retry and attempt linkage','eight screenshot append-only requests','ninth screenshot safe compaction'],realProvider:false,realDevice:false}));
}finally{if(child?.exitCode===null)child.kill();await new Promise(r=>server.close(r));fs.rmSync(root,{recursive:true,force:true});}
