import {test} from 'node:test';
import assert from 'node:assert/strict';
import {ideDefinitions} from '../../main/assets/ide/agent/ide-tools.mjs';
const Type=new Proxy({}, {get:(_,kind)=>(...args)=>({kind,args})});
const image={frame_id:'fresh',scope:'x11_root',width:100,height:70,x11_width:1000,x11_height:700,cursor_included:false,mime_type:'image/jpeg',data:'/9j/AA=='};
function definitions(value){return ideDefinitions(Type,{request:async()=>value});}
test('pre-dispatch refusal retains fresh recovery image and new frame identity',async()=>{
 const value={state:'rejected',submitted:false,error_code:'geometry_changed',...image};
 const result=await definitions(value).find(d=>d.name==='ide_input').execute('id',{});
 assert.equal(result.content[1].type,'image');
 const metadata=JSON.parse(result.content[0].text);
 assert.equal(metadata.submitted,false);assert.equal(metadata.state,'rejected');assert.equal(metadata.frame_id,'fresh');assert.equal(metadata.data,undefined);
});
test('executed action with capture failure retains status without inventing an image or replaying',async()=>{
 let calls=0;const tools=ideDefinitions(Type,{request:async()=>{calls++;return {action_id:'once',submitted:true,state:'completed',steps_sent:3,screenshot_error:'capture failed'};}});
 const result=await tools.find(d=>d.name==='ide_input').execute('id',{});
 assert.equal(calls,1);assert.equal(result.content.length,1);assert.equal(JSON.parse(result.content[0].text).submitted,true);
});
test('all valid attached images survive top-level status; malformed image is rejected',async()=>{
 for(const state of ['completed','rejected','unknown']) {
  const result=await definitions({...image,state}).find(d=>d.name==='ide_input').execute('id',{});
  assert.equal(result.content[1].data,image.data);
 }
 await assert.rejects(definitions({...image,data:'invalid'}).find(d=>d.name==='ide_input').execute('id',{}),/截图数据无效/);
});
test('current schema exposes no host viewport control and screenshot never expands host',()=>{
 const defs=definitions(image),input=defs.find(d=>d.name==='ide_input'),screenshot=defs.find(d=>d.name==='ide_screenshot');
 assert(!JSON.stringify(input.parameters).includes('viewport'));assert(!JSON.stringify(input.parameters).includes('"mode"'));
 assert(screenshot.description.includes('不展开'));assert(screenshot.description.includes('完整根画面'));
});
