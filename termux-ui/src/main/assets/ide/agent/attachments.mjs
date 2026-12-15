import fs from 'node:fs';
import path from 'node:path';
import {createHash} from 'node:crypto';

const MAX_IMAGE=2*1024*1024,MAX_TOTAL=20*1024*1024;
function checkedFile(root,relative,pattern){
  if(typeof relative!=='string'||!pattern.test(relative))throw new Error('附件引用无效');
  const base=fs.realpathSync(root),file=path.join(base,relative);
  let current=base;
  for(const part of relative.split('/')){current=path.join(current,part);if(fs.lstatSync(current).isSymbolicLink())throw new Error('拒绝附件符号链接');}
  if(!fs.realpathSync(file).startsWith(base+path.sep)||!fs.statSync(file).isFile())throw new Error('附件路径越界');return file;
}
function imageBytes(file,mime,limit=MAX_IMAGE){
  if(!['image/png','image/jpeg'].includes(mime))throw new Error('附件图片格式无效');
  const stat=fs.statSync(file);if(stat.size<8||stat.size>limit)throw new Error('附件图片超过 2 MiB 或已损坏');
  const data=fs.readFileSync(file);
  if(mime==='image/jpeg'&&!(data[0]===255&&data[1]===216)||mime==='image/png'&&!data.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])))throw new Error('附件图片内容与格式不符');return data;
}
export function attachmentImages(conversation,values=[]){
  if(!Array.isArray(values)||values.length>20)throw new Error('附件图片最多 20 张');let total=0;
  return values.map(value=>{
    const file=checkedFile(conversation,value.path,/^attachments\/[a-f0-9-]{36}\/[a-f0-9-]{36}\.jpg$/);
    const data=imageBytes(file,value.mimeType);total+=data.length;if(total>MAX_TOTAL)throw new Error('附件图片总大小超过 20 MiB');
    return {type:'image',mimeType:value.mimeType,data:data.toString('base64')};
  });
}

/** SDK journal stays small; SDK/model contexts transparently recover typed image data. */
export function imagePersistence(manager,conversation){
  const directory=path.join(conversation,'images');
  fs.mkdirSync(directory,{recursive:true,mode:0o700});if(fs.lstatSync(directory).isSymbolicLink())throw new Error('图片存储目录无效');
  function transform(value,restore,budget={bytes:0}){
    if(Array.isArray(value))return value.map(item=>transform(item,restore,budget));
    if(!value||typeof value!=='object')return value;
    if(value.type==='image'&&restore&&value.termuxImage){
      const file=checkedFile(conversation,value.termuxImage,/^images\/[a-f0-9]{64}\.(png|jpg)$/);
      const data=imageBytes(file,value.mimeType,4*1024*1024);budget.bytes+=data.length;if(budget.bytes>64*1024*1024)throw new Error('会话历史图片超过 64 MiB，请新建会话或整理历史');const {termuxImage,...image}=value;return {...image,data:data.toString('base64')};
    }
    if(value.type==='image'&&!restore&&typeof value.data==='string'&&value.data){
      if(value.data.length>Math.ceil(4*1024*1024/3)*4)throw new Error('历史图片超过 4 MiB');
      const bytes=Buffer.from(value.data,'base64');const name=createHash('sha256').update(bytes).digest('hex')+(value.mimeType==='image/png'?'.png':'.jpg');
      const file=path.join(directory,name);
      try{fs.writeFileSync(file,bytes,{mode:0o600,flag:'wx'});}catch(error){if(error.code!=='EEXIST')throw error;}
      imageBytes(checkedFile(conversation,'images/'+name,/^images\/[a-f0-9]{64}\.(png|jpg)$/),value.mimeType,4*1024*1024);
      return {...value,data:'',termuxImage:'images/'+name};
    }
    return Object.fromEntries(Object.entries(value).map(([key,item])=>[key,transform(item,restore,budget)]));
  }
  const append=manager.appendMessage.bind(manager);manager.appendMessage=message=>append(transform(message,false));
  const context=manager.buildSessionContext.bind(manager);manager.buildSessionContext=(...args)=>transform(context(...args),true);
  // Compaction reads branch messages through this method as well.
  const branch=manager.getBranch.bind(manager);manager.getBranch=(...args)=>transform(branch(...args),true);
  return manager;
}

/** Keep complete messages through the SDK's final queue race, including image payloads. */
export async function runAttachedPrompt(session,text,images,take,keepGoing=()=>true){
  await session.prompt(text,{expandPromptTemplates:false,images});
  while(keepGoing()&&session.pendingMessageCount>0){
    const queued=session.clearQueue().steering;if(!queued?.length)break;
    const first=take(queued[0]);const running=session.prompt(first.text,{expandPromptTemplates:false,images:first.images});
    for(const text of queued.slice(1)){const item=take(text);await session.steer(item.text,item.images);}
    await running;
  }
}
