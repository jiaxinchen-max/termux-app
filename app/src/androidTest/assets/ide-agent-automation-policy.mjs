import assert from 'node:assert/strict';
import {pathToFileURL} from 'node:url';
import {createRequire} from 'node:module';
const {decision,subagents}=await import(pathToFileURL(process.argv[2]));
const {credentialSafeJson}=await import(new URL('./context.mjs',pathToFileURL(process.argv[2])));
const require=createRequire(process.argv[3]);
const types=await import(pathToFileURL(require.resolve('typebox'))),Type=types.Type||types.default.Type;
for(const mode of ['manual','accept_edits','auto','plan']){
  assert.equal(decision(mode,'read'),'allow');assert.equal(decision(mode,'ide_logs'),'allow');
  assert.equal(decision(mode,'ide_screenshot'),'allow');
  assert.equal(decision(mode,'ide_debug',{action:'status'}),'allow');
  assert.equal(decision(mode,'write'),mode==='plan'?'deny':mode==='manual'?'ask':'allow');
  assert.equal(decision(mode,'bash'),mode==='plan'?'deny':mode==='auto'?'allow':'ask');
  assert.equal(decision(mode,'ide_build'),mode==='plan'?'deny':mode==='auto'?'allow':'ask');
  assert.equal(decision(mode,'ide_run',{action:'install'}),mode==='plan'?'deny':'ask');
  for(const tool of ['write','edit','bash','ide_build','ide_run'])assert.equal(decision(mode,tool,{},true),'deny');
}
const raster='/9j/AA==',url='data:image/jpeg;base64,'+raster;
const scrub=entry=>String(entry).replaceAll('A','[REDACTED]');
const encoded=JSON.parse(credentialSafeJson({text:'A',content:[{type:'image',mimeType:'image/jpeg',data:raster},{type:'image_url',image_url:{url}}]},scrub));
assert.equal(encoded.text,'[REDACTED]');assert.equal(encoded.content[0].data,raster);assert.equal(encoded.content[1].image_url.url,url);
let disposed=0,aborted=0;const events=[];
const pool=subagents(Type,async()=>{
  let finish;const done=new Promise(resolve=>finish=resolve);
  return {messages:[],prompt:()=>done,abort:async()=>{aborted++;finish();},dispose:()=>disposed++};
},event=>events.push(event),String);
const invoke=async args=>JSON.parse((await pool.tool.execute('test',args)).content[0].text);
try{
  const a=await invoke({action:'spawn',task:'one'}),b=await invoke({action:'spawn',task:'two'});
  assert.notEqual(a.id,b.id);assert.equal((await invoke({action:'list'})).filter(e=>e.state==='running').length,2);
  await assert.rejects(()=>invoke({action:'spawn',task:'third'}),/两个/);
  await invoke({action:'cancel',id:a.id});await new Promise(setImmediate);
  assert.equal((await invoke({action:'wait',id:a.id,timeout_seconds:0})).state,'cancelled');
  await invoke({action:'spawn',task:'replacement'});await pool.stop();await new Promise(setImmediate);
  assert.equal((await invoke({action:'list'})).filter(e=>e.state==='running').length,0);
  assert.equal(disposed,3);assert.equal(aborted,3);assert.ok(events.some(e=>e.state==='cancelled'));
}finally{await pool.close();}
console.log('POLICY_SUBAGENTS_OK');
