<script setup>
import {nextTick,computed,ref,watch,onBeforeUnmount} from 'vue'
import api from '@/plugins/axios'

const props=defineProps({tenant:Object,resources:Array})
const base='/flow/studio/'+props.tenant.id
const scenarios={DISCOVERY:'按目标组合查询',PURCHASE:'采购评估',INVENTORY_AUDIT:'库存审计',TICKET_REVIEW:'工单复核'}
const scenario=ref('PURCHASE')
const purchase=computed(()=>scenario.value==='PURCHASE')
const registry=ref([]),selected=ref(''),toolName=ref(''),requires=ref([])
const available=['inventory','inbound','consumption','ledger','audit','backlog']
const identity=r=>r.tool+'@'+r.version
const custom=computed(()=>scenario.value==='DISCOVERY'&&registry.value.find(r=>r.active&&identity(r)===selected.value))
const needsStock=computed(()=>custom.value?custom.value.requires.some(x=>x!=='backlog'):scenario.value!=='TICKET_REVIEW')
const names={tickets:'工单查询',backlog:'积压分析',audit:'账实审计',planner:'任务规划',reviewer:'调查复核',procurement:'采购协作',inventory:'库存盘点',inbound:'在途核查',consumption:'领用分析',policy:'采购制度',ledger:'流水核验',risk:'风险评估',review:'采购复核',user:'发起人',flow:'单据中心'}
const states={READY:'就绪',BLOCKED:'等待依赖',PENDING:'等待中',RUNNING:'执行中',COMPLETED:'已完成',FAILED:'失败',WAITING_CONFIRMATION:'待确认',NEEDS_REVIEW:'需人工复核',CONFIRMED:'已提交',CANCELLED:'已取消'}
const stocks=computed(()=>props.resources.filter(r=>r.kind==='STOCK'))
const resource=ref(),goal=ref('核对可用库存、在途采购与领用记录，结合采购制度评估补货需求。')
const goals={DISCOVERY:'核查库存、在途、领用和工单积压',PURCHASE:goal.value,INVENTORY_AUDIT:'核对库存、预占和流水是否一致',TICKET_REVIEW:'核查当前可见的工单和积压情况'}
watch(scenario,value=>{selected.value='';goal.value=goals[value]})
function pick(){
 goal.value=custom.value?'核查'+custom.value.requires.map(t=>names[t]).join('、'):goals.DISCOVERY
}
async function loadRegistry(){
 registry.value=await read('/teams/registry')
 if(selected.value&&!custom.value){selected.value='';if(scenario.value==='DISCOVERY')pick()}
}
async function publish(){
 await post('/teams/registry',{tool:'custom_'+toolName.value,requires:requires.value})
 await loadRegistry()
 toolName.value='';requires.value=[]
}
async function disable(r){
 if(!window.confirm('停用 '+identity(r)+' 后无法再发起该版本的新任务，确认继续？'))return
 await post('/teams/registry/'+r.tool+'/'+r.version+'/disable',{})
 await loadRegistry()
}
function useVersion(r){
 act(async()=>{
  await loadRuns()
  scenario.value='DISCOVERY'
  await nextTick()
  selected.value=identity(r)
  pick()
  panel.value='team'
 })
}
const qty=ref(100),price=ref('12.50'),budget=ref('2000.00')
watch(stocks,list=>{if(!list.some(x=>x.id===resource.value))resource.value=list[0]?.id},{immediate:true})
const panel=ref(''),busy=ref(false),error=ref(''),runs=ref([]),run=ref(),focus=ref('')
const profiles=ref([]),role=ref('planner'),history=ref([]),prompt=ref('')
const profile=computed(()=>profiles.value.find(p=>p.role===role.value))
const task=computed(()=>run.value?.tasks.find(t=>t.id===focus.value)||run.value?.tasks.at(-1))
const layers=computed(()=>{
 const levels=[],depth=new Map()
 let pending=[...(run.value?.tasks||[])]
 while(pending.length){
  const ready=pending.filter(t=>t.after.every(id=>depth.has(id)))
  if(!ready.length){levels.push(pending);break}
  levels.push(ready)
  ready.forEach(t=>depth.set(t.id,levels.length))
  pending=pending.filter(t=>!depth.has(t.id))
 }
 return levels
})
const money=c=>new Intl.NumberFormat('zh-CN',{style:'currency',currency:'CNY'}).format(c/100)
const estimate=computed(()=>{
 if(!purchase.value||!Number.isInteger(qty.value)||qty.value<1||qty.value>1e9)return
 try{
  const unit=cents(price.value), total=unit*qty.value
  if(unit<=1e9&&Number.isSafeInteger(total))return {total,remaining:cents(budget.value)-total}
 }catch{ /* 不完整的输入在提交时校验 */ }
})
const completed=computed(()=>run.value?.tasks.filter(t=>t.status==='COMPLETED').length||0)
const time=ms=>new Date(ms).toLocaleString('zh-CN',{hour12:false})
function cents(s){
 if(!/^\d+(\.\d{1,2})?$/.test(s))throw Error('金额最多保留两位小数')
 const [a,b='']=s.split('.'), n=Number(a+b.padEnd(2,'0'))
 if(!Number.isSafeInteger(n)||n<1)throw Error('金额超出有效范围')
 return n
}
const read=async path=>(await api.get(base+path)).data
const post=async(path,body)=>(await api.post(base+path,body)).data
const queue=ref(),mcp=ref(),audit=ref([]),catalog=ref([]),query=ref('华东 3kg'),quote=ref('')
const services=ref([]),route=ref('carrier')
const warehouse=computed(()=>route.value==='warehouse')
const tool=ref('shipping_quote')
function switchRoute(service){
 route.value=service
 mcp.value=services.value.find(s=>s.service===service)
 query.value=warehouse.value?'CAM-01':service==='carrier'?'华东 3kg':''
 tool.value=mcp.value.tools[0]
 catalog.value=[]
 quote.value=''
}
async function refreshMcp(){
 services.value=await read('/mcp/services')
 mcp.value=services.value.find(s=>s.service===route.value)
 audit.value=await read('/mcp/audit')
 if(!mcp.value.enabled){catalog.value=[];quote.value=''}
}
async function external(action){
 quote.value=''
 if(action!=='call')catalog.value=[]
 try{
  const payload=action==='call'?{name:tool.value,arguments:{query:query.value}}:{}
  const response=await post(action==='call'?'/mcp/call':'/mcp/services/'+route.value+'/'+action,payload)
  if(action==='discover'){catalog.value=response.tools;tool.value=response.tools[0]?.name}
  if(action==='call')quote.value=response.content.map(c=>c.text).join(' ')
 }finally{await refreshMcp()}
}
let timer,epoch=0,disposed=false
function stop(){clearTimeout(timer);epoch++}
onBeforeUnmount(()=>{disposed=true;stop()})
function display(item){
 run.value=item
 runs.value=[item,...runs.value.filter(r=>r.id!==item.id)].sort((a,b)=>b.createdMs-a.createdMs).slice(0,20)
}
function poll(){
 if(disposed||panel.value!=='team'||run.value?.status!=='RUNNING')return
 const serial=epoch,id=run.value.id
 timer=setTimeout(async()=>{
  try{
   const latest=await read('/teams/'+id)
   if(serial!==epoch)return
   display(latest)
   poll()
  }catch{if(serial===epoch)error.value='更新中断，请刷新记录'}
 },1300)
}
async function act(fn){
 if(busy.value)return
 stop();busy.value=true;error.value=''
 try{await fn()}catch(e){
  const faults={429:'租户队列已满，请稍后重试。',502:'外部服务返回异常。',503:'服务暂不可用，请稍后重试。',504:'外部服务超时。'}
  error.value=faults[e.response?.status]||(e.response?.status===409?'数据已变化，请刷新后再操作':e.isAxiosError?'请求失败，请检查权限或连接后重试':e.message)
 }finally{busy.value=false;poll()}
}
async function loadRuns(){
 queue.value=await read('/teams/queue')
 runs.value=await read('/teams')
 run.value=runs.value.find(x=>x.id===run.value?.id)||runs.value[0]
 focus.value=''
}
async function loadProfiles(){
 const list=await read('/profiles')
 const versions=await read('/profiles/'+role.value)
 profiles.value=list;history.value=versions;prompt.value=profile.value?.prompt||''
}
function open(key){
 act(async()=>{
  panel.value=panel.value===key?'':key
  if(['registry','team'].includes(panel.value))await loadRegistry()
  if(panel.value==='team')await loadRuns()
  if(panel.value==='profiles')await loadProfiles()
  if(panel.value==='mcp')await refreshMcp()
 })
}
let pendingStart
async function start(){
 const body={scenario:scenario.value,goal:goal.value}
 if(custom.value)Object.assign(body,{tool:custom.value.tool,version:custom.value.version})
 if(needsStock.value)body.resourceId=resource.value
 if(purchase.value)Object.assign(body,{quantity:qty.value,unitPriceCents:cents(price.value),budgetCents:cents(budget.value)})
 if(body.unitPriceCents>1e9)throw Error('单价不能超过一千万元')
 const payload=JSON.stringify(body)
 if(pendingStart?.payload!==payload)pendingStart={payload,key:crypto.randomUUID()}
 display(await post('/teams',{...body,requestKey:pendingStart.key}))
 pendingStart=null;focus.value=''
}
async function finish(action){
 const r=run.value
 if(action==='confirm'&&!window.confirm('确认提交采购单？数量 '+r.draft.quantity+'，预计金额 '+money(r.draft.quantity*r.unitPriceCents)))return
 display(await post('/teams/'+r.id+'/'+action,{}))
}
async function save(revision){
 const expectedRevision=profile.value.revision
 if(revision===undefined)await post('/profiles/'+role.value,{prompt:prompt.value,expectedRevision})
 else if(window.confirm('将版本 '+revision+' 复制为新版本？'))await post('/profiles/'+role.value+'/rollback',{revision,expectedRevision})
 else return
 await loadProfiles()
}
</script>
<template>
<section class="team">
 <div class="row team-tools">
  <b>协作与工具</b>
  <button :aria-expanded="panel==='team'" :disabled="busy" @click="open('team')">智能体协作</button>
  <button :aria-expanded="panel==='registry'" :disabled="busy" @click="open('registry')">只读工具库</button>
  <button :aria-expanded="panel==='profiles'" :disabled="busy" @click="open('profiles')">模型与提示词</button>
  <button :aria-expanded="panel==='mcp'" :disabled="busy" @click="open('mcp')">外部工具 MCP</button>
  <small v-if="busy">正在更新…</small>
 </div>
 <p role="alert" v-if="error">{{error}}</p>
 <section v-if="panel==='mcp'&&mcp" class="registry">
  <h3>外部工具连接</h3>
  <div class="row">
   <button v-for="s in services" :key="s.service" :aria-pressed="route===s.service" :disabled="busy||route===s.service" @click="switchRoute(s.service)">{{s.service==='warehouse'?'模拟仓库':s.service==='carrier'?'承运商':s.service}}</button>
  </div>
  <p>仅发送当前查询内容，请勿填写客户信息。库存和运费均为模拟数据。</p>
  <div class="row">
   <strong>{{!mcp.configured?'未配置':!mcp.enabled?'已停用':mcp.circuitOpen?'熔断中':'已启用'}}</strong>
   <span>连续失败 {{mcp.failures}} 次</span>
   <button :disabled="busy||!mcp.configured" @click="act(()=>external(mcp.enabled?'disable':'enable'))">{{mcp.enabled?'停用连接':'启用连接'}}</button>
   <button :disabled="busy||!mcp.enabled" @click="act(()=>external('discover'))">发现工具</button>
   <button :disabled="busy" @click="act(refreshMcp)">更新状态</button>
  </div>
  <form v-if="catalog.some(t=>t.name===tool)" @submit.prevent="act(()=>external('call'))">
   <label v-if="catalog.length>1">选择工具<select v-model="tool" @change="query='';quote=''"><option v-for="t in catalog" :key="t.name" :value="t.name">{{t.name}}</option></select></label>
   <label class="wide">{{route==='carrier'||warehouse?warehouse?'商品 SKU':'区域及重量':tool}}<input v-model.trim="query" required maxlength="40" @input="quote=''" :placeholder="warehouse?'CAM-01':route==='carrier'?'华东 3kg':'查询内容'"></label>
   <button class="primary" :disabled="busy||!query">{{warehouse?'查询仓库库存':route==='carrier'?'查询运费':'执行查询'}}</button>
  </form>
  <p role="status" v-if="quote">{{quote}}</p>
  <details><summary>近期审计记录（{{audit.length}}）</summary>
   <div class="row version" v-for="a in audit" :key="a.id">{{time(a.created_ms)}} · {{a.service}} · 用户 #{{a.actor}} · {{a.operation}} · {{a.outcome}}</div>
  </details>
 </section>
 <section v-if="panel==='registry'" class="registry">
  <h3>发布组合工具</h3>
  <p>从现有查询中组合。发布同名工具会替换当前版本。流水和审计仅管理员可用。</p>
  <form @submit.prevent="act(publish)">
   <label class="wide">工具标识　custom_<input aria-label="工具标识" v-model.trim="toolName" required pattern="[a-z][a-z0-9_]{0,23}" placeholder="例如 daily_check"></label>
   <div class="row wide"><label v-for="t in available" :key="t"><input type="checkbox" :value="t" v-model="requires">{{names[t]}}</label></div>
   <button :disabled="busy||!requires.length" class="primary">发布版本</button>
  </form>
  <p v-if="!registry.length&&!busy">还没有发布工具。</p>
  <div class="row version" v-for="r in registry" :key="identity(r)">
   <b>{{identity(r)}}</b><span>{{r.requires.map(t=>names[t]).join(' · ')}}</span>
   <small>{{r.adminOnly?'仅管理员':'按当前权限查询'}}</small>
   <template v-if="r.active">
    <button :disabled="busy" @click="useVersion(r)">使用此版本</button>
    <button :disabled="busy" @click="act(()=>disable(r))">停用版本</button>
   </template>
   <small v-else>已停用</small>
  </div>
 </section>
 <template v-if="panel==='team'">
  <div class="row heading"><h3>{{scenarios[scenario]}}</h3>
   <small v-if="queue">上次刷新时本租户执行中 {{queue.running}} / {{queue.limit}} 个任务</small>
  </div>
  <label>业务场景 <select aria-label="业务场景" v-model="scenario" :disabled="busy"><option v-for="(label,id) in scenarios" :key="id" :value="id">{{label}}</option></select></label>
  <label v-if="scenario==='DISCOVERY'"> 组合工具 <select v-model="selected" :disabled="busy" @change="pick">
   <option value="">从目标识别</option>
   <option v-for="r in registry.filter(r=>r.active)" :key="identity(r)" :value="identity(r)">{{identity(r)}}</option>
  </select></label>
  <p v-if="custom">按固定版本执行 {{custom.requires.map(t=>names[t]).join('、')}}，目标说明不改变工具范围。</p>
  <small v-if="!purchase">只读分析，不生成采购单</small>
  <form @submit.prevent="act(start)">
   <label class="wide">评估目标<input required maxlength="500" v-model.trim="goal"></label>
   <label v-if="needsStock">库存物资<select required v-model="resource"><option v-for="s in stocks" :key="s.id" :value="s.id">{{s.name}} #{{s.id}}</option></select></label>
   <template v-if="purchase"><label>目标数量<input required type="number" min="1" max="1000000000" v-model.number="qty"></label>
   <label>单价（元）<input required inputmode="decimal" v-model.trim="price"></label>
   <label>预算（元）<input required inputmode="decimal" v-model.trim="budget"></label></template>
   <button class="primary" :disabled="busy||(needsStock&&!resource)||!goal">启动协作</button>
   <div v-if="estimate" class="wide row estimate" :class="{over:estimate.remaining<0}" role="status">
    <b>按目标数量估算 {{money(estimate.total)}}</b>
    {{estimate.remaining<0?'超出预算':'预算结余'}} {{money(Math.abs(estimate.remaining))}}
    <small>实际采购量以复核后的草稿为准，提交前需人工确认。</small>
   </div>
  </form>
  <p v-if="needsStock&&!stocks.length">请先在资源台账添加库存物资。</p>
  <div class="row history">
   <label>协作历史 <select :disabled="busy||!runs.length" :value="run?.id" @change="act(async()=>{focus='';display(await read('/teams/'+$event.target.value))})">
    <option v-for="r in runs" :key="r.id" :value="r.id">{{time(r.createdMs)}} · {{scenarios[r.scenario||'PURCHASE']}} · {{states[r.status]||r.status}}</option>
   </select></label>
   <button :disabled="busy" @click="act(loadRuns)">刷新记录</button>
  </div>
  <p v-if="!run&&!busy&&!error">暂无协作记录。启动后可在此跟踪每个任务的执行结果。</p>
  <article v-if="run" class="team-run" :data-status="run.status">
   <div class="row"><strong>{{states[run.status]||run.status}}</strong><span v-if="run.quantity">物资 #{{run.resourceId}} · 目标 {{run.quantity}} · 单价 {{money(run.unitPriceCents)}} · 预算 {{money(run.budgetCents)}}</span>
    <span v-else>{{scenarios[run.scenario]}} · 只读</span><small>{{run.tokens}} tokens　重规划 {{run.replans}} 次</small></div>
   <p><b v-if="run.tool">{{identity(run)}}　</b>{{run.goal}}</p>
   <div class="row progress" v-if="run.tasks.length">
    <b>执行进度</b><progress aria-label="已完成任务" :value="completed" :max="run.tasks.length"/>
    <span>{{completed}} / {{run.tasks.length}} 已完成</span><small>选择任务查看证据与决策</small>
   </div>
   <div class="board">
    <div class="graph">
     <div class="level" v-for="(level,i) in layers" :key="i">
      <small>第 {{i+1}} 层</small>
      <button v-for="n in level" :key="n.id" :aria-pressed="task?.id===n.id" @click="focus=n.id">
       <b>{{names[n.tool]||n.id}}</b> · {{states[n.status]||n.status}}
       <small>{{n.id}} {{n.after.length?'← '+n.after.join('、'):'· 起点'}}</small>
      </button>
     </div>
    </div>
    <aside v-if="task">
     <b>{{names[task.tool]||task.id}} · 第 {{task.attempt}} 次执行</b>
     <p v-if="task.error">{{task.error}}</p>
     <template v-if="task.result">
      <p>{{task.result.summary||task.result.decision}}</p>
      <small>{{task.result.mode}} · {{task.result.model||'规则'}} · 提示词 v{{task.result.promptRevision||0}} · {{task.result.tokens||0}} tokens</small>
      <p v-if="task.result.reasons?.length">{{task.result.reasons.join('、')}}</p>
      <details><summary>查看证据与决策</summary><pre>{{JSON.stringify(task.result,null,2)}}</pre></details>
     </template>
     <p v-else>等待执行结果</p>
    </aside>
   </div>
   <details open><summary>协作消息（{{run.messages.length}}）</summary>
    <div class="messages"><div v-for="m in run.messages" :key="m.seq"><small>{{time(m.createdMs)}} · {{names[m.from]||m.from}} → {{names[m.to]||m.to}} · {{m.type}}</small> {{m.text}}</div></div>
   </details>
   <p v-if="run.draft" class="draft">采购草稿 · 数量 {{run.draft.quantity}} · 预计金额 {{money(run.draft.quantity*run.unitPriceCents)}}</p>
   <div class="row">
    <button v-if="run.status==='WAITING_CONFIRMATION'&&run.draft" class="primary" :disabled="busy" @click="act(()=>finish('confirm'))">确认提交采购单</button>
    <button v-if="['RUNNING','WAITING_CONFIRMATION'].includes(run.status)" :disabled="busy" @click="act(()=>finish('cancel'))">取消协作</button>
    <span v-if="run.orderId">已提交采购单 #{{run.orderId}}</span>
   </div>
  </article>
 </template>
 <div class="profiles" v-if="panel==='profiles'&&profile">
  <h3>角色模型与提示词</h3>
  <div class="row">
   <select aria-label="模型角色" :disabled="busy" v-model="role" @change="act(loadProfiles)"><option v-for="p in profiles" :key="p.role" :value="p.role">{{names[p.role]||p.role}} · {{p.role}}</option></select>
   <span>主模型 {{profile.model||'未启用'}} · 备用 {{profile.backup||'未启用'}} · v{{profile.revision}}</span>
   <button :disabled="busy" @click="act(loadProfiles)">刷新配置</button>
  </div>
  <label>租户补充说明<textarea :disabled="busy" v-model="prompt" maxlength="800" rows="4" placeholder="仅填写业务判断要求，请勿输入密钥或敏感信息"></textarea></label>
  <div class="row"><button class="primary" :disabled="busy||prompt===profile.prompt" @click="act(()=>save())">发布新版本</button>
  <button :disabled="busy||!profile.prompt" @click="act(()=>save(0))">恢复内置提示词</button></div>
  <h4>版本历史</h4><p v-if="!history.length">当前使用内置提示词</p>
  <div v-for="v in history" :key="v.revision" class="version">
   <small>v{{v.revision}} · {{time(v.createdMs)}} · 用户 #{{v.actor}}</small><p>{{v.prompt||'内置提示词'}}</p>
   <button v-if="v.revision!==profile.revision" :disabled="busy" @click="act(()=>save(v.revision))">回滚到 v{{v.revision}}</button>
  </div>
 </div>
