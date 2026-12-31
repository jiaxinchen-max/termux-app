import {deadline} from './request-policy.mjs';
import {uiReadOnly} from './ui-tools.mjs';
import {randomUUID} from 'node:crypto';

const reads=new Set(['read','ls','find','grep','ide_status','ide_logs','ide_wait','ide_screenshot','update_plan','subagent']);
export const IDE_TOOLS=['ide_status','ide_build','ide_run','ide_debug','ide_logs','ide_wait','ide_screenshot','ide_input'];
/** Apply after every SDK payload hook, including autonomous compaction requests. */
export function outputLimit(payload,limit=0){
  const result={...payload};delete result.max_tokens;delete result.max_completion_tokens;delete result.max_output_tokens;
  if(Number.isSafeInteger(limit)&&limit>0)result.max_tokens=limit;
  return result;
}
export function outputTransport(transport,limit=0){return(model,context,options)=>transport(model,context,{...options,onPayload:async(value,wireModel)=>outputLimit(await options?.onPayload?.(value,wireModel)??value,limit)});}
export function decision(mode,tool,args={},child=false){
  if(!['manual','accept_edits','auto','plan'].includes(mode))throw new Error('运行模式无效');
  const read=uiReadOnly(tool,args)||reads.has(tool)||tool==='memory'&&args.action==='read'||tool==='ide_debug'&&(args.action??'status')==='status';
  if(child||mode==='plan')return read?'allow':'deny';
  if(read)return 'allow';
  if(tool==='ide_run'&&args.action==='install'||tool==='ui_control'&&args.action==='runtime_apply')return 'ask';
  if(mode==='auto'||mode==='accept_edits'&&['write','edit'].includes(tool))return 'allow';
  return 'ask';
}
export function ideChannel(emit,redact){
  const pending=new Map();
  function request(tool,args,child=false){
    const id=randomUUID();
    return new Promise((resolve,reject)=>{
      const timer=tool==='__workspace_resource'?null:setTimeout(()=>{pending.delete(id);reject(new Error('IDE 工具响应超时，请查询状态，不要假定成功'));},80000);
      pending.set(id,{resolve,reject,timer});emit({type:'ide_request',id,tool,args,child});
    });
  }
  function response(value){const wait=pending.get(value.id);if(!wait)return;pending.delete(value.id);clearTimeout(wait.timer);value.error?wait.reject(new Error(redact(value.error))):wait.resolve(value.result);}
  function close(){for(const wait of pending.values()){clearTimeout(wait.timer);wait.reject(new Error('Agent 已停止'));}pending.clear();}
  return {request,response,close};
}
export function ideDefinitions(Type,channel,child=false,mode='manual'){
  const action=(...values)=>Type.Optional(Type.Union(values.map(value=>Type.Literal(value))));
  const optionalString=()=>Type.Optional(Type.String({maxLength:500}));
  const definitions=[
    ['ide_status','IDE 状态','读取当前工程类型、同步模型任务、运行状态和调试器状态。',Type.Object({})],
    ['ide_build','IDE 构建','通过 IDE 前台任务构建，返回真实任务 ID。Android 先 sync，再 build/make/clean/rebuild 或指定模型中存在的 task；Linux 使用 build/clean/configure；prepare/check 调用工程匹配的工具链准备/检查。用 ide_wait 等待、ide_logs 读取编译诊断后修复源码并重试。',Type.Object({action:action('sync','build','make','clean','rebuild','configure','prepare','check'),target:optionalString(),task:optionalString()})],
    ['ide_run','IDE 运行','通过 IDE 内置程序面板运行 Linux/Java/GTK/Qt，不自行启动 X11。Android start 运行工程模型中的已安装应用，module 用于消歧；Algorithm 的 path 可指定解题文件。install 打开系统安装器，需要用户确认，不代表已安装。stop 按当前工程任务 ID 停止。',Type.Object({action:action('start','stop','install'),target:optionalString(),module:optionalString(),path:optionalString(),job_id:optionalString()})],
    ['ide_debug','IDE 调试','复用 IDE Java/C/C++ 调试后端。status 返回暂停位置、线程、栈和局部变量；断点行从 1 开始。操作后重新查询状态，command_submitted 不代表命令已完成。Android 应用调试未接通。',Type.Object({action:action('status','start','stop','pause','continue','step-over','step-into','step-out','breakpoint','thread','frame','children'),target:optionalString(),path:optionalString(),line:Type.Optional(Type.Integer({minimum:1,maximum:1000000})),enabled:Type.Optional(Type.Boolean()),thread:optionalString(),frame:optionalString(),handle:optionalString(),offset:Type.Optional(Type.Integer({minimum:0,maximum:100000})),pause_id:Type.Optional(Type.Number())})],
    ['ide_logs','IDE 诊断日志','读取当前工程构建/运行任务真实日志。source=runtime 在 Linux 工程读取任务/控制台日志（含崩溃退出状态），Android 工程读取所属应用的 IDE 日志桥接。filter 为普通子串；分析编译错误时取日志后修改文件，不把启动请求当作成功。',Type.Object({source:action('build','runtime'),job_id:optionalString(),filter:optionalString(),max_chars:Type.Optional(Type.Integer({minimum:1000,maximum:16000}))})],
    ['ide_wait','等待 IDE 任务','等待构建或需要终态的指定任务完成，最多 60 秒。仍 active 时继续等待；失败时读取日志后修复，不能声称成功。常驻图形目标的就绪由 ide_screenshot 的有效画面确认。',Type.Object({job_id:Type.String({maxLength:100}),timeout_seconds:Type.Optional(Type.Integer({minimum:0,maximum:60}))})],
    ['ide_input','操作运行界面','仅操作当前工程的内置 Linux GUI。先 ide_screenshot，再使用该图片最新 frame_id 和整数像素坐标；每帧仅可执行一次；工具按最终图片像素中心换算 X11 绝对坐标，越界与源分辨率失效时拒绝。宿主隐藏、缩放或平移不改变该坐标。鼠标 move/click/double_click/drag/scroll，真实单指 touch_tap/touch_swipe，text 输入 UTF-8，key 支持字母数字、Enter/Tab/Escape/Backspace/Delete/Space/ArrowLeft/ArrowRight/ArrowUp/ArrowDown/Home/End/PageUp/PageDown/F1–F12，可组合 Ctrl/Alt/Shift/Meta。scroll delta 为刻度，正值向右/下。动作仅发送一次，之后有界观察并沿用截图尺度。completed 只表示输入序列完成；observation.state=pixels_changed 仅表示呈现像素变化，不是应用确认。no_change_observed、screenshot_error 或 state=unknown 时先 ide_screenshot 只读重新观察，结合 ide_logs 检查；禁止因画面未变化直接重放文字或点击。state=rejected 表示未发送，按 error_code/recovery 恢复。仅传对应动作的字段。',Type.Object({frame_id:Type.String({maxLength:100}),action:Type.Union(['move','click','double_click','drag','scroll','touch_tap','touch_swipe','text','key'].map(v=>Type.Literal(v))),x:Type.Optional(Type.Integer({minimum:0})),y:Type.Optional(Type.Integer({minimum:0})),to_x:Type.Optional(Type.Integer({minimum:0})),to_y:Type.Optional(Type.Integer({minimum:0})),button:action('left','middle','right'),duration_ms:Type.Optional(Type.Integer({minimum:50,maximum:5000})),delta_x:Type.Optional(Type.Integer()),delta_y:Type.Optional(Type.Integer()),text:Type.Optional(Type.String({maxLength:4096})),key:optionalString(),modifiers:Type.Optional(Type.Array(Type.Union(['Ctrl','Alt','Shift','Meta'].map(v=>Type.Literal(v))),{maxItems:4,uniqueItems:true}))})],
    ['ide_screenshot','查看运行画面','截取当前工程内置 X11 完整根画面的实际像素（含 GPU），并以图片返回，供视觉模型检查布局、渲染与运行状态。支持隐藏时按需取帧，不展开面板；不含宿主黑边和 renderer 鼠标光标层。不截取其他应用或系统屏幕；控制台使用 ide_logs。未指定 max_edge 时沿用本会话上一张图片的有效边长，首次默认1280。只用当前图片 width/height 与 frame_id 计算坐标。需先 ide_run 启动图形目标，模型服务必须支持图片输入。',Type.Object({max_edge:Type.Optional(Type.Integer({minimum:256,maximum:1600}))})]
  ];
  return definitions.filter(([name])=>(!child||['ide_status','ide_logs'].includes(name))&&(mode!=='plan'||name!=='ide_input')).map(([name,label,description,parameters])=>({name,label,description,parameters,
    execute:async(id,args)=>{
      const value=await channel.request(name,args,child);
      if(!['ide_screenshot','ide_input'].includes(name)||value.data===undefined)return {content:[{type:'text',text:JSON.stringify(value)}]};
      const {data,mime_type,...metadata}=value;
      if(mime_type!=='image/jpeg'||typeof data!=='string'||data.length>327680||!data.startsWith('/9j/')||!/^[A-Za-z0-9+/]+={0,2}$/.test(data))throw new Error('IDE 截图数据无效');
      return {content:[{type:'text',text:JSON.stringify(metadata)},{type:'image',data,mimeType:mime_type}]};
    }}));
}

