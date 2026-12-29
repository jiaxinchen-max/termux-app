import fs from 'node:fs';
import {createHash} from 'node:crypto';

/** Tool leases span the actual SDK execution. Fingerprints are content based, not file size. */
export function workspaceResources(config,channel,checkedPath){
  const pending=new Map(),seen=new Map();
  const enabled=config.scope==='ide';
  const fingerprint=file=>{try{
    const stat=fs.statSync(file);if(!stat.isFile())return 'directory';
    const hash=createHash('sha256'),buffer=Buffer.allocUnsafe(65536),fd=fs.openSync(file,'r');
    try{for(let count;(count=fs.readSync(fd,buffer,0,buffer.length,null));)hash.update(buffer.subarray(0,count));}finally{fs.closeSync(fd);}
    return hash.digest('hex');
  }catch(error){if(error.code==='ENOENT')return 'missing';throw error;}};
  const request=args=>channel.request('__workspace_resource',args);
  async function before(event){
    if(!enabled)return;
    const name=event.toolName,args=event.input||{},id=event.toolCallId;
    if(!id)throw new Error('工具缺少执行标识');
    let resource,path,read=false;
    if(['read','write','edit'].includes(name)){path=checkedPath(args.path||'.');resource='file';read=name==='read';}
    else if(name==='bash'||name==='ide_build')resource='project';
    else if(name==='memory')resource='memory';
    const gui=['ide_run','ide_screenshot','ide_input'].includes(name)||name==='ide_debug'&&(args.action||'status')!=='status';
    if(gui)await request({action:'acquire',token:'gui',resource:'gui'});
    if(!resource)return;
    const token='tool:'+id;
    await request({action:'acquire',token,resource,path,scope:args.scope});
    try{
      const before=path?fingerprint(path):null;
      if(path&&!read&&(seen.has(path)?seen.get(path)!==before:before!=='missing'))throw new Error('文件已变化或尚未读取，请重新 read 后再修改；未覆盖文件：'+args.path);
      pending.set(id,{resource,path,read,before,token});
    }catch(error){await request({action:'release',token});throw error;}
  }
  async function after(event){
    if(!enabled)return;
    const id=event.toolCallId,entry=pending.get(id);if(!entry)return;pending.delete(id);
    let failure;
    try{
      if(entry.path&&!event.isError){
        const after=fingerprint(entry.path);
        if(entry.read&&after!==entry.before)throw new Error('读取期间文件已变化，请重新读取');
        seen.set(entry.path,after);
      }
    }catch(error){failure=error;}finally{
      let job;
      if(event.toolName==='ide_build'&&!event.isError){try{job=JSON.parse(event.content?.filter(c=>c.type==='text').map(c=>c.text).join('\n')||'{}');}catch{}}
      try{await request({action:'release',token:entry.token,job_id:job?.active?job.id:undefined});}catch(error){failure ||= error;}
    }
    if(failure)return {content:[{type:'text',text:'共享资源校验失败：'+failure.message}],isError:true};
  }
  return {before,after};
}
