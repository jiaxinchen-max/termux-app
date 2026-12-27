// Local history operation. Deliberately never configures a model, tools or credentials.
import fs from 'node:fs';
import path from 'node:path';
import {createHash} from 'node:crypto';
import {fileURLToPath,pathToFileURL} from 'node:url';

const UUID='[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}';
const uuid=new RegExp(`^${UUID}$`),attachment=new RegExp(`^attachments/(${UUID})/(${UUID}\\.jpg|source|\\.sent)$`);
const image=/^images\/([a-f0-9]{64})\.(png|jpg)$/;
const JOURNAL_LIMIT=32*1024*1024,MiB=1024*1024;
const fail=message=>{throw new Error(message);};
function regular(root,relative,limit,empty=false){
  if(typeof relative!=='string'||relative.includes('\\')||relative.split('/').some(s=>!s||s==='.'||s==='..'))fail('会话文件路径无效');
  let file=root;
  for(const part of relative.split('/')){file=path.join(file,part);if(fs.lstatSync(file).isSymbolicLink())fail('拒绝会话文件符号链接');}
  const stat=fs.statSync(file);
  if(!stat.isFile()||stat.size>limit||(!empty&&stat.size===0)||!fs.realpathSync(file).startsWith(root+path.sep))fail('会话文件无效或超过大小限制');
  return file;
}
function read(root,relative,limit){return JSON.parse(fs.readFileSync(regular(root,relative,limit),'utf8'));}
function write(file,text){
  fs.mkdirSync(path.dirname(file),{recursive:true,mode:0o700});
  const fd=fs.openSync(file,'wx',0o600);
  try{fs.writeFileSync(fd,text);fs.fsyncSync(fd);}finally{fs.closeSync(fd);}
}
function textOf(message){
  return typeof message.content==='string'?message.content:(message.content??[]).filter(b=>b.type==='text').map(b=>b.text).join('\n');
}
function calls(message){return Array.isArray(message.content)?message.content.filter(b=>b.type==='toolCall'):[];}
function completed(message){return message.role==='assistant'&&message.stopReason==='stop'&&!message.errorMessage&&!message.reasoningBudgetExhausted&&calls(message).length===0;}

/** Strict current-format parent chain; do not let the SDK repair/migrate a source journal. */
export function selectFork(bytes,project,entryId){
  if(!bytes.length||bytes.length>JOURNAL_LIMIT||bytes[bytes.length-1]!==10)fail('会话日志不完整或超过 32 MiB');
  const lines=bytes.toString('utf8').trimEnd().split('\n').map(line=>JSON.parse(line));
  const header=lines.shift();
  if(header?.type!=='session'||header.version!==3||header.cwd!==project||typeof header.id!=='string')fail('会话日志身份或格式无效');
  const byId=new Map();
  for(const entry of lines){
    if(!entry||typeof entry.id!=='string'||!entry.id||byId.has(entry.id)||entry.type==='session'||(entry.parentId!==null&&typeof entry.parentId!=='string'))fail('会话条目身份无效');
    byId.set(entry.id,entry);
  }
  const chain=[],seen=new Set();let at=lines.at(-1)?.id,found=false;
  while(at!==null&&at!==undefined){
    if(seen.has(at)||!byId.has(at))fail('会话父链不完整');
    seen.add(at);const entry=byId.get(at);if(at===entryId)found=true;chain.push(entry);at=entry.parentId;
  }
  if(!found)fail('所选消息不在当前会话中，请重新打开会话');
  chain.reverse();const selected=chain.slice(0,chain.findIndex(e=>e.id===entryId)+1),leaf=selected.at(-1);
  if(leaf.type!=='message'||!leaf.message||(leaf.message.role!=='user'&&!completed(leaf.message)))fail('只能从已保存的用户消息或完整回复新建会话');
  const pending=new Map(),used=new Set();
  for(const entry of selected){
    if(entry.type!=='message')continue;
    const message=entry.message;if(!message||!['user','assistant','toolResult','custom','bashExecution'].includes(message.role))fail('会话消息格式无效');
    if(message.role==='toolResult'){
      if(!pending.has(message.toolCallId)||pending.get(message.toolCallId)!==message.toolName)fail('工具结果缺少对应调用');pending.delete(message.toolCallId);
    }else{
      if(pending.size)fail('所选历史包含未完成的工具调用');
      for(const call of calls(message)){
        if(message.role!=='assistant'||typeof call.id!=='string'||!call.id||typeof call.name!=='string'||used.has(call.id))fail('工具调用身份无效');
        used.add(call.id);pending.set(call.id,call.name);
      }
    }
  }
  if(pending.size)fail('所选历史包含未完成的工具调用');
  return {header,entries:selected};
}

