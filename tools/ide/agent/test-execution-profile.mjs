import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import http from 'node:http';
import readline from 'node:readline';
import {spawn} from 'node:child_process';
import {fileURLToPath} from 'node:url';
import {guiExecution,guiSystemPrompt} from '../../../termux-ui/src/main/assets/ide/agent/execution-profile.mjs';
import {memoryContext} from '../../../termux-ui/src/main/assets/ide/agent/context.mjs';
import {contextWindow} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
import {SNAPSHOT,isSnapshot} from '../../../termux-ui/src/main/assets/ide/agent/context-snapshots.mjs';
import {decision} from '../../../termux-ui/src/main/assets/ide/agent/ide-tools.mjs';

const gui=['ide_status','ide_run','ide_logs','ide_screenshot','ide_input'];
const user=text=>({role:'user',content:[{type:'text',text}]});
const answer=text=>({role:'assistant',stopReason:'stop',content:[{type:'text',text}]});
test('GUI profile requires explicit GUI tools and excludes coding or other-page tools',()=>{
  assert.equal(guiExecution({tools:gui}),true);
  assert.equal(guiExecution({tools:[...gui,'ide_wait']}),true);
  for(const config of [{},{tools:[]},{scope:'ui',tools:gui},{tools:gui.filter(t=>t!=='ide_input')},
    {tools:gui.filter(t=>t!=='ide_screenshot')},...['bash','read','write','edit','subagent','ui_control'].map(t=>({tools:[...gui,t]}))])
    assert.equal(guiExecution(config),false,JSON.stringify(config));
});
test('GUI prompt uses the real image protocol and does not change mode permissions',()=>{
  for(const mode of ['plan','manual','accept_edits','auto']){
    const text=guiSystemPrompt(mode);assert.ok(text.includes(mode));assert.match(text,/frame_id/);assert.match(text,/先只读截图/);
    assert.match(text,/APK 安装始终单独确认/);assert.match(text,/反复读取源码/);
    assert.match(text,/ide_run 返回 running 或 active 后先尝试 ide_screenshot/);
    assert.doesNotMatch(text,/ide_wait/);
  }
  assert.equal(decision('plan','ide_input',{}),'deny');assert.equal(decision('manual','ide_input',{}),'ask');
  assert.equal(decision('auto','ide_input',{}),'allow');
});
test('GUI context keeps custom project rules and memories intact while omitting extra build guide',t=>{
  const root=fs.mkdtempSync('build/agent-tmp/execution-');t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
  const rules='# 项目约束\n\n必须保留此自定义规则。\n',guide='# 额外编译流程\n\nBUILD_GUIDE_MARKER\n';
  fs.writeFileSync(path.join(root,'AGENTS.md'),rules);fs.writeFileSync(path.join(root,'user.md'),'USER_MEMORY');
  fs.writeFileSync(path.join(root,'project.md'),'PROJECT_MEMORY');
  const config={project:path.resolve(root),tools:gui,toolchainGuide:guide,environment:'ENV_MARKER',
    userMemory:path.join(root,'user.md'),projectMemory:path.join(root,'project.md')};
  const make=cfg=>memoryContext(cfg,p=>path.resolve(root,p),x=>x).prompt();
  const prompt=make(config);assert.ok(prompt.includes(rules));assert.ok(prompt.includes('ENV_MARKER'));
  assert.ok(prompt.includes('USER_MEMORY'));assert.ok(prompt.includes('PROJECT_MEMORY'));assert.ok(!prompt.includes('BUILD_GUIDE_MARKER'));
  assert.ok(make({...config,tools:[...gui,'read']}).includes('BUILD_GUIDE_MARKER'));
  assert.equal(fs.readFileSync(path.join(root,'AGENTS.md'),'utf8'),rules);
});
test('compaction excludes large rule snapshots but preserves current rules, task evidence and raw history',async()=>{
  const oldRule={role:'custom',customType:SNAPSHOT,content:'OLD_RULE_BODY'.repeat(8000)};
  const current={role:'custom',customType:SNAPSHOT,content:'CURRENT_RULE_BODY'.repeat(8000)};
  const messages=[user('USER_CONSTRAINT'),oldRule,answer('WORK_EVIDENCE '+ 'x'.repeat(18000)),current,answer('LATEST_RESULT')];
  const original=structuredClone(messages),requests=[];
  const view=await contextWindow({config:{contextWindow:1000000,contextTriggerTokens:0},summarize:async args=>{
    requests.push(args);return {text:'已完成工作，保留用户限制；待验证下一步。',stopReason:'stop'};
  }}).transform(messages,{force:true});
  assert.ok(requests.length>0);const text=requests.map(r=>r.text).join('');
  assert.ok(!text.includes('OLD_RULE_BODY'));assert.ok(!text.includes('CURRENT_RULE_BODY'));
  assert.ok(text.includes('USER_CONSTRAINT'));assert.ok(text.includes('WORK_EVIDENCE'));assert.ok(text.length<20000);
  assert.deepEqual(view.find(isSnapshot),current);assert.equal(view.filter(isSnapshot).length,1);assert.deepEqual(messages,original);
});

