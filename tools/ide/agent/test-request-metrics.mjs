import {test} from 'node:test';
import assert from 'node:assert/strict';
import {attemptMetrics,usageCapabilities,refusesUsage} from '../../../termux-ui/src/main/assets/ide/agent/request-metrics.mjs';
import {recoveringTransport,unlimitedRequests,withResponseMetadata,withRequestOwner,explicitContextOverflow} from '../../../termux-ui/src/main/assets/ide/agent/request-policy.mjs';
function stream(){const queue=[];let wake,end=false,resolve;const result=new Promise(r=>resolve=r);return {
  push(e){queue.push(e);if(['done','error'].includes(e.type)){end=true;resolve(e.message??e.error);}wake?.();},end(){end=true;wake?.();},result:()=>result,
  async *[Symbol.asyncIterator](){while(queue.length||!end){if(queue.length)yield queue.shift();else await new Promise(r=>wake=r);}}
};}
const done=()=>({role:'assistant',stopReason:'stop',content:[{type:'text',text:'ok'}],usage:{input:0,output:0,cacheRead:0,cacheWrite:0}});
const error=text=>({...done(),stopReason:'error',content:[],errorMessage:text});
let sequence=0;
function fixture(replies){
  const calls=[],headers=[],metrics=[];class Client{
    fetchWithTimeout(){throw new Error('unused');}
    post(path,options){calls.push(options.body);headers.push(options.headers);const reply=replies[Math.min(calls.length-1,replies.length-1)];return {async withResponse(){
      if(reply.error)throw new Error(reply.error);reply.beforeStream?.();
      return {data:{async *[Symbol.asyncIterator](){for(const c of reply.chunks??[])yield c;}},response:{status:200}};
    }};}
  }
  unlimitedRequests(Client,{});const client=new Client();
  const transport=(model,context,options)=>{const s=stream();queueMicrotask(async()=>{try{
    const {data}=await client.post('/chat/completions',{body:{stream:true,model:model.id,messages:context.messages??[]},signal:options.signal}).withResponse();
    s.push({type:'start',partial:done()});
    for await(const c of data){for(const choice of c.choices??[])if(choice.delta?.content)s.push({type:'text_delta',delta:choice.delta.content,partial:done()});}
    const last=replies[Math.min(calls.length-1,replies.length-1)].terminal??done();s.push(last.stopReason==='error'?{type:'error',error:last}:{type:'done',message:last});
  }catch(e){s.push({type:'error',error:error(e.message)});}s.end();});return s;};
  const wrapped=recoveringTransport(transport,stream,{onMetrics:m=>metrics.push(m),sleep:async()=>{},isOverflow:m=>explicitContextOverflow(m)});
  const model={id:'metrics-'+(++sequence),baseUrl:'https://fixture.invalid/v1'};
  return {calls,headers,metrics,run:(options={},context={})=>wrapped(model,context,options).result(),transport,model};
}
test('monotonic first meaningful response differs from body text; starts and empty deltas do not count',()=>{
  let now=100;const m=attemptMetrics({request_id:'r',attempt:0,now:()=>now});now=130;m.event({type:'start'});m.event({type:'text_delta',delta:''});
  assert.equal(m.value.first_response_ms,null);now=150;m.event({type:'thinking_delta',delta:'thought'});now=190;m.event({type:'text_delta',delta:'text'});now=210;
  assert.deepEqual([m.value.first_response_ms,m.value.first_text_ms,m.finish('stop').elapsed_ms],[50,90,110]);
  assert.equal(attemptMetrics({request_id:'other',attempt:0}).finish('aborted').first_text_ms,null);
});
test('cache presence, zero, malformed values and inconsistent counts remain distinct',()=>{
  const m=attemptMetrics({request_id:'r',attempt:0});m.chunk({usage:{prompt_tokens:100,completion_tokens:0}});
  assert.equal(m.value.cache_read_tokens,null);assert.equal(m.value.output_tokens,0);
  m.chunk({usage:{prompt_tokens:100,completion_tokens:5,prompt_tokens_details:{cached_tokens:0}}});assert.equal(m.value.cache_read_tokens,0);
  m.chunk({usage:{prompt_tokens:100,completion_tokens:5,prompt_tokens_details:{cached_tokens:70,cache_write_tokens:10}}});assert.equal(m.value.cache_read_tokens,60);assert.equal(m.value.cache_write_tokens,10);
  for(const bad of [-1,1.5,Infinity,'20',null]){m.chunk({usage:{prompt_tokens:100,prompt_tokens_details:{cached_tokens:bad}}});assert.equal(m.value.cache_read_tokens,null);}
  m.chunk({usage:{prompt_tokens:100,prompt_tokens_details:{cached_tokens:101}}});assert.equal(m.value.cache_read_tokens,null);
  m.chunk({usage:{completion_tokens:2,prompt_tokens_details:{cached_tokens:10}}});assert.equal(m.value.input_tokens,null);assert.equal(m.value.cache_read_tokens,null);
});
test('capability refusal expires after five minutes and stays isolated by identity',()=>{
  let time=0;const c=usageCapabilities(()=>time);c.refuse('a');assert.equal(c.omit('a'),true);assert.equal(c.omit('b'),false);time=299999;assert.equal(c.omit('a'),true);time++;assert.equal(c.omit('a'),false);
});
test('strict optional-field refusal requires explicit status, field and no meaningful output',()=>{
  const metadata={status:400,metrics:attemptMetrics({request_id:'r',attempt:0})};
  assert.equal(refusesUsage(error('400 Unknown parameter: stream_options'),metadata),true);
  for(const status of [401,403,429,500])assert.equal(refusesUsage(error('Unsupported include_usage'),{...metadata,status}),false);
  for(const text of ['400 bad parameter','400 unsupported max_tokens','400 context_length_exceeded include_usage'])assert.equal(refusesUsage(error(text),metadata),false);
  metadata.metrics.event({type:'toolcall_delta',delta:'{'});assert.equal(refusesUsage(error('400 unsupported stream_options'),metadata),false);
});
test('parsed client chunks request usage, preserve missing fields and report raw final input separately',async()=>{
  const f=fixture([{chunks:[{choices:[{delta:{content:'ok'}}]},{usage:{prompt_tokens:100,completion_tokens:20,prompt_tokens_details:{cached_tokens:0}}}]}]);
  const result=await f.run();assert.deepEqual(f.calls[0].stream_options,{include_usage:true});
  assert.equal(f.metrics.length,1);assert.equal(f.metrics[0].input_tokens,100);assert.equal(f.metrics[0].cache_read_tokens,0);assert.equal(f.metrics[0].cache_write_tokens,null);
  assert.equal(result.providerInputTokens,100);assert.equal(result.usage.input,0);assert.ok(f.metrics[0].first_text_ms>=0);
  const missing=fixture([{chunks:[]}]);await missing.run();assert.equal(missing.metrics[0].input_tokens,null);assert.equal(missing.metrics[0].first_response_ms,null);
});
test('a 400 field refusal retries once and a later request reuses only that identity capability',async()=>{
  const f=fixture([{error:'400 Unknown parameter: stream_options'},{chunks:[]}]);
  await f.run();assert.equal(f.calls.length,2);assert.ok(f.calls[0].stream_options);assert.equal(f.calls[1].stream_options,undefined);
  assert.deepEqual(f.metrics.map(m=>m.attempt),[0,1]);await f.run();assert.equal(f.calls[2].stream_options,undefined);
  assert.deepEqual(f.headers.map(h=>h['X-Client-Request-Id']),f.metrics.map(m=>m.client_request_id));
  assert.equal(new Set(f.metrics.map(m=>m.client_request_id)).size,3);
  const independent=fixture([{chunks:[]}]);await independent.run();assert.ok(independent.calls[0].stream_options);
});
test('image diagnostics count wire images and accept only valid provider counters and completion IDs',async()=>{
  const images={role:'user',content:[
    {type:'text',text:'PRIVATE_TEXT'},
    {type:'image_url',image_url:{url:'data:image/jpeg;base64,PRIVATE_IMAGE'}},
    {type:'image_url',image_url:{url:'https://example.invalid/PRIVATE_URL'}},
  ]};
  const f=fixture([{chunks:[{id:'bad/PRIVATE_ID'},{id:'chatcmpl-1',
    usage:{prompt_tokens:100,prompt_tokens_details:{image_tokens:50}}}]}]);
  await f.run({},{messages:[images]});
  const m=f.metrics[0];
  assert.equal(m.client_request_id,m.request_id+'-0');
  assert.equal(m.provider_completion_id,'chatcmpl-1');
  assert.equal(m.image_count,2);
  assert.equal(m.image_tokens,50);
  assert.doesNotMatch(JSON.stringify(m),/PRIVATE_/);
  const raw=attemptMetrics({request_id:'r',attempt:0});
  for(const bad of [-1,1.5,101,'20',null]){
    raw.chunk({usage:{prompt_tokens:100,prompt_tokens_details:{image_tokens:bad}}});
    assert.equal(raw.value.image_tokens,null);
  }
  raw.chunk({usage:{prompt_tokens:100,prompt_tokens_details:{image_tokens:0}}});
  assert.equal(raw.value.image_tokens,0);
});
test('auth, general rejection and refusal after body output never downgrade',async()=>{
  for(const reply of [{error:'401 unsupported stream_options'},{error:'400 unsupported other_field'},
    {chunks:[{choices:[{delta:{content:'already output'}}]}],terminal:error('400 unsupported stream_options')}]){
    const f=fixture([reply]);await f.run();assert.equal(f.calls.length,1);
  }
  const repeated=fixture([{error:'422 unsupported stream_options'}]);await repeated.run();assert.equal(repeated.calls.length,2);
});
test('failed retry usage and cancellation do not replace final input calibration or create text timing',async()=>{
  const f=fixture([{chunks:[{usage:{prompt_tokens:500}}],terminal:error('terminated')},{chunks:[{usage:{prompt_tokens:100}}]}]);
  assert.equal((await f.run()).providerInputTokens,100);assert.deepEqual(f.metrics.map(m=>m.input_tokens),[500,100]);
  const cancelled=fixture([{chunks:[]}]);const controller=new AbortController();controller.abort();await cancelled.run({signal:controller.signal});assert.equal(cancelled.calls.length,0);
});
test('summary and subagent metrics are attributed independently from the main request',async()=>{
  const f=fixture([{chunks:[{usage:{prompt_tokens:12}}]}]);await withRequestOwner({id:'child'},()=>f.run());assert.equal(f.metrics[0].purpose,'subagent');
  const summary=[];const {response}=await withResponseMetadata(()=>f.transport(f.model,{},{}).result(),{model:f.model,onMetrics:m=>summary.push(m)});
  assert.equal(response.stopReason,'stop');assert.equal(summary[0].purpose,'summary');assert.notEqual(summary[0].request_id,f.metrics[0].request_id);assert.equal(summary[0].input_tokens,12);
});
test('explicit overflow detection excludes local capacity estimates and unrelated parameter errors',()=>{
  assert.equal(explicitContextOverflow(error('400 context_length_exceeded: maximum context length is 32768')),true);
  assert.equal(explicitContextOverflow(error('400 unsupported stream_options; context limit')),false);
  assert.equal(explicitContextOverflow({...done(),usage:{input:999999}}),false);
});

