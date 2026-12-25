import {createHmac,randomBytes} from 'node:crypto';

// Only keyed digests survive an observation. Never retain messages, images or credentials.
// Object key order is not meaningful JSON content; array/message order is meaningful.
function hashValue(hash,value){
  if(value===null||typeof value!=='object'){hash.update(JSON.stringify(value)??'null');return;}
  if(Array.isArray(value)){
    hash.update('[');for(const item of value){hashValue(hash,item);hash.update(',');}hash.update(']');return;
  }
  hash.update('{');
  for(const key of Object.keys(value).sort()){
    if(value[key]===undefined)continue;
    hash.update(JSON.stringify(key)).update(':');hashValue(hash,value[key]);hash.update(',');
  }
  hash.update('}');
}
const settings=['model','tools','tool_choice','functions','function_call','response_format','chat_template_kwargs','reasoning_effort','enable_thinking','parallel_tool_calls'];
export function requestPrefixes({maxMessages=4096,maxIdentities=8}={}){
  const secret=randomBytes(32),previous=new Map();
  const digest=value=>{const hash=createHmac('sha256',secret);hashValue(hash,value);return hash.digest('hex');};
  return {observe(identity,payload,{request_id,attempt}){
    const messages=payload?.messages;
    if(!Array.isArray(messages)||messages.length>maxMessages){
      previous.delete(identity);return {state:'unavailable',reason:'message_limit'};
    }
    try{
      const fingerprints=messages.map(digest),fixed=digest(Object.fromEntries(settings.filter(k=>payload[k]!==undefined).map(k=>[k,payload[k]])));
      const before=previous.get(identity);let shared=0;
      if(before)while(shared<Math.min(fingerprints.length,before.messages.length)&&fingerprints[shared]===before.messages[shared])shared++;
      const unchanged=before?fixed===before.fixed:null;
      const state=!before?'initial':shared<Math.min(fingerprints.length,before.messages.length)?'rewritten':
        fingerprints.length<before.messages.length?'truncated':fingerprints.length>before.messages.length?'appended':'identical';
      const result={state,message_count:messages.length,previous_message_count:before?.messages.length??null,
        shared_messages:before?shared:null,first_changed_message:before&&shared<before.messages.length?shared:null,
        fixed_unchanged:unchanged,fixed_fingerprint:fixed,messages_fingerprint:digest(fingerprints),
        previous_request_id:before?.request_id??null,previous_attempt:before?.attempt??null};
      previous.delete(identity);previous.set(identity,{messages:fingerprints,fixed,request_id,attempt});
      while(previous.size>maxIdentities)previous.delete(previous.keys().next().value);
      return result;
    }catch{
      previous.delete(identity);return {state:'unavailable',reason:'unhashable'};
    }
  }};
}