test('pinned SDK sends only GUI tools, preserves a wire prefix, and enforces Plan mode',
  {skip:!process.env.AGENT_TEST_ENGINE},async t=>{
  for(const mode of ['auto','plan']){
    const root=path.resolve(fs.mkdtempSync('build/agent-tmp/gui-sdk-'));t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
    const project=path.join(root,'project'),conversation=path.join(root,'conversation');
    fs.mkdirSync(project);fs.mkdirSync(conversation);fs.writeFileSync(path.join(project,'AGENTS.md'),'GUI_CUSTOM_RULE');
    const requests=[],traceIds=[],events=[];
    const server=http.createServer(async(req,res)=>{
      let raw='';for await(const chunk of req)raw+=chunk;const body=JSON.parse(raw);requests.push(body);
      traceIds.push(req.headers['x-client-request-id']);
      res.writeHead(200,{'content-type':'text/event-stream'});
      const id='chatcmpl-gui-'+requests.length;
      const chunk=(delta,finish_reason)=>'data: '+JSON.stringify({id,object:'chat.completion.chunk',model:'fixture',
        choices:[{index:0,delta,finish_reason}]})+'\n\n';
      const first=requests.length===1;
      const response=first?chunk({role:'assistant',tool_calls:[{index:0,id:'screen',type:'function',function:{name:'ide_screenshot',arguments:'{}'}}]},null)+chunk({},'tool_calls'):
        chunk({role:'assistant',content:'完成界面观察。'},null)+chunk({},'stop');
      const usage={prompt_tokens:100,completion_tokens:10,prompt_tokens_details:{image_tokens:first?0:42}};
      res.end(response+'data: '+JSON.stringify({id,choices:[],usage})+'\n\ndata: [DONE]\n\n');
    });
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));t.after(()=>{server.closeAllConnections();server.close();});
    const bridge=fileURLToPath(new URL('../../../termux-ui/src/main/assets/ide/agent/bridge.mjs',import.meta.url));
    const child=spawn(process.execPath,[bridge],{stdio:['pipe','pipe','pipe']});t.after(()=>child.kill());let errors='';
    child.stderr.on('data',b=>errors+=b);const send=value=>child.stdin.write(JSON.stringify(value)+'\n');
    const lines=readline.createInterface({input:child.stdout});t.after(()=>lines.close());
    lines.on('line',line=>{
      const e=JSON.parse(line);events.push(e);
      if(e.type==='ide_request')send({type:'ide_response',id:e.id,result:e.tool==='__workspace_resource'?{acquired:true}:
        {data:'/9j/AA==',mime_type:'image/jpeg',width:1,height:1,frame_id:e.id}});
    });
    const wait=async check=>{const end=Date.now()+20000;while(!check()){
      if(child.exitCode!==null||events.some(e=>e.type==='error'&&e.fatal)||Date.now()>end)throw new Error('SDK fixture failed: '+errors+' '+JSON.stringify(events.filter(e=>e.type==='error')));
      await new Promise(resolve=>setTimeout(resolve,10));
    }};
    send({type:'configure',engine:process.env.AGENT_TEST_ENGINE,project,state:conversation,conversation,
      userMemory:path.join(root,'user.md'),projectMemory:path.join(root,'project.md'),scope:'ide',tools:gui,mode,
      apiKey:'local-fixture',baseUrl:`http://127.0.0.1:${server.address().port}/v1`,model:'fixture',reasoningLevel:'low',
      reasoningFormat:'reasoning_effort',environment:'GUI_ENV',toolchainGuide:'EXTRA_BUILD_GUIDE',contextTriggerTokens:0,maxTokens:0});
    await wait(()=>events.some(e=>e.type==='ready'));send({type:'prompt',text:'操作当前计算器',images:[]});
    await wait(()=>events.some(e=>e.type==='done'));assert.equal(requests.length,2);
    const expected=mode==='plan'?gui.filter(n=>!['ide_input','ide_run'].includes(n)):gui;
    for(const req of requests){
      assert.deepEqual(req.tools.map(t=>t.function.name).sort(),[...expected].sort());
      assert.equal(req.reasoning_effort,'low');assert.equal(req.max_tokens,undefined);
      const text=JSON.stringify(req.messages);assert.ok(text.includes('GUI_CUSTOM_RULE'));assert.ok(text.includes('GUI_ENV'));
      assert.ok(!text.includes('EXTRA_BUILD_GUIDE'));assert.ok(text.includes('最小必要动作'));
    }
    assert.deepEqual(requests[1].messages.slice(0,requests[0].messages.length),requests[0].messages);
    assert.deepEqual(events.filter(e=>e.type==='ide_request').map(e=>e.tool),['__workspace_resource','ide_screenshot']);
    const metrics=events.filter(e=>e.type==='request_metrics');
    assert.deepEqual(traceIds,metrics.map(m=>m.client_request_id));
    assert.equal(new Set(traceIds).size,2);
    assert.deepEqual(metrics.map(m=>[m.provider_completion_id,m.image_count,m.image_tokens]),
      [['chatcmpl-gui-1',0,0],['chatcmpl-gui-2',1,42]]);
    assert.ok(!events.some(e=>e.type==='approval'||e.type==='error'));child.stdin.end();await wait(()=>child.exitCode!==null);
  }
});
