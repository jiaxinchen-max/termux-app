import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import {spawn} from 'node:child_process';
import readline from 'node:readline';
import {randomUUID,createHash} from 'node:crypto';
import {fileURLToPath,pathToFileURL} from 'node:url';
import {forkSession,selectFork} from '../../../termux-ui/src/main/assets/ide/agent/session-fork.mjs';
import {imagePersistence} from '../../../termux-ui/src/main/assets/ide/agent/attachments.mjs';

const engine=process.env.AGENT_TEST_ENGINE;
const sdkTest={skip:!engine};
const user=(id,parentId,text)=>({type:'message',id,parentId,timestamp:new Date().toISOString(),message:{role:'user',content:text,timestamp:Date.now()}});
const answer=(id,parentId,text,more={})=>({type:'message',id,parentId,timestamp:new Date().toISOString(),message:{role:'assistant',content:[{type:'text',text}],api:'openai-completions',provider:'termux-ide',model:'fixture',usage:{input:1,output:1,totalTokens:2,cacheRead:0,cacheWrite:0,cost:{input:0,output:0,total:0,cacheRead:0,cacheWrite:0}},stopReason:'stop',timestamp:Date.now(),...more}});
const header=project=>({type:'session',version:3,id:randomUUID(),cwd:project,timestamp:new Date().toISOString()});
const encode=(h,entries)=>Buffer.from([h,...entries].map(e=>JSON.stringify(e)).join('\n')+'\n');
function fixture(t,entries){
  const root=fs.mkdtempSync(path.join(os.tmpdir(),'agent-session-fork-'));t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
  const project=path.join(root,'project');fs.mkdirSync(project);const source=path.join(root,randomUUID());fs.mkdirSync(path.join(source,'sdk'),{recursive:true});
  const destinationId=randomUUID(),stage=path.join(root,'.fork-'+destinationId);fs.mkdirSync(stage);
  const config={project,source,stage,destinationId,journal:'history.jsonl',engine,entryId:'b'};
  const journal=path.join(source,'sdk/history.jsonl'),original=encode(header(project),entries??[user('a',null,'PAST_USER'),answer('b','a','PAST_ANSWER'),user('c','b','FUTURE_USER'),answer('d','c','FUTURE_ANSWER')]);
  fs.writeFileSync(journal,original);config.length=original.length;
  return {root,project,source,stage,config,journal,original,final:path.join(root,destinationId)};
}
async function manager(directory){const {SessionManager}=await import(pathToFileURL(path.join(engine,'node_modules/@mariozechner/pi-coding-agent/dist/core/session-manager.js')).href);const file=fs.readdirSync(path.join(directory,'sdk')).find(n=>n.endsWith('.jsonl'));return SessionManager.open(path.join(directory,'sdk',file));}
function save(root,relative,data){const target=path.join(root,relative);fs.mkdirSync(path.dirname(target),{recursive:true});fs.writeFileSync(target,data);return target;}
const png=Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jKfkAAAAASUVORK5CYII=','base64');

