import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {workspaceResources} from '../../../termux-ui/src/main/assets/ide/agent/workspace-resources.mjs';

const root=fs.mkdtempSync(path.join(os.tmpdir(),'agent-resources-'));
try{
  const requests=[],channel={request:async(tool,args)=>{assert.equal(tool,'__workspace_resource');requests.push(args);return {acquired:true};}};
  const resources=workspaceResources({scope:'ide'},channel,file=>path.join(root,file));
  const event=(tool,id,args)=>({toolName:tool,toolCallId:id,input:args});
  const file=path.join(root,'source.txt');fs.writeFileSync(file,'AAAA');
  await assert.rejects(resources.before(event('write','unread',{path:'source.txt'})),/重新 read/);
  await resources.before(event('read','r',{path:'source.txt'}));await resources.after({...event('read','r',{}),isError:false});
  fs.writeFileSync(file,'BBBB'); // Same byte length, different contents must conflict.
  await assert.rejects(resources.before(event('edit','stale',{path:'source.txt'})),/文件已变化/);
  assert.equal(fs.readFileSync(file,'utf8'),'BBBB');
  await resources.before(event('read','r2',{path:'source.txt'}));await resources.after({...event('read','r2',{}),isError:false});
  await resources.before(event('write','w',{path:'source.txt'}));fs.writeFileSync(file,'CCCC');await resources.after({...event('write','w',{}),isError:false});
  await resources.before(event('edit','w2',{path:'source.txt'}));await resources.after({...event('edit','w2',{}),isError:true});
  fs.unlinkSync(file);
  await assert.rejects(resources.before(event('write','deleted',{path:'source.txt'})),/文件已变化/);
  assert.equal(fs.existsSync(file),false);
  fs.writeFileSync(file,'DDDD');await resources.before(event('read','changing-read',{path:'source.txt'}));fs.writeFileSync(file,'EEEE');
  const conflict=await resources.after({...event('read','changing-read',{}),isError:false});
  assert.equal(conflict.isError,true);assert.match(conflict.content[0].text,/读取期间文件已变化/);
  await resources.before(event('ide_screenshot','shot',{}));assert(requests.some(r=>r.token==='gui'&&r.action==='acquire'));
  await resources.before(event('ide_build','build',{}));await resources.after({...event('ide_build','build',{}),content:[{type:'text',text:'{"id":"job-id","active":true}'}]});assert(requests.some(r=>r.token==='tool:build'&&r.action==='release'&&r.job_id==='job-id'));
  const ui=workspaceResources({scope:'ui'},channel,()=>assert.fail('UI helper touched project resources'));await ui.before(event('write','ui',{}));
  console.log('PASS: unread/stale writes, same-size content change, successful edit, GUI lease, build transfer, page-helper boundary');
}finally{fs.rmSync(root,{recursive:true,force:true});}
