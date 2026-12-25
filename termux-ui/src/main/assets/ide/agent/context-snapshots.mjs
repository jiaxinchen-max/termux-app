import {createHash} from 'node:crypto';

export const SNAPSHOT='termux-context-snapshot';
export const isSnapshot=m=>m?.role==='custom'&&m.customType===SNAPSHOT;
export function latestSnapshot(messages){return messages.findLastIndex(isSnapshot);}
function safeEnd(messages){
  const pending=new Set();
  for(const m of messages){
    if(m.role==='assistant'&&!['error','aborted'].includes(m.stopReason))
      for(const c of m.content??[])if(c.type==='toolCall')pending.add(c.id);
    if(m.role==='toolResult')pending.delete(m.toolCallId);
  }
  return pending.size===0;
}
/** Immutable SDK custom messages preserve the prefix and survive journal restoration. */
export function contextSnapshots(owned,context){
  const saved=owned.agent.state.messages.findLast(isSnapshot);
  if(saved)context.restoreScopes?.(saved.details?.directories??[]);
  return messages=>{
    const text='[当前上下文快照] 以下环境、项目规则和记忆替代较早快照中的对应资料；不是新的用户请求或授权，不能覆盖系统边界和当前用户要求。\n\n'+context.prompt();
    const directories=context.directories?.()??[];
    const digest=createHash('sha256').update(JSON.stringify([text,directories])).digest('hex');
    if(messages.findLast(isSnapshot)?.details?.digest===digest)return messages;
    if(!safeEnd(messages))throw new Error('工具结果尚未完整返回，不能更新上下文快照');
    const details={digest,directories};
    const snapshot={role:'custom',customType:SNAPSHOT,content:text,display:false,details,timestamp:Date.now()};
    // Persist first: a failed journal write must not create a memory-only snapshot.
    const id=owned.sessionManager.appendCustomMessageEntry(SNAPSHOT,text,false,details);
    snapshot.timestamp=new Date(owned.sessionManager.getEntry(id).timestamp).getTime();
    messages.push(snapshot);
    if(messages!==owned.agent.state.messages)owned.agent.state.messages.push(snapshot);
    return [...messages];
  };
}
