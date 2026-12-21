import {test} from 'node:test';
import assert from 'node:assert/strict';
import {decision,ideDefinitions,IDE_TOOLS} from '../../../termux-ui/src/main/assets/ide/agent/ide-tools.mjs';
// Schema stand-in; execution below uses the real tool adapter and native channel boundary.
const Type=new Proxy({}, {get:(_,name)=>(...args)=>({name,args})});
test('GUI input is an enabled mutation with no Plan or delegate definition',()=>{
  assert(IDE_TOOLS.includes('ide_input'));
  for(const [mode,want] of [['manual','ask'],['accept_edits','ask'],['auto','allow'],['plan','deny']]){
    assert.equal(decision(mode,'ide_input',{action:'click'}),want);
    assert.equal(decision(mode,'ide_input',{},true),'deny');
  }
  assert(!ideDefinitions(Type,{},false,'plan').some(t=>t.name==='ide_input'));
  assert(!ideDefinitions(Type,{},true).some(t=>t.name==='ide_input'));
});
test('completed input returns model-visible JPEG and fresh frame metadata',async()=>{
  const tool=ideDefinitions(Type,{request:async(name,args)=>({action_id:'action-1',completed:true,frame_id:'fresh',mime_type:'image/jpeg',data:'/9j/AA=='})}).find(t=>t.name==='ide_input');
  const result=await tool.execute('1',{frame_id:'old',action:'click',x:1,y:2});
  assert.equal(result.content[1].type,'image');assert.equal(result.content[1].mimeType,'image/jpeg');
  const text=JSON.parse(result.content[0].text);assert.equal(text.frame_id,'fresh');assert.equal(text.completed,true);assert(!('data' in text));
});
test('screenshot failure retains completed action without replaying input',async()=>{
  let calls=0;
  const tool=ideDefinitions(Type,{request:async()=>{calls++;return{completed:true,action_id:'once',screenshot_error:'surface hidden'};}}).find(t=>t.name==='ide_input');
  const result=await tool.execute('1',{frame_id:'old',action:'text',text:'once'});
  assert.equal(calls,1);assert.equal(result.content.length,1);assert.equal(JSON.parse(result.content[0].text).completed,true);
});
test('structured refusals and uncertain results are returned without decoding an image or replay',async()=>{
  for(const name of ['ide_input','ide_screenshot'])for(const state of ['rejected','unknown']){
    let calls=0;
    const tool=ideDefinitions(Type,{request:async()=>{calls++;return{state,submitted:state==='unknown'?null:false,error_code:'fixture',recovery:'先截图'};}}).find(t=>t.name===name);
    const result=await tool.execute('1',{frame_id:'old',action:'text',text:'once'});
    assert.equal(calls,1);assert.equal(result.content.length,1);assert.equal(JSON.parse(result.content[0].text).state,state);
  }
});
test('observation uncertainty and final dimensions stay visible beside the image',async()=>{
  let calls=0;
  const tool=ideDefinitions(Type,{request:async()=>{calls++;return{completed:true,observation:{state:'no_change_observed',application_acknowledged:false},width:524,height:1000,frame_id:'new',mime_type:'image/jpeg',data:'/9j/AA=='};}}).find(t=>t.name==='ide_input');
  const result=await tool.execute('1',{frame_id:'old',action:'text',text:'once'}),metadata=JSON.parse(result.content[0].text);
  assert.equal(calls,1);assert.equal(result.content[1].type,'image');assert.equal(metadata.width,524);assert.equal(metadata.height,1000);
  assert.equal(metadata.observation.application_acknowledged,false);assert.equal(metadata.observation.state,'no_change_observed');
});
