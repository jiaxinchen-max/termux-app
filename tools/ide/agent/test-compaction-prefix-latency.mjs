import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {contextWindow,summaryContext,textTokens,estimate} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
import {SNAPSHOT,isSnapshot} from '../../../termux-ui/src/main/assets/ide/agent/context-snapshots.mjs';

const user=text=>({role:'user',content:text,timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],stopReason:'stop',timestamp:2});
const rule=text=>({role:'custom',customType:SNAPSHOT,content:text,timestamp:3});
const good=async()=>({text:'目标与用户约束保留；文件执行结果待核对；下一步继续验证。',stopReason:'stop'});
function fixture(t){
  const dir=fs.mkdtempSync('build/agent-tmp/compaction-prefix-');t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  const file=path.join(dir,'checkpoint.json'),events=[];
  const make=(extra={})=>contextWindow({file,config:{contextTriggerTokens:0},summarize:good,emit:e=>events.push(e),...extra});
  return {file,events,make};
}
function original(){return [user('EXACT_USER_A'),rule('EXACT_RULE_A'),answer('old records '.repeat(12000)),answer('last exchange')];}

test('user anchors stay frozen while current rules replace the header, including restart and another compaction',async t=>{
  const f=fixture(t),messages=original(),raw=structuredClone(messages),control=f.make();
  let before=await control.transform(messages,{force:true});
  assert.ok(before.some(m=>m.content==='EXACT_USER_A'));assert.ok(before.some(m=>m.content==='EXACT_RULE_A'));
  assert.deepEqual(JSON.parse(fs.readFileSync(f.file)).committed.anchors,[0,1]);
  for(const added of [user('EXACT_USER_B'),rule('EXACT_RULE_B'),answer('new result')]){
    messages.push(added);const after=await control.transform(messages);
    if(isSnapshot(added)){
      assert.deepEqual(after[0],added);assert.deepEqual(after.slice(1),before.slice(1));assert.equal(after.filter(isSnapshot).length,1);
    }else{assert.deepEqual(after.slice(0,before.length),before);assert.deepEqual(after.at(-1),added);}
    before=after;
  }
  const restored=f.make({summarize:()=>assert.fail('no new compaction')});
  assert.deepEqual(await restored.transform(messages),before);
  assert.deepEqual(messages.slice(0,raw.length),raw);
  messages.push(answer('new verified results '.repeat(9000)),answer('recent exchange'));
  const after=await control.transform(messages,{force:true}),state=JSON.parse(fs.readFileSync(f.file));
  assert.deepEqual(state.committed.anchors,[4,5]);
  assert.ok(after.some(m=>m.content==='EXACT_USER_B'));assert.ok(after.some(m=>m.content==='EXACT_RULE_B'));
  assert.ok(!after.some(m=>m.content==='EXACT_USER_A'||m.content==='EXACT_RULE_A'));
  assert.deepEqual(await f.make().transform(messages),after);assert.equal(state.version,3);
});

test('an empty frozen anchor set stays empty when later messages arrive',async t=>{
  const f=fixture(t),messages=[user('old'),answer('x'.repeat(120000)),user('latest'),rule('latest rule')];
  const control=f.make(),before=await control.transform(messages,{force:true});
  assert.deepEqual(JSON.parse(fs.readFileSync(f.file)).committed.anchors,[]);
  messages.push(user('new'),rule('new rule'));
  const after=await control.transform(messages);assert.equal(after[0].content,'new rule');
  assert.deepEqual(after.slice(1,before.length),before.slice(1));assert.equal(after.filter(isSnapshot).length,1);
  assert.deepEqual(JSON.parse(fs.readFileSync(f.file)).committed.anchors,[]);
});

test('invalid checkpoint anchors and format cannot hide raw history or silently migrate',async t=>{
  const f=fixture(t),messages=original();await f.make().transform(messages,{force:true});
  const valid=JSON.parse(fs.readFileSync(f.file));
  const corruptions=[s=>s.version=999,s=>delete s.committed.anchors,s=>s.committed.anchors=[1,0],
    s=>s.committed.anchors=[0,0],s=>s.committed.anchors=[s.committed.cut],s=>s.committed.anchors=[2],s=>s.committed.serializer=999];
  for(const corrupt of corruptions){
    const saved=structuredClone(valid);corrupt(saved);const bytes=JSON.stringify(saved);fs.writeFileSync(f.file,bytes);
    const snapshot=structuredClone(messages),view=await f.make({summarize:()=>assert.fail('no migration')}).transform(messages);
    assert.deepEqual(view,[messages[1],...messages.filter(m=>!isSnapshot(m))]);assert.deepEqual(messages,snapshot);assert.equal(fs.readFileSync(f.file,'utf8'),bytes);
    assert.equal(f.events.at(-2).reason,'checkpoint_invalid');
  }
});

test('screenshot-heavy text history combines complete exchanges with full text coverage and short summary requests',async t=>{
  const f=fixture(t),messages=[user('CURRENT_USER'),rule('CURRENT_RULE')],texts=[];
  for(let i=0;i<42;i++){
    const id='shot-'+i;messages.push({role:'assistant',stopReason:'toolUse',content:[{type:'toolCall',id,name:'ide_screenshot',arguments:{}}]},
      {role:'toolResult',toolName:'ide_screenshot',toolCallId:id,content:[{type:'text',text:'BEGIN_'+i+' '+'a'.repeat(6000)+' END_'+i},{type:'image',data:id}]});
  }
  const raw=structuredClone(messages),view=await f.make({summarize:async args=>{
    texts.push(args.text);assert.equal(args.maxTokens,1024);assert.ok(textTokens(args.text)<=32768);
    assert.ok(estimate(summaryContext(args.previous,args.text,args.compact))+args.maxTokens<131072*.9);return good();
  }}).transform(messages);
  assert.ok(texts.length<=5,'42 exchanges must not cause a long serial request chain');
  const combined=texts.join('');for(let i=0;i<40;i++){assert.ok(combined.includes('BEGIN_'+i+' '));assert.ok(combined.includes(' END_'+i));}
  assert.deepEqual(view.filter(m=>m.role==='toolResult').map(m=>m.toolCallId),['shot-40','shot-41']);
  assert.ok(view.some(m=>m.content==='CURRENT_USER'));assert.ok(view.some(isSnapshot));assert.deepEqual(messages,raw);
});

test('summary input budget follows a small window and respects a lower provider output limit',async t=>{
  const f=fixture(t),requests=[];
  await f.make({config:{contextWindow:8192},summaryOutputLimit:()=>256,summarize:async args=>{
    requests.push(args);assert.ok(textTokens(args.text)<=4096);assert.equal(args.maxTokens,256);
    assert.ok(estimate(summaryContext(args.previous,args.text,args.compact))+args.maxTokens<=Math.floor(8192*.9));return good();
  }}).transform([user('old'),answer('a'.repeat(60000)),user('now')]);
  assert.ok(requests.length>1);assert.ok(f.events.some(e=>e.phase==='complete'));
});
