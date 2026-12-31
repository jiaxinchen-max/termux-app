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
  for(const mode of ['manual','accept_edits','auto','plan'])for(const tool of UI_TOOLS.filter(x=>x!=='ui_control'))assert.equal(decision(mode,tool,{action:'read'}),'allow');
});
test('terminal input and entity controls obey the same approval modes',()=>{
  for(const [mode,result] of [['manual','ask'],['accept_edits','ask'],['auto','allow'],['plan','deny']]){
    assert.equal(decision(mode,'ui_terminal',{action:'send'}),result);assert.equal(decision(mode,'ui_control',{action:'desktop_stop'}),result);
  }
});
test('delegates cannot mutate native entities even in Auto',()=>{
  assert.equal(decision('auto','ui_terminal',{action:'send'},true),'deny');assert.equal(decision('auto','ui_control',{},true),'deny');assert.equal(decision('auto','ui_files',{},true),'allow');
});

test('page-specific tool and action lists exclude other domains',async()=>{
  const {uiNames,uiControls}=await import('../../../termux-ui/src/main/assets/ide/agent/ui-tools.mjs');
  assert.deepEqual(uiNames('settings'),['ui_context']);assert.deepEqual(uiNames('terminal'),['ui_context','ui_terminal']);
  assert(!uiNames('files').includes('ui_logs'));assert(!uiNames('wine').includes('ui_terminal'));
  assert.deepEqual(uiControls('files'),['open_directory']);
  for(const page of ['wine','desktop']){
    assert.deepEqual(uiControls(page),[`${page}_start`,`${page}_stop`,`${page}_configure`,'runtime_plan','runtime_apply','runtime_status']);
  }
});
