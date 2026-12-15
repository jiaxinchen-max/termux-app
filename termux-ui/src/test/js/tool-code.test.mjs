import {test} from 'node:test';
import assert from 'node:assert/strict';
import {toolCodeStream} from '../../main/assets/ide/agent/tool-code.mjs';
function event(type,index,name,args){return {type,contentIndex:index,partial:{content:Array.from({length:index+1},(_,i)=>i===index?{type:'toolCall',name,arguments:args}:null)}};}
function decoded(events,id,field){let value='';for(const e of events.filter(e=>e.id===id&&e.field===field))value=(e.reset?'':value)+e.text;return value;}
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
