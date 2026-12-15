import {test} from 'node:test';
import assert from 'node:assert/strict';
import {toolCodeStream} from '../../main/assets/ide/agent/tool-code.mjs';
function event(type,index,name,args){return {type,contentIndex:index,partial:{content:Array.from({length:index+1},(_,i)=>i===index?{type:'toolCall',name,arguments:args}:null)}};}
function decoded(events,id,field){let value='';for(const e of events.filter(e=>e.id===id&&e.field===field))value=(e.reset?'':value)+e.text;return value;}
test('discarding a failed attempt cancels pending previews without flushing stale code',async()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e),x=>x,10);
 stream.update(event('toolcall_delta',0,'edit',{path:'a.cpp',edits:[{oldText:'old',newText:'FAILED'}]}));stream.discard();
 await new Promise(r=>setTimeout(r,25));assert.deepEqual(events,[]);
 stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:[{oldText:'old',newText:'RECOVERED'}]}));stream.finish();
 assert(!JSON.stringify(events).includes('FAILED'));assert.equal(decoded(events,events[0].id,'newText'),'RECOVERED');
});
test('decoded code streams before execution, is throttled, and fragments remain bounded',async()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e),x=>x,10);const code='// 中文😀 "quoted" \\ path\n'.repeat(18000);
 stream.update(event('toolcall_delta',0,'write',{path:'ti84.cpp',content:code.slice(0,20)}));
 stream.update(event('toolcall_delta',0,'write',{path:'ti84.cpp',content:code.slice(0,40)}));assert.equal(events.length,0);
 await new Promise(r=>setTimeout(r,25));assert.equal(decoded(events,events[0].id,'content'),code.slice(0,40));assert(!events.some(e=>e.done));
 stream.update(event('toolcall_end',0,'write',{path:'ti84.cpp',content:code}));
 assert.equal(new Set(events.map(e=>e.id)).size,1);assert.equal(decoded(events,events[0].id,'content'),code);
 assert(events.every(e=>Buffer.byteLength(JSON.stringify(e))<100000));assert(events.at(-1).done);stream.finish();
});
test('parallel edits, corrected partial values, redaction and interrupted tails are preserved',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e),x=>x.replaceAll('private-key','[REDACTED]'));
 stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',oldText:'line "old"\n',newText:'partial'}));
 stream.update(event('toolcall_delta',0,'edit',{path:'a.cpp',oldText:'line "old"\n',newText:'corrected private-key\n'}));
 stream.update(event('toolcall_delta',1,'write',{path:'b.cpp',content:'parallel'}));stream.finish();
 const ids=[...new Set(events.map(e=>e.id))];assert.equal(ids.length,2);
 assert.equal(decoded(events,ids[0],'newText'),'corrected [REDACTED]\n');assert.equal(decoded(events,ids[1],'content'),'parallel');
 assert(events.filter(e=>e.id===ids[0]&&e.field==='newText').some(e=>e.reset));assert.equal(events.filter(e=>e.done).length,3);
 stream.begin();stream.update(event('toolcall_end',0,'write',{path:'a.cpp',content:'new turn'}));assert(!ids.includes(events.at(-1).id));stream.finish();
});
test('non file tools never forward arbitrary arguments',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e));stream.update(event('toolcall_delta',0,'bash',{command:'hidden'}));stream.finish();assert.deepEqual(events,[]);
});

test('pending code is emitted before subsequent ordinary text',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e));
 stream.update(event('toolcall_delta',0,'write',{path:'a.cpp',content:'already received'}));assert.equal(events.length,0);
 stream.update({type:'text_start'});assert.equal(decoded(events,events[0].id,'content'),'already received');stream.finish();
});
test('path metadata cannot overflow the bounded JSONL channel',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e));stream.update(event('toolcall_end',0,'write',{path:'\\'.repeat(600000),content:'code'}));
 assert(events.every(e=>Buffer.byteLength(JSON.stringify(e))<100000));stream.finish();
});

test('SDK edits array streams every replacement in one call including empty values',async()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e),x=>x,5);
 stream.update(event('toolcall_delta',0,'edit',{path:'a.cpp',edits:[{oldText:'BEFORE_0',newText:'AFTER_0'},{oldText:'BEFORE_1',newText:'AF'}]}));
 await new Promise(r=>setTimeout(r,15));const id=events[0].id;
 const value=(field,index)=>{let text='';for(const e of events.filter(e=>e.field===field&&e.editIndex===index))text=(e.reset?'':text)+e.text;return text;};
 assert.equal(value('oldText',0),'BEFORE_0');assert.equal(value('newText',1),'AF');assert(!events.some(e=>e.done));
 stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:[{oldText:'BEFORE_0',newText:''},{oldText:'BEFORE_1',newText:'AFTER_1'}]}));
 assert.equal(value('newText',0),'');assert.equal(value('newText',1),'AFTER_1');assert.equal(new Set(events.map(e=>e.id)).size,1);assert.equal(events.at(-1).id,id);assert.equal(events.at(-1).editCount,2);assert(events.at(-1).done);stream.finish();
});
test('SDK stringified edits and legacy additions are display-only decoded',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e));stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:JSON.stringify([{oldText:'A',newText:'B'}]),oldText:'C',newText:'D',secret:'DO_NOT_FORWARD'}));
 assert(events.some(e=>e.editIndex===0&&e.field==='oldText'&&e.text==='A'));assert(events.some(e=>e.editIndex===1&&e.field==='newText'&&e.text==='D'));assert.equal(events.at(-1).editCount,2);assert(!JSON.stringify(events).includes('DO_NOT_FORWARD'));stream.finish();
});
test('corrected edit arrays discard removed replacements and resend reintroduced fields',()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e));
 stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:[{oldText:'A',newText:'B'},{oldText:'C',newText:'D'}]}));
 stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:[{oldText:'A',newText:'B'}]}));assert.equal(events.at(-1).editCount,1);
 const offset=events.length;stream.update(event('toolcall_end',0,'edit',{path:'a.cpp',edits:[{oldText:'A',newText:'B'},{oldText:'C',newText:'D'}]}));
 assert(events.slice(offset).some(e=>e.editIndex===1&&e.field==='newText'&&e.text==='D'));stream.finish();
});

test('array shrink and regrowth within one throttle interval cannot duplicate code',async()=>{
 const events=[],stream=toolCodeStream(e=>events.push(e),x=>x,5);const args={path:'a.cpp',edits:[{oldText:'A',newText:'B'},{oldText:'C',newText:'D'}]};
 stream.update(event('toolcall_end',0,'edit',args));
 stream.update(event('toolcall_delta',0,'edit',{path:'a.cpp',edits:args.edits.slice(0,1)}));stream.update(event('toolcall_delta',0,'edit',args));await new Promise(r=>setTimeout(r,15));
 let value='';for(const e of events.filter(e=>e.editIndex===1&&e.field==='newText'))value=(e.reset?'':value)+e.text;assert.equal(value,'D');stream.finish();
});
