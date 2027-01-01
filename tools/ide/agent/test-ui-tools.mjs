import {test} from 'node:test';
import assert from 'node:assert/strict';
import {decision} from '../../../termux-ui/src/main/assets/ide/agent/ide-tools.mjs';
import {UI_TOOLS} from '../../../termux-ui/src/main/assets/ide/agent/ui-tools.mjs';

test('runtime repair requires separate consent even in auto mode',()=>{
  for(const mode of ['manual','accept_edits','auto','plan']){
    assert.equal(decision(mode,'ui_control',{action:'runtime_plan'}),'allow');
    assert.equal(decision(mode,'ui_control',{action:'runtime_status'}),'allow');
    assert.equal(decision(mode,'ui_control',{action:'runtime_apply'}),mode==='plan'?'deny':'ask');
  }
  assert.equal(decision('auto','ui_control',{action:'runtime_apply'},true),'deny');
});

test('read operations remain available in each mode',()=>{
  for(const mode of ['manual','accept_edits','auto','plan'])for(const tool of UI_TOOLS.filter(x=>!['ui_control','ui_input'].includes(x)))assert.equal(decision(mode,tool,{action:'read'}),'allow');
});
test('terminal input and entity controls obey the same approval modes',()=>{
  for(const [mode,result] of [['manual','ask'],['accept_edits','ask'],['auto','allow'],['plan','deny']]){
    assert.equal(decision(mode,'ui_terminal',{action:'send'}),result);assert.equal(decision(mode,'ui_control',{action:'desktop_stop'}),result);
    assert.equal(decision(mode,'ui_input',{action:'click'}),result);
  }
});
test('delegates cannot mutate native entities even in Auto',()=>{
  assert.equal(decision('auto','ui_input',{action:'drag'},true),'deny');
  assert.equal(decision('auto','ui_terminal',{action:'send'},true),'deny');assert.equal(decision('auto','ui_control',{},true),'deny');assert.equal(decision('auto','ui_files',{},true),'allow');
});

test('page-specific tool and action lists exclude other domains',async()=>{
  const {uiNames,uiControls}=await import('../../../termux-ui/src/main/assets/ide/agent/ui-tools.mjs');
  assert.deepEqual(uiNames('settings'),['ui_context']);assert.deepEqual(uiNames('terminal'),['ui_context','ui_terminal']);
  assert(!uiNames('files').includes('ui_logs'));assert(!uiNames('wine').includes('ui_terminal'));
  assert.deepEqual(uiControls('files'),['open_directory']);
  for(const page of ['wine','desktop']){
    assert(uiNames(page).includes('ui_input'));
    assert.deepEqual(uiControls(page),[`${page}_start`,`${page}_stop`,`${page}_configure`,'runtime_plan','runtime_apply','runtime_status']);
  }
});

test('Wine and desktop input forwards one action and returns the observation image',async()=>{
  const {uiDefinitions}=await import('../../../termux-ui/src/main/assets/ide/agent/ui-tools.mjs');
  const Type=new Proxy({}, {get:(_,name)=>(...args)=>({name,args})});
  for(const page of ['wine','desktop']){
    const args={target_id:page+':fixture',frame_id:'one',action:'drag',x:5,y:6,to_x:12,to_y:20};
    let calls=0;
    const channel={request:async(name,input,child)=>{
      calls++;
      assert.equal(name,'ui_input');
      assert.deepEqual(input,args);
      assert.equal(child,false);
      return {completed:true,frame_id:'two',mime_type:'image/jpeg',data:'/9j/AA=='};
    }};
    assert(!uiDefinitions(Type,channel,true,page).some(tool=>tool.name==='ui_input'));
    const tool=uiDefinitions(Type,channel,false,page).find(tool=>tool.name==='ui_input');
    const response=await tool.execute('drag',args);
    assert.equal(calls,1);
    assert.deepEqual(JSON.parse(response.content[0].text),{completed:true,frame_id:'two'});
    assert.deepEqual(response.content[1],{type:'image',mimeType:'image/jpeg',data:'/9j/AA=='});
  }
});