test('cancellation before content ignores late parsed chunks and keeps all missing values unknown',async()=>{
  const controller=new AbortController(),f=fixture([{beforeStream:()=>controller.abort(),chunks:[{choices:[{delta:{content:'late'}}],usage:{prompt_tokens:100,completion_tokens:10}}]}]);
  const result=await f.run({signal:controller.signal});assert.equal(result.stopReason,'aborted');assert.equal(f.calls.length,1);
  assert.equal(f.metrics[0].status,'aborted');assert.equal(f.metrics[0].first_response_ms,null);assert.equal(f.metrics[0].first_text_ms,null);assert.equal(f.metrics[0].input_tokens,null);
});

test('parsed reasoning usage and first thinking/tool times remain distinct from body output',()=>{
  let time=0;const m=attemptMetrics({request_id:'r',attempt:0,now:()=>time});time=20;
  m.chunk({choices:[{delta:{reasoning_content:'think'}}]});time=40;
  m.chunk({choices:[{delta:{tool_calls:[{function:{arguments:'{}'}}]}}]});time=60;
  m.chunk({choices:[{delta:{content:'answer'}}],usage:{prompt_tokens:100,completion_tokens:20,
    prompt_tokens_details:{cached_tokens:75},completion_tokens_details:{reasoning_tokens:12}}});
  const result=m.finish('stop');assert.deepEqual([result.first_thinking_ms,result.first_tool_ms,result.first_text_ms],[20,40,60]);
  assert.equal(result.reasoning_tokens,12);assert.equal(result.uncached_input_tokens,25);
  for(const bad of [-1,1.5,'12',21]){
    m.chunk({usage:{prompt_tokens:100,completion_tokens:20,completion_tokens_details:{reasoning_tokens:bad}}});
    assert.equal(m.finish('stop').reasoning_tokens,null);assert.equal(m.finish('stop').uncached_input_tokens,null);
  }
});
test('final SDK payload diagnostics isolate main, each child, summaries and retry attempts',async()=>{
  const f=fixture([{chunks:[]}]),first={messages:[{role:'user',content:'first'}]},next={messages:[...first.messages,{role:'assistant',content:'answer'}]};
  await f.run({},first);assert.equal(f.metrics.at(-1).request_prefix.state,'initial');
  const childA={id:'a'},childB={id:'b'};
  await withRequestOwner(childA,()=>f.run({},first));assert.equal(f.metrics.at(-1).request_prefix.state,'initial');
  await withRequestOwner(childB,()=>f.run({},next));assert.equal(f.metrics.at(-1).request_prefix.state,'initial');
  await withRequestOwner(childA,()=>f.run({},next));assert.equal(f.metrics.at(-1).request_prefix.state,'appended');
  await withResponseMetadata(()=>f.transport(f.model,next,{}).result(),{model:f.model});
  await f.run({},next);assert.equal(f.metrics.at(-1).request_prefix.state,'appended');assert.equal(f.metrics.at(-1).request_prefix.shared_messages,1);
  const retry=fixture([{error:'400 Unknown parameter: stream_options'},{chunks:[]}]);await retry.run({},first);
  assert.deepEqual(retry.metrics.map(m=>m.request_prefix.state),['initial','identical']);
  assert.equal(retry.metrics[1].request_prefix.previous_request_id,retry.metrics[0].request_id);assert.equal(retry.metrics[1].request_prefix.previous_attempt,0);
});