/** Independent read-only SDK sessions, capped for phones; no nested delegation or edit races. */
export function subagents(Type,create,emit,redact,timeoutSeconds=0){
  const children=new Map();let closing=false;
  const snapshot=e=>({id:e.id,task:e.task,state:e.state,text:e.text,error:e.error,progress:e.progress||''});
  function update(e){emit({type:'subagent',...snapshot(e)});}
  function clearProgress(e){clearTimeout(e.retryTimer);e.progress='';}
  function activity(id,event){
    const e=children.get(id);if(!e||e.cancelled||e.state!=='running')return;
    clearProgress(e);
    if(['correcting','paused'].includes(event.phase)){e.progress=redact(event.reason);update(e);return;}
    if(event.phase!=='waiting'){update(e);return;}
    const until=performance.now()+event.delay_ms;
    const tick=()=>{if(e.cancelled||e.state!=='running')return;e.progress='连接暂时中断 · 第 '+event.retry+' 次重试 · '+Math.max(0,Math.ceil((until-performance.now())/1000))+' 秒后重试';update(e);e.retryTimer=setTimeout(tick,1000);};tick();
  }
  async function cancel(e){e.cancelled=true;clearProgress(e);if(e.session)await e.session.abort();}
  async function run(e){
    let cancelDeadline=()=>{};
    try{
      e.session=await create(e.id);if(e.cancelled||closing)throw new Error('子 Agent 已取消');
      cancelDeadline=deadline(timeoutSeconds,()=>{e.error='子任务超时';void cancel(e);});
      await e.session.prompt(e.task,{expandPromptTemplates:false});
      if(e.cancelled)throw new Error(e.error||'子 Agent 已取消');
      const message=[...e.session.messages].reverse().find(m=>m.role==='assistant');
      if(message?.stopReason==='error'||message?.reasoningBudgetExhausted)throw new Error(message.errorMessage||'子 Agent 请求失败');
      e.text=redact(message?.content?.filter(c=>c.type==='text').map(c=>c.text).join('\n')||'无文本结果').slice(0,12000);e.state='completed';
    }catch(error){e.error=redact(error.message||String(error));e.state=e.cancelled?'cancelled':'failed';}
    finally{cancelDeadline();clearProgress(e);e.session?.dispose();e.session=null;update(e);}
  }
  async function execute(id,args){
    if(closing)throw new Error('Agent 正在停止');
    if(args.action==='spawn'){
      if([...children.values()].filter(e=>e.state==='running').length>=2)throw new Error('最多两个并发子 Agent，请先等待或取消');
      if(!args.task?.trim()||args.task.length>12000)throw new Error('子任务为空或过长');
      if(children.size>=8){const old=[...children.values()].find(e=>e.state!=='running');if(!old)throw new Error('子任务已满');children.delete(old.id);}
      const e={id:randomUUID(),task:redact(args.task),state:'running',text:'',error:'',cancelled:false};children.set(e.id,e);update(e);e.promise=run(e);
      return {id:e.id,state:e.state,read_only:true};
    }
    if(args.action==='list')return [...children.values()].map(snapshot);
    const e=children.get(args.id);if(!e)throw new Error('没有该子 Agent');
    if(args.action==='cancel'){await cancel(e);return snapshot(e);}
    if(args.action!=='wait')throw new Error('未知子任务操作');
    let timer;try{await Promise.race([e.promise,new Promise(resolve=>{timer=setTimeout(resolve,Math.max(0,Math.min(30,args.timeout_seconds??30))*1000);})]);}finally{clearTimeout(timer);}
    return snapshot(e);
  }
  async function stop(){await Promise.allSettled([...children.values()].filter(e=>e.state==='running').map(cancel));}
  async function close(){closing=true;await stop();}
  const tool={name:'subagent',label:'子 Agent',description:'启动独立上下文的只读分析子 Agent；共享当前工程文件，不能编辑、执行命令、构建或继续派生。最多两个并发；spawn 返回 ID 后可并行分工，必须 wait 收集结果。父任务结束或停止会取消未完成子任务。',
    parameters:Type.Object({action:Type.Union(['spawn','wait','list','cancel'].map(v=>Type.Literal(v))),task:Type.Optional(Type.String({maxLength:12000})),id:Type.Optional(Type.String({maxLength:100})),timeout_seconds:Type.Optional(Type.Integer({minimum:0,maximum:30}))}),
    execute:async(id,args)=>({content:[{type:'text',text:JSON.stringify(await execute(id,args))}]})};
  return {tool,stop,close,activity};
}
