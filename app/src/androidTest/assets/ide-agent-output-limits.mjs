import assert from 'node:assert/strict';
import path from 'node:path';
import {pathToFileURL} from 'node:url';
import {createRequire} from 'node:module';
const require=createRequire(process.argv[2]);
const sdk=await import(pathToFileURL(path.join(path.dirname(process.argv[2]),'node_modules/@mariozechner/pi-coding-agent/dist/index.js')));
const ai=await import(pathToFileURL(path.join(path.dirname(process.argv[2]),'node_modules/@mariozechner/pi-ai/dist/index.js')));
const {streamSimpleOpenAICompletions}=await import(pathToFileURL(path.join(path.dirname(process.argv[2]),'node_modules/@mariozechner/pi-ai/dist/providers/openai-completions.js')));
const {outputLimit,outputTransport}=await import(pathToFileURL(process.argv[3]));
assert.deepEqual(outputLimit({max_tokens:8192,max_completion_tokens:4096,max_output_tokens:512,stream:true}),{stream:true});
const auth=sdk.AuthStorage.inMemory();auth.setRuntimeApiKey('fixture','fixture-only');
const registry=sdk.ModelRegistry.inMemory(auth);
for(const limit of [0,5000000]){
 registry.registerProvider('fixture',{name:'fixture',baseUrl:process.argv[4],api:'openai-completions',apiKey:'fixture-only',streamSimple:outputTransport(streamSimpleOpenAICompletions,limit),models:[{id:'fixture-model',name:'fixture',reasoning:false,input:['text'],contextWindow:131072,maxTokens:32768,cost:{input:0,output:0,cacheRead:0,cacheWrite:0},compat:{supportsDeveloperRole:false,maxTokensField:'max_tokens'}}]});
 const result=await ai.completeSimple(registry.find('fixture','fixture-model'),{messages:[{role:'user',content:'SDK_SUMMARY_PROBE',timestamp:Date.now()}]},{apiKey:'fixture-only',maxTokens:8192,onPayload:body=>({...body,max_tokens:7000})});
 assert.equal(result.stopReason,'stop');
}
console.log('OUTPUT_TRANSPORT_OK');
