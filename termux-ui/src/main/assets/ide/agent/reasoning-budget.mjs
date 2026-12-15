/** Visible thinking time only. Pausing between attempts retains the consumed budget. */
export function thinkingBudget(seconds,exhaust,{now=()=>performance.now(),schedule=setTimeout,unschedule=clearTimeout}={}){
  if(!Number.isSafeInteger(seconds)||seconds<0)throw new Error('思考时限无效');
  let spent=0,since=null,timer,ended=false;
  const pause=()=>{if(since!==null){spent+=Math.max(0,now()-since);since=null;}unschedule(timer);timer=undefined;};
  const tick=()=>{
    if(ended||since===null)return;
    const remaining=seconds*1000-spent-Math.max(0,now()-since);
    if(remaining>0){timer=schedule(tick,Math.min(remaining,2147483647));return;}
    pause();ended=true;exhaust();
  };
  return {
    observe(event){
      if(!seconds||ended)return;
      if(event.type==='thinking_delta'&&event.delta?.length){
        if(since===null){since=now();tick();}
      }else if(event.type==='thinking_end'||(['text_delta','toolcall_delta'].includes(event.type)&&event.delta?.length))pause();
    },
    pause,
    dispose(){pause();ended=true;}
  };
}

// Appended to the request's completed context, never to a failed partial response.
export function correctionContext(context){
  return {...context,messages:[...(context.messages||[]),{role:'user',content:[{type:'text',text:
    '系统恢复提示：上一次生成因可见思考达到时限而中断，这仅表示预算用尽，不能断言思路错误。请依据上文已有工具结果和当前工程事实继续，简短指出卡点，换一种可验证的方法，先选一个必要的检查或最小可执行步骤。不要重复长篇推演。已完成的修改和已启动的任务仍然有效；结果不确定时先检查当前文件或查询任务状态，避免重复执行。不要依赖上一次未完成的工具参数；缺少证据或无法推进时明确报告阻塞。原有用户要求和工具权限保持不变。'}],timestamp:Date.now()}]};
}