function copyResources(source,stage,finalDirectory,entries){
  const copied=new Set();let restoredImages=0;
  const copy=(relative,limit,empty=false)=>{
    const file=regular(source,relative,limit,empty);
    if(!copied.has(relative)){
      const target=path.join(stage,relative);fs.mkdirSync(path.dirname(target),{recursive:true,mode:0o700});
      fs.copyFileSync(file,target,fs.constants.COPYFILE_EXCL);fs.chmodSync(target,0o600);
      const fd=fs.openSync(target,'r');try{fs.fsyncSync(fd);}finally{fs.closeSync(fd);}copied.add(relative);
    }
    return file;
  };
  const raster=(relative,mime,limit,hashed=false)=>{
    const file=copy(relative,limit),data=fs.readFileSync(file);
    if(!['image/png','image/jpeg'].includes(mime)||data.length<8||
      (mime==='image/png'&&!data.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])))||
      (mime==='image/jpeg'&&!(data[0]===255&&data[1]===216)))fail('历史图片已损坏或格式不符');
    if(hashed&&createHash('sha256').update(data).digest('hex')!==image.exec(relative)[1])fail('历史图片摘要不符');
    return data.length;
  };
  const visit=value=>{
    if(!value||typeof value!=='object')return;
    if(value.type==='image'){
      if(typeof value.termuxImage!=='string'||!image.test(value.termuxImage)||value.data!=='')fail('历史图片引用格式无效');
      if((value.mimeType==='image/png')!==value.termuxImage.endsWith('.png'))fail('历史图片格式不符');
      restoredImages+=raster(value.termuxImage,value.mimeType,4*MiB,true);if(restoredImages>64*MiB)fail('会话历史图片超过 64 MiB');
    }else for(const child of Object.values(value))if(child&&typeof child==='object')visit(child);
  };
  const manifests=new Map();
  for(const entry of entries){
    if(entry.type!=='message')continue;visit(entry.message);
    if(entry.message.role!=='user')continue;
    const marker=textOf(entry.message).match(new RegExp(`\\[附件消息 (${UUID})\\]`));if(!marker)continue;
    const id=marker[1];if(manifests.has(id))continue;
    const meta=read(source,`attachment-messages/${id}.json`,64000);
    if(!Array.isArray(meta.files)||!meta.files.length||meta.files.length>8||!Array.isArray(meta.images)||typeof meta.display!=='string')fail('附件清单缺少当前文件记录');
    let bytes=0,visual=0,pictures=0,direct=0,characters=0;const allowed=new Set(),directories=new Set();
    for(const item of meta.files){
      if(!item||!uuid.test(item.id)||directories.has(item.id)||!['text','image','pdf','office'].includes(item.kind)||!Array.isArray(item.images)||!Number.isSafeInteger(item.textLength)||item.textLength<0)fail('附件清单无效');
      directories.add(item.id);const base=`attachments/${item.id}`;
      const file=copy(`${base}/source`,10*MiB);bytes+=fs.statSync(file).size;characters+=item.textLength;
      if(item.kind==='image')direct++;
      for(const relative of item.images){
        if(!attachment.test(relative)||!relative.startsWith(base+'/')||!relative.endsWith('.jpg')||allowed.has(relative))fail('附件图片引用无效');
        allowed.add(relative);visual+=raster(relative,'image/jpeg',2*MiB);pictures++;
      }
      copy(`${base}/.sent`,0,true);
    }
    if(bytes>20*MiB||visual>20*MiB||pictures>20||direct>4||characters>32000||meta.images.length!==allowed.size)fail('附件超出当前数量或大小限制');
    const previews=[],seen=new Set();
    for(const uri of meta.images){
      if(typeof uri!=='string'||!uri.startsWith('file:'))fail('附件预览引用无效');
      const original=fileURLToPath(uri),relative=path.relative(source,original).split(path.sep).join('/');
      if(!allowed.has(relative)||seen.has(relative)||path.resolve(source,relative)!==original)fail('附件预览路径越界');
      seen.add(relative);previews.push(pathToFileURL(path.join(finalDirectory,relative)).href);
    }
    const rebound={...meta,images:previews};write(path.join(stage,`attachment-messages/${id}.json`),JSON.stringify(rebound));manifests.set(id,rebound);
  }
  return manifests;
}