test('parent-chain selection uses identity, includes cutoff and excludes future/abandoned branches',()=>{
  const h=header('/project'),entries=[user('a',null,'same'),answer('old','a','abandoned'),answer('b','a','same'),user('c','b','future')];
  assert.deepEqual(selectFork(encode(h,entries),'/project','b').entries.map(e=>e.id),['a','b']);
  assert.throws(()=>selectFork(encode(h,entries),'/project','old'),/当前会话/);
  assert.throws(()=>selectFork(encode(h,entries),'/other','b'),/身份/);
});
test('invalid current journals are rejected without SDK migration or text reconstruction',()=>{
  const h=header('/p'),entries=[user('a',null,'q'),answer('b','a','a')];
  for(const bytes of [encode({...h,version:2},entries),encode(h,entries).subarray(0,-1),encode(h,[...entries,entries[0]]),encode(h,[answer('b','missing','a')]),encode(h,[answer('b','b','a')])])assert.throws(()=>selectFork(bytes,'/p','b'));
});
test('only real users and complete replies are cutoffs',()=>{
  const h=header('/p');
  for(const leaf of [answer('b','a','x',{stopReason:'length'}),answer('b','a','x',{stopReason:'error'}),answer('b','a','x',{stopReason:'aborted'}),answer('b','a','x',{reasoningBudgetExhausted:true}),{type:'custom',id:'b',parentId:'a',customType:'termux-unprocessed-steering',data:{text:'q'}}])assert.throws(()=>selectFork(encode(h,[user('a',null,'q'),leaf]),'/p','b'));
});
test('parallel tool exchanges must be complete with matching IDs and names',()=>{
  const h=header('/p'),call=answer('b','a','',{stopReason:'toolUse',content:[{type:'toolCall',id:'t1',name:'read',arguments:{}},{type:'toolCall',id:'t2',name:'write',arguments:{}}]});
  const r=(id,parent,toolCallId,toolName)=>({type:'message',id,parentId:parent,message:{role:'toolResult',toolCallId,toolName,content:[{type:'text',text:'ok'}]}});
  const entries=[user('a',null,'q'),call,r('c','b','t2','write'),r('d','c','t1','read'),answer('e','d','done')];
  assert.equal(selectFork(encode(h,entries),'/p','e').entries.length,5);
  for(const bad of [[...entries.slice(0,3),user('x','c','bad')],[user('a',null,'q'),r('c','a','t1','read'),answer('e','c','done')],[...entries.slice(0,3),r('d','c','t1','write'),answer('e','d','done')]])assert.throws(()=>selectFork(encode(h,bad),'/p',bad.at(-1).id));
});

