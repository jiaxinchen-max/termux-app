import {test} from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import {randomUUID} from 'node:crypto';
import {attachmentImages,imagePersistence,runAttachedPrompt} from '../../../termux-ui/src/main/assets/ide/agent/attachments.mjs';

function fixture(t){const root=fs.mkdtempSync(path.join(os.tmpdir(),'agent-attachment-'));t.after(()=>fs.rmSync(root,{recursive:true,force:true}));const relative=`attachments/${randomUUID()}/${randomUUID()}.jpg`;fs.mkdirSync(path.dirname(path.join(root,relative)),{recursive:true});const bytes=Buffer.from([255,216,255,224,0,1,2,3,4]);fs.writeFileSync(path.join(root,relative),bytes);return {root,relative,bytes};}
test('wire references become real typed images without passing base64 over JSONL',t=>{const {root,relative,bytes}=fixture(t);const images=attachmentImages(root,[{path:relative,mimeType:'image/jpeg'}]);assert.equal(images[0].type,'image');assert.deepEqual(Buffer.from(images[0].data,'base64'),bytes);});
test('image loading rejects traversal, symlinks, wrong MIME and oversized sources',t=>{
  const {root,relative}=fixture(t);assert.throws(()=>attachmentImages(root,[{path:'../secret',mimeType:'image/jpeg'}]));assert.throws(()=>attachmentImages(root,[{path:relative,mimeType:'text/plain'}]));
  const file=path.join(root,relative);fs.unlinkSync(file);fs.symlinkSync('/etc/passwd',file);assert.throws(()=>attachmentImages(root,[{path:relative,mimeType:'image/jpeg'}]));fs.unlinkSync(file);fs.writeFileSync(file,Buffer.alloc(2*1024*1024+1));assert.throws(()=>attachmentImages(root,[{path:relative,mimeType:'image/jpeg'}]));
});
test('journal stores bounded references; context and compaction branches restore images',t=>{
  const {root,bytes}=fixture(t);let stored;const manager={appendMessage:m=>{stored=m;return 'id';},buildSessionContext:()=>({messages:[stored]}),getBranch:()=>[{message:stored}]};
  imagePersistence(manager,root);const message={role:'user',content:[{type:'text',text:'look'},{type:'image',mimeType:'image/jpeg',data:bytes.toString('base64')}]};
  manager.appendMessage(message);assert.equal(stored.content[1].data,'');assert.match(stored.content[1].termuxImage,/^images\/[a-f0-9]{64}\.jpg$/);assert.ok(JSON.stringify(stored).length<512);
  assert.equal(manager.buildSessionContext().messages[0].content[1].data,message.content[1].data);assert.equal(manager.getBranch()[0].message.content[1].data,message.content[1].data);assert.equal(stored.content[1].data,'');
  // Restore using a new manager over the same lightweight journal, without migration.
  const reopened={appendMessage:m=>{stored=m;},buildSessionContext:()=>({messages:[stored]}),getBranch:()=>[{message:stored}]};imagePersistence(reopened,root);assert.equal(reopened.buildSessionContext().messages[0].content[1].data,message.content[1].data);
});
test('large image histories do not produce inline base64 journal growth',t=>{
  const {root}=fixture(t);let entries=[];const manager={appendMessage:m=>entries.push(m),buildSessionContext:()=>({messages:entries}),getBranch:()=>entries.map(message=>({message}))};imagePersistence(manager,root);
  const bytes=Buffer.alloc(1024*1024);bytes[0]=255;bytes[1]=216;for(let i=0;i<26;i++){bytes[8]=i;manager.appendMessage({role:'user',content:[{type:'image',mimeType:'image/jpeg',data:bytes.toString('base64')}]});}
  assert.ok(JSON.stringify(entries).length<16000);assert.equal(fs.readdirSync(path.join(root,'images')).length,26);
});
test('tail queue retry preserves image ownership for each message',async()=>{
  const first=[{data:'first'}],a=[{data:'a'}],b=[{data:'b'}],calls=[];let pending=2;
  const session={get pendingMessageCount(){return pending;},prompt:async(text,options)=>{calls.push(['prompt',text,options.images]);},steer:async(text,images)=>calls.push(['steer',text,images]),clearQueue:()=>{pending=0;return {steering:['queued-a','queued-b']};}};
  await runAttachedPrompt(session,'initial',first,text=>({text,images:text==='queued-a'?a:b}));assert.deepEqual(calls,[['prompt','initial',first],['prompt','queued-a',a],['steer','queued-b',b]]);
});

test('credential redaction preserves typed image bytes and hashed image references',async()=>{
  const {credentialSafeJson}=await import('../../../termux-ui/src/main/assets/ide/agent/context.mjs');
  const image={type:'image',mimeType:'image/jpeg',data:'/9j/AAABAgME'};
  const reference={type:'image',mimeType:'image/jpeg',data:'',termuxImage:'images/'+'a'.repeat(64)+'.jpg'};
  const redacted=JSON.parse(credentialSafeJson({key:'aaa',text:'aaa is secret',image,reference},s=>s.replaceAll('a','*')));
  assert.equal(redacted.key,'***');assert.equal(redacted.text,'*** is secret');assert.deepEqual(redacted.image,image);assert.deepEqual(redacted.reference,reference);
});