export async function forkSession(config){
  const {project,source,stage,destinationId,journal,length,entryId}=config;
  if(typeof project!=='string'||fs.realpathSync(project)!==project||!uuid.test(destinationId)||!uuid.test(path.basename(source))||
    fs.realpathSync(source)!==source||fs.realpathSync(stage)!==stage||path.dirname(source)!==path.dirname(stage)||path.basename(stage)!=='.fork-'+destinationId||
    typeof journal!=='string'||path.basename(journal)!==journal||!journal.endsWith('.jsonl')||!Number.isSafeInteger(length))fail('会话分支请求无效');
  const sourceFile=regular(source,`sdk/${journal}`,JOURNAL_LIMIT),bytes=fs.readFileSync(sourceFile);
  if(bytes.length!==length)fail('会话已更新，请重新选择消息');
  const selected=selectFork(bytes,project,entryId),sdkDir=path.join(stage,'sdk');fs.mkdirSync(sdkDir,{mode:0o700});
  // Feed only the cutoff prefix to the SDK: its label map otherwise includes future labels.
  const input=path.join(sdkDir,'input.jsonl');write(input,[selected.header,...selected.entries].map(e=>JSON.stringify(e)).join('\n')+'\n');
  const engine=fs.realpathSync(config.engine);
  const version=read(engine,'node_modules/@mariozechner/pi-coding-agent/package.json',64000).version;
  if(version!=='0.73.1')fail('Agent 引擎版本不匹配');
  const {SessionManager}=await import(pathToFileURL(path.join(engine,'node_modules/@mariozechner/pi-coding-agent/dist/core/session-manager.js')).href);
  const manager=SessionManager.open(input,sdkDir),output=manager.createBranchedSession(entryId);
  if(!output||path.dirname(output)!==sdkDir)fail('无法创建分支日志');
  const header={...manager.getHeader(),parentSession:sourceFile},entries=manager.getEntries();
  // Explicitly persist user-only branches too; public SDK accessors define the fixed format.
  const encoded=[header,...entries].map(e=>JSON.stringify(e)).join('\n')+'\n';
  if(Buffer.byteLength(encoded)>JOURNAL_LIMIT)fail('新会话超过 32 MiB');
  if(fs.existsSync(output))fs.unlinkSync(output);write(output,encoded);fs.unlinkSync(input);
  const reopened=SessionManager.open(output,sdkDir);
  if(reopened.getHeader()?.id===selected.header.id||reopened.getBranch(entryId).length!==selected.entries.length)fail('新会话日志校验失败');
  const manifests=copyResources(source,stage,path.join(path.dirname(source),destinationId),selected.entries);
  let turns=0,lastPrompt='',plan=[],transcript='';
  for(const entry of selected.entries){
    if(entry.type==='custom'&&entry.customType==='termux-plan'){if(!Array.isArray(entry.data))fail('计划记录无效');plan=entry.data;}
    if(entry.type!=='message')continue;
    let text=textOf(entry.message),role=entry.message.role;
    if(role==='user'){
      turns++;lastPrompt=text;const marker=text.match(new RegExp(`\\[附件消息 (${UUID})\\]`));if(marker)text=manifests.get(marker[1]).display;
    }
    transcript+=`\n${role==='user'?'你':role==='assistant'?'Agent':role==='toolResult'?'工具 · '+entry.message.toolName:role}\n${text}\n`;
    if(transcript.length>160000)transcript=transcript.slice(-160000);
  }
  if(!turns||lastPrompt.length>64000||Buffer.byteLength(JSON.stringify(plan))>256*1024)fail('分支会话元数据无效或过大');
  write(path.join(stage,'fork-result.json'),JSON.stringify({turns,lastPrompt,plan,transcript,sessionId:header.id}));
  return {ok:true};
}

if(process.argv[1]&&import.meta.url===pathToFileURL(path.resolve(process.argv[1])).href){
  let input='';process.stdin.setEncoding('utf8');
  try{
    for await(const chunk of process.stdin){input+=chunk;if(input.length>16384)fail('分支请求过大');}
    process.umask(0o077);await forkSession(JSON.parse(input));process.stdout.write('{"ok":true}\n');
  }catch(error){process.stdout.write(JSON.stringify({error:String(error?.message??error).slice(0,2000)})+'\n');process.exitCode=1;}
}