test('fixed SDK creates a durable independent prefix and never rewrites source',sdkTest,async t=>{
  const f=fixture(t);await forkSession(f.config);assert.deepEqual(fs.readFileSync(f.journal),f.original);
  const m=await manager(f.stage);assert.deepEqual(m.getBranch().map(e=>e.id),['a','b']);assert.notEqual(m.getHeader().id,JSON.parse(f.original.toString().split('\n')[0]).id);
  assert.equal(m.getHeader().parentSession,f.journal);assert(!fs.existsSync(path.join(f.stage,'context-checkpoint.json')));
  const result=JSON.parse(fs.readFileSync(path.join(f.stage,'fork-result.json')));assert.equal(result.turns,1);assert.equal(result.lastPrompt,'PAST_USER');assert(!result.transcript.includes('FUTURE'));
  m.appendMessage({role:'user',content:'BRANCH_ONLY',timestamp:Date.now()});assert.deepEqual(fs.readFileSync(f.journal),f.original);
});
test('first-user-only branch is present before any response and survives reopen',sdkTest,async t=>{
  const f=fixture(t);f.config.entryId='a';await forkSession(f.config);
  let m=await manager(f.stage);assert.deepEqual(m.getBranch().map(e=>e.id),['a']);
  assert.equal(JSON.parse(fs.readFileSync(path.join(f.stage,'fork-result.json'))).turns,1);
  m.appendMessage({role:'user',content:'retry later',timestamp:Date.now()});
  m.appendMessage(answer('unused',null,'failure',{stopReason:'error'}).message);
  m=await manager(f.stage);assert(m.getBranch().some(e=>e.message?.content==='PAST_USER'));
});
test('cutoff plan is used and future labels/checkpoints never enter branch',sdkTest,async t=>{
  const plan={type:'custom',id:'plan',parentId:'a',customType:'termux-plan',data:[{step:'before',status:'in_progress'}]};
  const f=fixture(t,[user('a',null,'q'),plan,answer('b','plan','a'),{type:'custom',id:'later',parentId:'b',customType:'termux-plan',data:[{step:'future'}]},{type:'label',id:'label',parentId:'later',targetId:'a',label:'FUTURE_LABEL',timestamp:new Date().toISOString()}]);
  save(f.source,'context-checkpoint.json','FUTURE_SUMMARY');save(f.source,'draft.txt','DRAFT');
  await forkSession(f.config);const result=JSON.parse(fs.readFileSync(path.join(f.stage,'fork-result.json')));assert.equal(result.plan[0].step,'before');
  assert(!JSON.stringify((await manager(f.stage)).getEntries()).includes('FUTURE_LABEL'));assert(!fs.existsSync(path.join(f.stage,'draft.txt')));
});
test('SDK images and attachment previews/text/PDF sources survive deleting source',sdkTest,async t=>{
  const marker=randomUUID(),imageId=randomUUID(),textId=randomUUID(),pdfId=randomUUID(),pic=`attachments/${imageId}/${randomUUID()}.jpg`,page=`attachments/${pdfId}/${randomUUID()}.jpg`;
  const digest=createHash('sha256').update(png).digest('hex'),relative=`images/${digest}.png`;
  const u=user('a',null,[{type:'text',text:`q\n\n[附件消息 ${marker}]`},{type:'image',mimeType:'image/png',data:'',termuxImage:relative}]);
  const f=fixture(t,[u,answer('b','a','done'),user('future','b','future')]);save(f.source,relative,png);
  const jpg=Buffer.from([255,216,255,224,0,1,2,3,4]);
  for(const id of [imageId,textId,pdfId]){save(f.source,`attachments/${id}/source`,id===pdfId?'%PDF-1.4':id===textId?'TEXT_SOURCE':'IMAGE_SOURCE');save(f.source,`attachments/${id}/.sent`,'');}
  save(f.source,pic,jpg);save(f.source,page,jpg);save(f.source,`attachments/${randomUUID()}/source`,'UNSENT');
  save(f.source,`attachment-messages/${marker}.json`,JSON.stringify({display:'q\n📎 three files',images:[pathToFileURL(path.join(f.source,pic)).href,pathToFileURL(path.join(f.source,page)).href],files:[{id:imageId,kind:'image',textLength:0,images:[pic]},{id:textId,kind:'text',textLength:11,images:[]},{id:pdfId,kind:'pdf',textLength:0,images:[page]}]}));
  await forkSession(f.config);fs.renameSync(f.stage,f.final);fs.rmSync(f.source,{recursive:true});
  const m=imagePersistence(await manager(f.final),f.final);assert.equal(m.buildSessionContext().messages[0].content[1].data,png.toString('base64'));
  const meta=JSON.parse(fs.readFileSync(path.join(f.final,`attachment-messages/${marker}.json`)));for(const uri of meta.images){assert(uri.startsWith(pathToFileURL(f.final).href+'/'));assert(fs.existsSync(fileURLToPath(uri)));}
  assert.equal(fs.readFileSync(path.join(f.final,`attachments/${textId}/source`),'utf8'),'TEXT_SOURCE');assert.equal(fs.readdirSync(path.join(f.final,'attachments')).length,3);
});
test('missing/symlinked/hash-mismatched images are failures',sdkTest,async t=>{
  for(const kind of ['missing','symlink','hash']){
    const digest=createHash('sha256').update(png).digest('hex'),relative=`images/${digest}.png`,f=fixture(t,[user('a',null,[{type:'image',mimeType:'image/png',data:'',termuxImage:relative}]),answer('b','a','ok')]);
    if(kind==='symlink'){save(f.source,'real.png',png);fs.mkdirSync(path.join(f.source,'images'));fs.symlinkSync(path.join(f.source,'real.png'),path.join(f.source,relative));}
    if(kind==='hash')save(f.source,relative,Buffer.concat([png,Buffer.from('changed')]));
    await assert.rejects(forkSession(f.config));assert(!fs.existsSync(path.join(f.stage,'fork-result.json')));
  }
});
test('changed journal and invalid source scope are rejected',sdkTest,async t=>{
  const f=fixture(t);f.config.length--;await assert.rejects(forkSession(f.config),/更新/);f.config.length++;
  for(const journal of ['../history.jsonl','sdk/history.jsonl'])await assert.rejects(forkSession({...f.config,journal}));
  await assert.rejects(forkSession({...f.config,stage:f.source}));assert.deepEqual(fs.readFileSync(f.journal),f.original);
});

