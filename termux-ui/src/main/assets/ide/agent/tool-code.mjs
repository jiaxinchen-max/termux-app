import {randomUUID} from 'node:crypto';

/** Display decoded SDK arguments only. This adapter never authorizes or executes a tool. */
export function toolCodeStream(emit,redact=value=>value,delay=100){
  const calls=new Map();let timer=null,turn=randomUUID();
  function flush(){
    clearTimeout(timer);timer=null;
    for(const call of calls.values()){
      if(!call.dirty)continue;call.dirty=false;
      const base={type:'tool_code',id:call.id,tool:call.tool,path:redact(call.path).slice(0,4096)};
      for(const field of call.tool==='write'?['content']:['oldText','newText']){
        const value=redact(call.fields[field]??''),before=call.sent[field]??'';
        if(value===before)continue;
        const reset=!value.startsWith(before);let delta=reset?value:value.slice(before.length);
        // JSONL transport fragments remain a single visible message. Leave room for escaping.
        if(!delta.length)emit({...base,field,text:'',reset});
        for(let i=0;i<delta.length;i+=8192)emit({...base,field,text:delta.slice(i,i+8192),reset:reset&&i===0});
        call.sent[field]=value;
      }
      if(!call.shown||call.done)emit({...base,done:call.done});
      call.shown=true;
    }
  }
  function finish(){for(const call of calls.values())if(!call.done){call.done=true;call.dirty=true;}flush();calls.clear();}
  function begin(){finish();turn=randomUUID();}
  function update(event){
    if(['text_start','thinking_start','text_delta','thinking_delta'].includes(event?.type)){flush();return;}
    if(!['toolcall_start','toolcall_delta','toolcall_end'].includes(event?.type))return;
    const block=event.toolCall??event.partial?.content?.[event.contentIndex];
    if(!block||!['write','edit'].includes(block.name))return;
    let call=calls.get(event.contentIndex);
    if(!call){call={id:turn+':'+event.contentIndex,tool:block.name,path:'',fields:{},sent:{},done:false,dirty:false,shown:false};calls.set(event.contentIndex,call);}
    const args=block.arguments??{};
    if(typeof args.path==='string')call.path=args.path;
    for(const field of call.tool==='write'?['content']:['oldText','newText'])if(typeof args[field]==='string')call.fields[field]=args[field];
    call.done=event.type==='toolcall_end';call.dirty=true;
    if(call.done)flush();else if(timer===null)timer=setTimeout(flush,delay);
  }
  return {begin,update,finish};
}
