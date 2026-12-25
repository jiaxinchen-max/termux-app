import {test} from 'node:test';
import assert from 'node:assert/strict';
import {contextSnapshots,isSnapshot} from '../../../termux-ui/src/main/assets/ide/agent/context-snapshots.mjs';
import {contextWindow} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
import {memoryContext} from '../../../termux-ui/src/main/assets/ide/agent/context.mjs';
import fs from 'node:fs';
import path from 'node:path';
const user=text=>({role:'user',content:text,timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],stopReason:'stop',timestamp:2});
function fixture(messages=[]){const journal=[];return {journal,agent:{state:{messages}},sessionManager:{appendCustomMessageEntry(...args){journal.push(args);return journal.length;},getEntry(){return {timestamp:new Date(1).toISOString()};}}};}
test('unchanged turns preserve the full prefix; changed rules append without mutating it',()=>{
  let current='AGENTS rules A; environment A; memory A';const owned=fixture([user('first')]);
  const snapshot=contextSnapshots(owned,{prompt:()=>current}),one=snapshot(owned.agent.state.messages),bytes=JSON.stringify(one);
  assert.equal(owned.journal.length,1);assert.equal(owned.journal[0][2],false);
  owned.agent.state.messages.push(answer('done'),user('next'));
  const two=snapshot(owned.agent.state.messages);assert.equal(owned.journal.length,1);assert.equal(JSON.stringify(two.slice(0,one.length)),bytes);
  current='AGENTS rules B; environment B; memory B';const before=JSON.stringify(two),three=snapshot(two);
  assert.equal(JSON.stringify(three.slice(0,-1)),before);assert.equal(owned.journal.length,2);assert.match(three.at(-1).content,/rules B/);
  assert.match(three.at(-1).content,/不是新的用户请求或授权/);
});
test('parallel tool results stay paired; snapshot changes wait for the complete group',()=>{
  const messages=[user('do task'),{role:'assistant',stopReason:'toolUse',content:[{type:'toolCall',id:'a'},{type:'toolCall',id:'b'}]},
    {role:'toolResult',toolCallId:'a',content:[]}];const owned=fixture(messages),snapshot=contextSnapshots(owned,{prompt:()=>'new rule'});
  assert.throws(()=>snapshot(messages),/尚未完整/);assert.equal(owned.journal.length,0);
  messages.push({role:'toolResult',toolCallId:'b',content:[]});const view=snapshot(messages);
  assert.deepEqual(view.slice(0,-1),messages.slice(0,-1));assert.ok(isSnapshot(view.at(-1)));assert.equal(view.at(-2).toolCallId,'b');
});
test('compaction preserves the latest exact snapshot and latest user requirement, including rebuild',async()=>{
  const owned=fixture([user('CURRENT_USER_REQUIREMENT')]);let text='EXACT_LATEST_RULE';const snapshot=contextSnapshots(owned,{prompt:()=>text});snapshot(owned.agent.state.messages);
  owned.agent.state.messages.push(answer('old history '.repeat(20000)),answer('latest result'));
  const control=contextWindow({summarize:async()=>({text:'已完成工具验证，下一步继续工作。',stopReason:'stop'})});
  const view=await control.transform(owned.agent.state.messages,{force:true});
  assert.ok(view.some(m=>m.role==='user'&&m.content==='CURRENT_USER_REQUIREMENT'));
  assert.ok(view.some(m=>isSnapshot(m)&&m.content.includes('EXACT_LATEST_RULE')));
  const restored=fixture(structuredClone(owned.agent.state.messages)),reloaded=contextSnapshots(restored,{prompt:()=>text});
  assert.equal(reloaded(restored.agent.state.messages).length,owned.agent.state.messages.length);assert.equal(restored.journal.length,0);
});
test('restored directory scopes load current AGENTS and memory before the next provider request',t=>{
  const root=fs.mkdtempSync('build/agent-tmp/snapshots-');t.after(()=>fs.rmSync(root,{recursive:true,force:true}));
  fs.mkdirSync(path.join(root,'src'));fs.writeFileSync(path.join(root,'AGENTS.md'),'root rule');fs.writeFileSync(path.join(root,'src/AGENTS.md'),'nested A');
  const project=path.resolve(root),config={project,userMemory:path.join(project,'user.md'),projectMemory:path.join(project,'memory.md'),environment:'environment'};
  const checked=p=>{const target=path.resolve(project,p);if(target!==project&&!target.startsWith(project+path.sep))throw new Error('outside');return target;};
  const memory=memoryContext(config,checked,x=>x);memory.discover(path.join(project,'src'));
  const first=fixture([user('task')]);contextSnapshots(first,memory)(first.agent.state.messages);
  fs.writeFileSync(path.join(project,'src/AGENTS.md'),'nested B');fs.writeFileSync(config.projectMemory,'verified memory');
  const restored=fixture(structuredClone(first.agent.state.messages));const next=contextSnapshots(restored,memoryContext(config,checked,x=>x))(restored.agent.state.messages);
  assert.match(next.at(-1).content,/nested B/);assert.match(next.at(-1).content,/verified memory/);assert.equal(restored.journal.length,1);
});
test('failed persistence cannot mark an unrecorded snapshot as current',()=>{
  const owned=fixture([user('task')]);owned.sessionManager.appendCustomMessageEntry=()=>{throw new Error('disk full');};
  assert.throws(()=>contextSnapshots(owned,{prompt:()=>'rules'})(owned.agent.state.messages),/disk full/);assert.equal(owned.agent.state.messages.length,1);
});

test('the SDK loop copy and durable state receive exactly one snapshot per change',()=>{
  const owned=fixture([user('task')]),loop=[...owned.agent.state.messages],snapshot=contextSnapshots(owned,{prompt:()=>'current rule'});
  snapshot(loop);loop.push(answer('tool work'));owned.agent.state.messages.push(loop.at(-1));snapshot(loop);
  assert.equal(loop.filter(isSnapshot).length,1);assert.equal(owned.agent.state.messages.filter(isSnapshot).length,1);assert.equal(owned.journal.length,1);
});
