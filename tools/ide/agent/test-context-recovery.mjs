import {test} from 'node:test';
import assert from 'node:assert/strict';
import {contextWindow} from '../../../termux-ui/src/main/assets/ide/agent/context-window.mjs';
const user=text=>({role:'user',content:[{type:'text',text}],timestamp:1});
const answer=text=>({role:'assistant',content:[{type:'text',text}],timestamp:2,stopReason:'stop'});
const good=async()=>({text:'保留当前任务、真实工具结果及约束；未验证内容待检查。',stopReason:'stop'});
test('an idle engine accepts a recovered window before the next request without replacing history',async()=>{
 let calls=0;const events=[],messages=[user('goal'),answer('a'.repeat(600000)),user('continue')],before=structuredClone(messages);
 const control=contextWindow({summarize:async()=>{calls++;return {stopReason:'error',errorMessage:'401 no summary'};},emit:e=>events.push(e)});
 await assert.rejects(control.transform(messages),/当前本地窗口 131072/);
 const oldCalls=calls;control.configure({contextWindow:1048576,contextTriggerTokens:-1,contextWindowSource:'detected'});
 assert.deepEqual(await control.transform(messages),messages);assert.equal(calls,oldCalls);assert.deepEqual(messages,before);
 assert.equal(events.at(-1).window,1048576);assert.equal(events.at(-1).windowSource,'detected');assert.equal(control.limits.trigger,702258);
});
test('hot updates enforce smaller windows and rejected updates leave the prior policy intact',async()=>{
 const control=contextWindow({config:{contextWindow:1048576,contextTriggerTokens:0},summarize:good}),messages=[user('a'.repeat(150000))];
 await control.transform(messages);control.configure({contextWindow:32768});
 await assert.rejects(control.transform(messages),/当前本地窗口 32768/);assert.equal(control.limits.trigger,Infinity);
 assert.throws(()=>control.configure({contextWindow:8192,maxTokens:9000}));assert.equal(control.limits.window,32768);
});
test('connection failures expose only allowed cause codes and distinguish local capacity blocking',async()=>{
 const metadata={error:{cause:{code:'UND_ERR_SOCKET',cause:{code:'DO_NOT_EXPOSE_ARBITRARY_CAUSE'}}}},events=[];
 const control=contextWindow({emit:e=>events.push(e),sleep:async()=>{},summarize:async()=>({stopReason:'error',errorMessage:'Connection error.',metadata})});
 await assert.rejects(control.transform([user('goal'),answer('x'.repeat(600000)),user('continue')]),error=>{
  assert.match(error.message,/模型连接暂时中断.*UND_ERR_SOCKET/);assert.match(error.message,/当前本地窗口 131072/);assert.match(error.message,/本轮未发送到模型/);assert.ok(!error.message.includes('DO_NOT_EXPOSE'));return true;
 });
 assert.equal(events.filter(e=>e.phase==='recovering').length,2);
});
