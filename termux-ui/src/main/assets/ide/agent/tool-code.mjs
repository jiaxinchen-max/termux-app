import {randomUUID} from 'node:crypto';

// Mirror the SDK's edit argument forms for display without changing execution input.
function editArguments(args){
  let edits=args.edits;
  if(typeof edits==='string')try{edits=JSON.parse(edits);}catch{edits=null;}
  const legacy=typeof args.oldText==='string'||typeof args.newText==='string';
  if(!Array.isArray(edits)&&!legacy)return null;
  return [...(Array.isArray(edits)?edits:[]),...(legacy?[{oldText:args.oldText,newText:args.newText}]:[])];
}

/** Display decoded SDK arguments only. This adapter never authorizes or executes a tool. */
export function toolCodeStream(emit,redact=value=>value,delay=100){
  const calls=new Map();let timer=null,turn=randomUUID();
  function flush(){
    clearTimeout(timer);timer=null;
    for(const call of calls.values()){
      if(!call.dirty)continue;call.dirty=false;
      const base={type:'tool_code',id:call.id,tool:call.tool,path:redact(call.path).slice(0,4096),...(call.tool==='edit'?{editCount:call.editCount}:{})};
      const fields=call.tool==='write'?[{key:'content',field:'content'}]:Array.from({length:call.editCount},(_,editIndex)=>['oldText','newText'].map(field=>({key:editIndex+':'+field,field,editIndex}))).flat();
      for(const {key,field,editIndex} of fields){
        if(typeof call.fields[key]!=='string')continue;
        const value=redact(call.fields[key]),before=call.sent[key]??'';
        if(Object.hasOwn(call.sent,key)&&value===before)continue;
        const reset=!value.startsWith(before);let delta=reset?value:value.slice(before.length);
        const metadata={...base,field,...(editIndex===undefined?{}:{editIndex})};
        // JSONL transport fragments remain a single visible message. Leave room for escaping.
        if(!delta.length)emit({...metadata,text:'',reset});
        for(let i=0;i<delta.length;i+=8192)emit({...metadata,text:delta.slice(i,i+8192),reset:reset&&i===0});
        call.sent[key]=value;
      }
      if(!call.shown||call.done||call.sentEditCount!==call.editCount||call.sentPath!==call.path)emit({...base,done:call.done});
      if(call.tool==='edit')for(const key of Object.keys(call.sent))if(Number(key.split(':')[0])>=call.editCount)delete call.sent[key];
      call.sentEditCount=call.editCount;call.sentPath=call.path;
      call.shown=true;
    }
  }
  function finish(){for(const call of calls.values())if(!call.done){call.done=true;call.dirty=true;}flush();calls.clear();}
  function begin(){finish();turn=randomUUID();}
  function discard(){clearTimeout(timer);timer=null;calls.clear();turn=randomUUID();}
  function update(event){
    if(['text_start','thinking_start','text_delta','thinking_delta'].includes(event?.type)){flush();return;}
    if(!['toolcall_start','toolcall_delta','toolcall_end'].includes(event?.type))return;
    const block=event.toolCall??event.partial?.content?.[event.contentIndex];
    if(!block||!['write','edit'].includes(block.name))return;
    let call=calls.get(event.contentIndex);
    if(!call){call={id:turn+':'+event.contentIndex,tool:block.name,path:'',editCount:0,fields:{},sent:{},done:false,dirty:false,shown:false};calls.set(event.contentIndex,call);}
    const args=block.arguments??{};
    if(typeof args.path==='string')call.path=args.path;
    if(call.tool==='write'){if(typeof args.content==='string')call.fields.content=args.content;}
    else{
      const edits=editArguments(args);
      if(edits!==null){
        call.editCount=edits.length;
        // Forget sent values only after a shrink is flushed to the receiver.
        for(const key of Object.keys(call.fields))if(Number(key.split(':')[0])>=call.editCount)delete call.fields[key];
        edits.forEach((edit,index)=>{for(const field of ['oldText','newText'])if(typeof edit?.[field]==='string')call.fields[index+':'+field]=edit[field];});
      }
    }
    call.done=event.type==='toolcall_end';call.dirty=true;
    if(call.done)flush();else if(timer===null)timer=setTimeout(flush,delay);
  }
  return {begin,update,finish,discard};
}