</section>
</template>
<style scoped>
.registry .version{padding:14px 0;border-top:1px solid #dce5ed}
.registry input[type=checkbox]{width:auto;margin-right:6px}
.registry .row label{min-width:0}

.team{background:white;border:1px solid #dce7e6;border-radius:14px;padding:clamp(12px,1.6vw,22px);margin:16px 0;color:#152f3d;overflow-wrap:anywhere}
.team-tools b,.heading h3{margin-right:auto}
.team-tools b{font-size:16px}
.team-tools button{font-size:13px;font-weight:600}
.team form{margin-top:14px}
.estimate,.draft{background:#ecf8f5;color:#09685e;padding:12px;border-radius:9px}
.over,.draft,[data-status="WAITING_CONFIRMATION"] strong,[data-status="NEEDS_REVIEW"] strong{color:#88530d;background:#fff5df}
[data-status="FAILED"] strong,[role=alert]{background:#fff0ed;color:#a23729;padding:10px;border-radius:8px}
.progress{margin:18px 0 12px}
progress{accent-color:#087f73;flex:1;min-width:74px;max-width:240px;height:10px}
.history label{min-width:0}
.team :focus-visible{outline:3px solid #44b9aa;outline-offset:2px}
.team *{box-sizing:border-box}
.row,.level{display:flex;flex-wrap:wrap;align-items:center;gap:10px}
button,input,select,textarea{font:inherit;color:#173a42;background:white;padding:9px 12px;border:1px solid #cddedc;border-radius:8px;max-width:100%;min-width:0}
button,summary{cursor:pointer}
button:disabled{opacity:.55;cursor:default}
button:hover:not(:disabled),[aria-pressed=true],[aria-expanded=true]{border-color:#23968a;background:#e6f6f2;color:#08665f}
button.primary,.team button.primary:not(:disabled):hover{background:#087f73;color:white;border-color:#087f73}
.team button.primary:not(:disabled):hover{background:#066458}
form{display:grid;grid-template-columns:minmax(0,2fr) repeat(3,minmax(0,1fr)) auto;gap:12px;align-items:end}
form label,textarea{display:grid;gap:5px;min-width:0}
.wide{grid-column:1/-1}
label,small,span{color:#516972}
small{font-size:12px}
textarea{width:100%;margin:8px 0}
.history,.profiles,.team-run,.version{margin-top:16px;border-top:1px solid #e1e9f7;padding-top:14px}
strong{background:#dff6f0;color:#106556;padding:6px 10px;border-radius:6px}
.board{display:grid;grid-template-columns:minmax(0,2fr) minmax(0,1fr);gap:14px}
.graph,aside{padding:14px;background:#f3f8f7;border-radius:12px}
aside{border:1px solid #dce7e6;background:white}
.level{padding:7px 0}
.level button{text-align:left;flex:1 1 152px;font-size:13px}
.level button small{display:block;margin-top:4px}
.messages,pre{max-height:210px;overflow:auto;font-size:13px;white-space:pre-wrap;overflow-wrap:anywhere}
.messages div{padding:8px 0;border-bottom:1px solid #e5ecf6}
summary{margin:12px 0;color:#087467}
[role=alert]{color:#b72841}
@media(max-width:1050px){form,.board{grid-template-columns:minmax(0,1fr)}.row label{min-width:0}}
@media(max-width:600px){.team-tools{display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:6px}.team-tools b{grid-column:1/-1}.team-tools button{padding:10px 4px}.history label{display:grid;gap:6px}}
</style>