test('referenced attachment outside current limits fails instead of publishing a partial fork',sdkTest,async t=>{
  const marker=randomUUID(),id=randomUUID(),f=fixture(t,[user('a',null,`q\n\n[附件消息 ${marker}]`),answer('b','a','done')]);
  const source=save(f.source,`attachments/${id}/source`,'x');
  fs.truncateSync(source,10*1024*1024+1);save(f.source,`attachments/${id}/.sent`,'');
  save(f.source,`attachment-messages/${marker}.json`,JSON.stringify({display:'q\n📎 oversized.txt',images:[],files:[{id,kind:'text',textLength:1,images:[]}]}));
  await assert.rejects(forkSession(f.config),/大小限制/);
  assert(!fs.existsSync(path.join(f.stage,'fork-result.json')));assert.deepEqual(fs.readFileSync(f.journal),f.original);
});

test('creation makes zero model requests; next real bridge request excludes future and tools are not replayed',sdkTest,async t=>{
  const historicalCall=answer('call','a','',{stopReason:'toolUse',content:[{type:'toolCall',id:'old-write',name:'write',arguments:{path:'MUST_NOT_BE_WRITTEN.txt',content:'historical side effect'}}]});
  const result={type:'message',id:'result',parentId:'call',timestamp:new Date().toISOString(),message:{role:'toolResult',toolCallId:'old-write',toolName:'write',content:[{type:'text',text:'historical completed write'}],isError:false,timestamp:Date.now()}};
  const f=fixture(t,[user('a',null,'PAST_USER'),historicalCall,result,answer('b','result','PAST_ANSWER'),user('c','b','FUTURE_USER'),answer('d','c','FUTURE_ANSWER')]);const requests=[];const server=http.createServer(async(req,res)=>{
    let raw='';for await(const chunk of req)raw+=chunk;requests.push(JSON.parse(raw));
    res.writeHead(200,{'content-type':'text/event-stream'});
    const chunk=(delta,finish_reason=null)=>'data: '+JSON.stringify({id:'fixture',object:'chat.completion.chunk',created:1,model:'fixture',choices:[{index:0,delta,finish_reason}]})+'\n\n';
    res.end(chunk({role:'assistant',content:'BRANCH_REPLY'})+chunk({},'stop')+'data: [DONE]\n\n');
  });
  await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));t.after(()=>server.close());
  await forkSession(f.config);assert.equal(requests.length,0);fs.renameSync(f.stage,f.final);
  const bridge=fileURLToPath(new URL('../../../termux-ui/src/main/assets/ide/agent/bridge.mjs',import.meta.url));
  const child=spawn(process.execPath,[bridge],{stdio:['pipe','pipe','pipe']});t.after(()=>child.kill());let errors='';child.stderr.on('data',b=>errors+=b);
  const lines=readline.createInterface({input:child.stdout}),events=[];lines.on('line',line=>events.push(JSON.parse(line)));
  const wait=async type=>{const deadline=Date.now()+20000;while(!events.some(e=>e.type===type)){if(child.exitCode!==null||Date.now()>deadline)throw new Error(type+' '+errors+' '+JSON.stringify(events));await new Promise(r=>setTimeout(r,15));}};
  child.stdin.write(JSON.stringify({type:'configure',engine,project:f.project,state:f.final,conversation:f.final,userMemory:path.join(f.root,'preferences.md'),projectMemory:path.join(f.root,'memory.md'),apiKey:'fake-local-only',baseUrl:`http://127.0.0.1:${server.address().port}/v1`,model:'fixture',mode:'plan',tools:[],maxTokens:0,contextWindow:131072})+'\n');
  await wait('ready');assert.equal(requests.length,0);child.stdin.write(JSON.stringify({type:'prompt',text:'NEW_BRANCH_REQUEST',images:[]})+'\n');await wait('done');
  assert.equal(requests.length,1);const input=JSON.stringify(requests[0].messages);for(const word of ['PAST_USER','PAST_ANSWER','NEW_BRANCH_REQUEST'])assert(input.includes(word));assert(!input.includes('FUTURE'));
  assert(!events.some(e=>['approval','ide_request','tool_start'].includes(e.type)));assert.deepEqual(fs.readFileSync(f.journal),f.original);
  assert(!fs.existsSync(path.join(f.project,'MUST_NOT_BE_WRITTEN.txt')));
  child.stdin.end();await new Promise(resolve=>child.on('exit',resolve));lines.close();
});
