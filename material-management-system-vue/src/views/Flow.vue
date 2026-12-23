<script setup>
import {ref,computed,onMounted,onBeforeUnmount,watch} from 'vue'
import {useUserStore} from '@/stores/user'
import {useRoute} from 'vue-router'
import {ElMessage} from 'element-plus'
import api from '@/plugins/axios'
import {statuses,timestamp} from '@/plugins/assistant'
import TeamStudio from './TeamStudio.vue'
import InvestigationReport from './InvestigationReport.vue'
const account=useUserStore()
const investigating=ref(false)
const ledger=ref(), plan=ref(), goal=ref(''), budget=ref(4), planKey=ref()
watch([goal,budget],()=>planKey.value=null)
function archive(x){
 if(!window.confirm('确认撤下这份制度并停止检索？'))return
 guard(async()=>{
  await api.delete('/flow/studio/'+tenant.value.id+'/documents/'+x.id,{params:{revision:x.revision}})
  article.value={restricted:false};matches.value=null
  await load()
 })
}
function investigate(){
 guard(async()=>{
   investigating.value=true
   plan.value=null
   try{
   planKey.value ||= key()
   const {data:result}=await api.post('/flow/studio/'+tenant.value.id+'/plan',
    {goal:goal.value,maxSteps:budget.value,requestKey:planKey.value},{timeout:90000})
   plan.value=result
   planKey.value=null
   data.value.plans=await request('@plans')
   }finally{investigating.value=false}
 })
}
function inspect(resource,before){
 guard(async()=>ledger.value=await request('resources/'+resource+'/ledger'+(before?'?before='+before:'')))
}
const page=useRoute().path, studio=page==='/studio', kb=page==='/knowledge'
const tenants=ref([]), tenant=ref(), busy=ref(false), error=ref(''), name=ref('')
const admin=computed(()=>tenant.value?.role==='ADMIN')
const lead=computed(()=>admin.value||tenant.value?.role==='MANAGER')
const roles={ADMIN:'管理员',MANAGER:'主管',MEMBER:'成员'}
const types={TICKET:'服务工单',BOOKING:'空间预约',PURCHASE:'采购申请',STOCK:'物资领用'}
const state={NEEDS_REVIEW:'需人工复核',QUEUED:'排队中',RUNNING:'执行中',...statuses,PENDING:'待审批',APPROVED:'已批准',ASSIGNED:'已派单',REJECTED:'已驳回'}
const labels={APPROVE:'批准',REJECT:'驳回',ASSIGN:'派单',COMPLETE:'完成',CANCEL:'撤销'}
const tools={investigate:'多智能体调查',policy:'制度检索',availability:'资源核验',orders:'业务查询',diagnose:'问题诊断',draft:'生成草稿'}
const data=ref({}), tab=ref('documents'), q=ref(''), matches=ref(), audit=ref([])
const article=ref({}), graph=ref({nodes:[]}), versions=ref([]), workflow=ref(), current=ref()
const f=ref({}), resource=ref({}), member=ref({}), selected=ref(), decision=ref({})
const tabs=computed(()=>({documents:'业务单据',resources:'资源台账',...(lead.value?{members:'团队成员'}:{}),inbox:'通知',...(admin.value?{events:'事件投递'}:{})}))
const queue=ref('all'), titleField=ref()
const queues=computed(()=>({
 all:'全部',mine:'我发起的',...(lead.value?{review:'待我审批'}:{}),
 work:lead.value?'待派单或完成':'待我完成',done:'已完成'
}))
const search=ref(''), cursors=ref([]), result=ref(), fetching=ref(false), pageError=ref('')
let controller, timer
function invalidatePage(){
 clearTimeout(timer)
 controller?.abort()
 controller=null
 fetching.value=false
 pageError.value=''
 result.value=null
 selected.value=null
}
onBeforeUnmount(invalidatePage)
async function fetchPage(history=cursors.value){
 invalidatePage()
 cursors.value=history
 const call=controller=new AbortController()
 fetching.value=true
 const params={queue:queue.value,q:search.value.trim(),before:history.at(-1),limit:20}
 try{
  const {data:pageData}=await api.get('/flow/'+tenant.value.id+'/documents/page',{params,signal:call.signal})
  if(controller!==call)return
  if(!Array.isArray(pageData?.items)||!pageData.counts)throw new Error('单据分页响应格式错误')
  result.value=pageData
 }catch(e){
  if(controller!==call)return
  const denied=accessDenied(e)
  if(denied)error.value=denied
  else pageError.value=e.response?.data?.detail||e.response?.data?.message||'单据加载失败，请重试。'
 }finally{
  if(controller===call)fetching.value=false
 }
}
function searchDocs(delay=0){
 invalidatePage()
 cursors.value=[]
 fetching.value=true
 timer=setTimeout(()=>fetchPage(),delay)
}
const rows=computed(()=>{
 if(tab.value==='documents')return result.value?.items||[]
 const items=data.value[tab.value]||[]
 return items.filter(x=>!q.value||JSON.stringify(x).includes(q.value)||state[x.status]?.includes(q.value))
})
function showQueue(k){
 invalidatePage()
 search.value=''
 cursors.value=[]
 queue.value=k
 q.value=''
 selected.value=null
}
function nextStep(d){
 const allowed=actions(d)
 if(allowed.includes('APPROVE'))return '核对申请后批准或驳回'
 if(d.status==='PENDING')return '等待其他主管或管理员审批'
 if(d.status==='APPROVED'&&d.type==='TICKET')return lead.value?'选择同部门成员派单':'等待派单'
 if(d.type==='STOCK'&&d.overdue)return '已过期，请刷新核对预占释放情况'
 if(d.type==='STOCK'&&d.status==='APPROVED')return lead.value?'按实际发放数量分批出库':'等待主管或管理员发放'
 if(allowed.includes('COMPLETE'))return '履约后确认完成'
 if(d.status==='ASSIGNED')return '等待处理人 #'+d.assigneeId+' 完成'
 if(d.status==='APPROVED')return '等待主管或管理员确认完成'
}
const active=computed(()=>data.value.workflows?.find(x=>x.id===workflow.value))
const key=()=>Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')
watch([()=>tenant.value?.id,()=>current.value?.id,()=>current.value?.status],([team,id,status],_,cleanup)=>{
 if(!studio||!id||!['QUEUED','RUNNING'].includes(status))return
 let live=true,timer
 cleanup(()=>{live=false;clearTimeout(timer)})
 async function poll(){
  try{
   const run=await request('@runs/'+id)
   if(!live||tenant.value?.id!==team||current.value?.id!==id||current.value.status!==status)return
   Object.assign(current.value,run)
   if(['QUEUED','RUNNING'].includes(run.status))timer=setTimeout(poll,1000)
  }catch(e){if(live){current.value=null;error.value=accessDenied(e)||'无法读取执行进度，请刷新并检查成员权限'}}
 }
 timer=setTimeout(poll,500)
})
function reset(type='TICKET'){f.value={type,resourceId:null,quantity:1,slaHours:24,requestId:key()}}
function choose(w){
 workflow.value=w?.id
 graph.value=w?JSON.parse(JSON.stringify(w)):{nodes:[]}
 versions.value=[]
 reset(w?.id==='purchase'?'PURCHASE':'TICKET')
}
function add(tool){
 const nodes=graph.value.nodes
 const id='n'+key().slice(0,8)
 nodes.push({id,tool,after:nodes.length?[nodes.at(-1).id]:[]})
}
function remove(id){
 graph.value.nodes=graph.value.nodes.filter(n=>n.id!==id)
 for(const node of graph.value.nodes)node.after=node.after.filter(x=>x!==id)
}
async function guard(fn){
 if(busy.value)return
 busy.value=true;error.value=''
 try{await fn()}catch(e){
 const body=e.response?.data
 error.value=accessDenied(e)||body?.message||body?.detail||body?.error||e.message
 ElMessage.error(error.value)
 }finally{busy.value=false}
}
async function request(path,body){
 const url='/flow/'+(path==='tenants'?path:(path.startsWith('@')?'studio/':'')+tenant.value.id+'/'+path.replace(/^@/,''))
 return (await (body===undefined?api.get(url):api.post(url,body))).data
}
async function load(){
 if(!tenant.value)return
 const paths=studio?['resources','@workflows','@runs','@plans']:kb?['@documents']:Object.keys(tabs.value).filter(p=>p!=='documents')
 const team=tenant.value
 const requests=paths.map(p=>request(p))
 if(!studio&&!kb)requests.push(fetchPage())
 const results=await Promise.allSettled(requests)
 if(team!==tenant.value)return
 const failure=results.find(r=>r.reason?.response?.status===403)||results.find(r=>r.status==='rejected')
 if(failure)throw failure.reason
 data.value=Object.fromEntries(paths.map((p,i)=>[p.replace('@',''),results[i].value]))
 if(studio){
 choose(active.value||data.value.workflows[0])
 current.value=data.value.runs.find(r=>r.id===current.value?.id)||data.value.runs[0]
 }
}
function accessDenied(e){
 if(e.response?.status!==403)return
 tenants.value=[]
 clearTeam()
 return '当前操作无权限，已清空工作区。请刷新核对租户与角色。'
}
function clearTeam(){
 showQueue('all')
 tenant.value=null
 pending.value=null
 audit.value=[];decision.value={};batch.value=null;planKey.value=null
 data.value={};tab.value='documents';q.value='';matches.value=null;article.value={restricted:false}
 resource.value={kind:'STOCK',total:1};member.value={role:'MEMBER'}
 selected.value=current.value=ledger.value=plan.value=null;goal.value='';choose()
}
async function switchTeam(t){
 clearTeam()
 if(!t)return
 tenant.value=t
 sessionStorage.setItem('flowTeam',t.id)
 pending.value=JSON.parse(sessionStorage.getItem(pendingKey()))
 await load()
}
async function init(id=sessionStorage.getItem('flowTeam')){
 clearTeam()
 tenants.value=[]
 tenants.value=await request('tenants')
 await switchTeam(tenants.value.find(t=>String(t.id)===String(id))||tenants.value[0])
}
onMounted(()=>guard(()=>init()))
function removeMember(m){
 if(!admin.value||m.userId===tenant.value.userId)return
 if(!window.confirm(`确认从「${tenant.value.name}」移除 #${m.userId}（${m.org} · ${roles[m.role]}）？移除后该用户将无法访问此租户。`))return
 guard(async()=>{
  let result
  try{
   result=(await api.delete('/flow/'+tenant.value.id+'/members/'+m.userId,{params:{revision:m.revision}})).data
  }catch(e){
   if(!e.response||e.response.status>=500)throw new Error('移除结果未知，请刷新成员列表后核对。')
   throw e
  }
  data.value.members=data.value.members.filter(x=>x.userId!==m.userId)
  if(member.value.userId===m.userId)member.value={role:'MEMBER'}
  ElMessage.success(result.removed?'已移除成员':'该用户已不在团队中')
  try{await load()}catch(e){
   if(e.response?.status===403)throw e
   throw new Error('成员已移除，列表同步失败，请刷新核对。')
  }
 })
}
function save(path,body){
 guard(async()=>{
 const result=await request(path,body)
 ElMessage.success('操作成功')
 if(path==='tenants'){name.value='';return init(result.id)}
 if(path==='documents'){reset();showQueue('mine')}
 if(path==='@documents'){article.value={restricted:false};matches.value=null}
 if(path==='@workflows')workflow.value=result.id
 if(path.startsWith('@runs')){current.value=result;f.value.requestId=key()}
 selected.value=null
 await load()
 })
}
function submit(){
 if(!studio&&f.value.type==='STOCK'&&pending.value)return
 const {type,title,note,slaHours,requestId,resourceId,quantity,startAt,endAt}=f.value
 const fields=type==='TICKET'?{}:type==='BOOKING'?{resourceId,startAt,endAt}:{resourceId,quantity}
 if(studio)save('@runs?async=true',{workflowId:workflow.value,message:title,requestKey:requestId,kind:type==='AUTO'?undefined:type,...fields})
 else if(type==='STOCK')stockCommand({body:{title,type,note,slaHours,requestId,...fields}})
 else save('documents',{title,type,note,slaHours,requestId,...fields})
}
const remaining=d=>d.quantity-(d.fulfilled||0)
const batch=ref(null), pending=ref(null)
const pendingKey=()=> 'flow:stock:'+tenant.value.id+':'+tenant.value.userId+
 (tenant.value.grantRevision?':'+tenant.value.grantRevision:'')
function remember(command){
 if(command)sessionStorage.setItem(pendingKey(),JSON.stringify(command))
 else sessionStorage.removeItem(pendingKey())
 pending.value=command
}
function stockCommand(command){
 guard(async()=>{
  remember(command)
  try{
   await request(command.id?'documents/'+command.id+'/actions':'documents',command.body)
  }catch(e){
   if(e.response?.status===403){remember(null);throw e}
   if([400,404,409,422].includes(e.response?.status)){
    remember(null)
    selected.value=null
    await load()
    throw new Error((e.response.data?.message||e.response.data?.detail||'操作未生效')+'，已刷新，请核对后重新提交。')
   }
   throw e
  }
  remember(null)
  selected.value=ledger.value=null
  if(!command.id){reset();showQueue('mine')}
  ElMessage.success('领用操作已提交')
  try{await load()}catch(e){if(e.response?.status===403)throw e;throw new Error('已提交，列表同步失败，请刷新核对。')}
 })
}
function act(d,action){
 const body={...decision.value,action}
 if(d.type!=='STOCK')return save('documents/'+d.id+'/actions',body)
 if(action==='COMPLETE'){
  if(!Number.isInteger(batch.value)||batch.value<1||batch.value>remaining(d))return
  body.quantity=batch.value
  if(!window.confirm('单据 #'+d.id+' 本次发放 '+batch.value+' 件，确认扣减库存？'))return
 }
 if(action==='CANCEL'&&!window.confirm('单据 #'+d.id+' 将释放余量 '+remaining(d)+' 件，已发放部分保留。确认取消？'))return
 stockCommand({id:d.id,body})
}
function openDoc(d){
 batch.value=null
 guard(async()=>{
 audit.value=await request('documents/'+d.id+'/audit')
 selected.value=d;decision.value={requestId:key(),version:d.version}
 })
}
function actions(d){
 const a=[]
 if(d.overdue&&(d.type==='STOCK'||(d.type==='BOOKING'&&d.status==='PENDING')))return (lead.value||d.ownerId===tenant.value.userId)&&['PENDING','APPROVED'].includes(d.status)?['CANCEL']:[]
 if(d.status==='PENDING'&&lead.value&&d.ownerId!==tenant.value.userId)a.push('APPROVE','REJECT')
 if(['PENDING','APPROVED','ASSIGNED'].includes(d.status)&&(lead.value||d.ownerId===tenant.value.userId))a.push('CANCEL')
 if(d.status==='APPROVED'&&lead.value)a.push(d.type==='TICKET'?'ASSIGN':'COMPLETE')
 if(d.status==='ASSIGNED'&&lead.value)a.push('ASSIGN')
 if(d.status==='ASSIGNED'&&(lead.value||d.assigneeId===tenant.value.userId))a.push('COMPLETE')
 return a
}
function publish(){
 const {id,name,nodes,version}=graph.value
 save('@workflows',{name,nodes,...(['support','purchase','analysis'].includes(id)?{}:{id,version})})
}
</script>
<template>
<div class="flow">
<div class="bar">
<label>租户 <select :disabled="busy" :value="tenant?.id" @change="guard(()=>switchTeam(tenants[$event.target.selectedIndex]))"><option v-for="t in tenants" :value="t.id">{{t.name}}</option></select></label>
<span v-if="tenant">{{tenant.org}} · {{roles[tenant.role]}} #{{tenant.userId}}</span>
<button :disabled="busy" @click="guard(()=>init())">{{busy?'同步中…':'刷新'}}</button>
<form v-if="!tenant||page==='/flow'" @submit.prevent="save('tenants',{name})"><input placeholder="新租户名称" required v-model.trim="name"><button>创建租户</button></form>
</div>
<p v-if="!busy&&!error&&!tenant&&account.user?.id">你的用户 ID 为 {{account.user.id}}。请将此编号告知团队管理员，加入后点击刷新。负责人可直接创建租户。</p>
<p role="alert" v-if="error">{{error}}</p>
<TeamStudio v-if="studio && tenant && admin" :key="tenant.id" :tenant="tenant" :resources="data.resources||[]"/>
<fieldset v-if="tenant" :disabled="busy">
<template v-if="kb">
<section class="panel">
<form @submit.prevent="guard(async()=>matches=await request('@search?q='+encodeURIComponent(q)))"><input required v-model.trim="q" placeholder="搜索团队制度和流程"><button class="primary">检索</button><button type="button" @click="matches=null;q=''">全部文档</button></form>
<article v-for="x in matches||data.documents" :key="x.id">
<b>{{x.title}}</b> <small>{{x.source||'版本 '+x.revision}} {{x.restricted?' · 受限':''}} {{x.score!=null?'相关度 '+x.score:''}}</small>
<p>{{x.text||x.body}}</p><button v-if="admin&&!matches" @click="article={...x}">编辑</button> <button v-if="admin&&!matches" @click="archive(x)">撤下</button></article>
<p v-if="!(matches||data.documents)?.length">暂无文档</p>
</section>
<section class="panel" v-if="admin"><h3>{{article.id?'修订文档':'新建文档'}}</h3>
<form class="stack" @submit.prevent="save('@documents',article)">
<input required placeholder="标题" v-model.trim="article.title"><textarea rows="10" required placeholder="输入正文" v-model.trim="article.body"/>
<label><input type="checkbox" v-model="article.restricted"> 仅租户管理员可见</label>
<button class="primary">保存版本</button><button type="button" @click="article={restricted:false}">清空</button></form></section>
</template>
<template v-else>
<section class="panel">
<template v-if="studio">
<details class="research">
<summary>多智能体调查 · 规划、取证与复核</summary>
<form class="stack" @submit.prevent="investigate">
<textarea aria-label="调查目标" rows="2" required maxlength="500" v-model.trim="goal" placeholder="例如：结合库存、在途采购和领用制度，评估是否需要补货"/>
<label>最多执行 <input type="number" min="1" max="6" v-model.number="budget" required> 步</label>
<button class="primary" :disabled="!goal">开始调查</button>
<span role="status" v-if="investigating">正在调查并复核证据…</span>
</form>
<select v-if="data.plans?.length" aria-label="调查历史" v-model="plan"><option disabled :value="null">选择调查记录</option><option v-for="item in data.plans" :key="item.id" :value="item">{{item.goal}}</option></select>
<article v-if="plan" data-testid="plan-result">
<InvestigationReport :plan="plan"/>
</article></details>
<h3>工作流编排</h3>
<select aria-label="工作流" :value="workflow" @change="choose(data.workflows[$event.target.selectedIndex])"><option v-for="w in data.workflows" :value="w.id">{{w.name}} · v{{w.version}}</option></select>
<div class="canvas">
<div v-for="(node,i) in graph.nodes" class="node" :key="node.id">
<small>{{node.after.length?'↓ '+node.after.join(' + '):'输入'}} </small>
<div><b>{{tools[node.tool]}}</b> · {{node.id}} <button v-if="admin" @click="remove(node.id)">移除</button></div>
<details v-if="admin&&i"><summary>连接前置节点</summary><label v-for="prev in graph.nodes.slice(0,i)"><input type="checkbox" v-model="node.after" :value="prev.id">{{tools[prev.tool]}} · {{prev.id}}</label></details>
</div></div>
<template v-if="admin">
<div class="bar"><button v-for="(label,t) in tools" :key="t" :disabled="t==='investigate' && graph.nodes.some(n=>n.tool===t)" @click="add(t)">＋{{label}}</button></div>
<small>每个工作流最多添加一个调查节点。复核未通过时将跳过草稿生成。</small>
<form @submit.prevent="publish"><input required placeholder="流程名称" v-model.trim="graph.name"><button>{{['support','purchase','analysis'].includes(graph.id)?'发布副本':'发布版本'}}</button>
<button type="button" @click="choose()">新建</button>
<button type="button" v-if="graph.id&&!['support','purchase','analysis'].includes(graph.id)" @click="guard(async()=>versions=await request('@workflows/'+graph.id+'/versions'))">版本记录</button></form>
<button v-for="v in versions" :disabled="v.version===graph.version" @click="save('@workflows/'+graph.id+'/rollback',{version:v.version})">回滚至 v{{v.version}}</button>
</template>
</template>
<template v-else>
<div class="bar"><button v-for="(label,k) in tabs" :class="{primary:tab===k}" @click="tab=k;q='';selected=null">{{label}}</button></div>
<div class="detail" v-if="pending" role="status">
领用请求{{pending.id?' #'+pending.id:' · '+pending.body.title}} · {{labels[pending.body.action]||'提交申请'}} {{pending.body.quantity||''}}
<template v-if="!busy">结果未确认，请用原请求重试以核实结果。<button @click="stockCommand(pending)">重试原请求</button></template>
</div>
<template v-if="tab==='documents'">
<div class="bar">
 <b>发起申请 → 审批 → 履约</b>
 <button class="primary" @click="titleField.focus()">＋ 发起申请</button>
</div>
<div class="bar" role="group" aria-label="单据进度">
 <button v-for="(label,k) in queues" :key="k" :aria-pressed="queue===k" :class="{primary:queue===k}" @click="queue=k;searchDocs()">{{label}} {{result?.counts[k]??'…'}}</button>
</div>
<form class="doc-search" @submit.prevent="searchDocs()">
 <input type="search" aria-label="搜索单据" maxlength="80" v-model="search" @input="searchDocs(300)" placeholder="标题、编号、状态或类型">
 <button>搜索</button>
 <button type="button" v-if="search" @click="search='';searchDocs()">清空</button>
</form>
<p role="status" v-if="fetching">正在查询单据…</p>
<p role="alert" v-else-if="pageError">{{pageError}} <button @click="fetchPage()">重试查询</button></p>
<div class="bar" v-else-if="result" aria-label="单据分页">
 <button :disabled="!cursors.length" @click="fetchPage(cursors.slice(0,-1))">上一页</button>
 <span aria-live="polite">第 {{cursors.length+1}} 页 · 共 {{result.counts[queue]}} 条</span>
 <button :disabled="!result.nextBefore" @click="fetchPage([...cursors,result.nextBefore])">下一页</button>
</div>
</template>
<p v-if="tab==='members'">{{admin?'全租户':'本部门'}} · 共 {{data.members?.length||0}} 人</p>
<input v-if="tab!=='documents'" v-model.trim="q" :placeholder="tab==='members'?'筛选用户 ID 或部门':'筛选标题、编号或状态'">
<p v-if="!rows.length&&!busy&&!error&&(tab!=='documents'||result)">{{tab==='documents'&&!search&&!result?.counts.all?'还没有单据，填写标题即可发起第一张服务工单。':tab==='documents'&&!search&&['review','work'].includes(queue)?'当前没有待处理的单据':'暂无匹配记录'}}</p>
<article v-for="d in rows" :key="d.id||d.userId||d.eventId">
<template v-if="tab==='documents'">
<div class="bar"><small>#{{d.id}} · {{types[d.type]}}</small><b>{{d.title}}</b><em>{{state[d.status]}}</em><button @click="openDoc(d)">处理与记录</button></div>
<div v-if="d.type==='STOCK'" class="stock">
 <b>{{data.resources?.find(r=>r.id===d.resourceId)?.name||'资源 #'+d.resourceId}}</b>
 <span>已发放 {{d.fulfilled||0}} / {{d.quantity}}</span>
 <span v-if="remaining(d)">{{['CANCELLED','REJECTED'].includes(d.status)?'已释放':'预占'}} {{remaining(d)}}</span>
</div>
<strong v-if="nextStep(d)" class="next-step">{{nextStep(d)}}</strong>
<p>{{d.org}} · 发起人 #{{d.ownerId}} · {{d.overdue?'已超时':'截止'}} {{timestamp(d.dueAt)}}</p>
<div v-if="selected?.id===d.id" class="detail">
<p>{{d.note}} {{d.resourceId?'资源 #'+d.resourceId:''}} {{d.quantity?'× '+d.quantity:''}} {{d.assigneeId?'处理人 #'+d.assigneeId:''}}</p>
<p v-if="d.startAt">{{timestamp(d.startAt)}} — {{timestamp(d.endAt)}}</p>
<p v-for="a in audit">{{timestamp(a.createdAt)}} · #{{a.actorId}} {{d.type==='STOCK'&&a.action==='COMPLETE'?'发放':labels[a.action]||a.action}} {{a.delta?'库存变动 '+a.delta:''}} {{a.note}}</p>
<div v-if="actions(d).length&&!(d.type==='STOCK'&&pending)" class="bar">
<label v-if="d.type==='STOCK'&&actions(d).includes('COMPLETE')">本次发放
<input type="number" min="1" :max="remaining(d)" step="1" v-model.number="batch" :placeholder="'最多 '+remaining(d)+' 件'">
</label>
<input placeholder="处理意见" v-model="decision.note">
<select v-if="actions(d).includes('ASSIGN')" aria-label="处理人" v-model="decision.assigneeId">
 <option disabled :value="undefined">选择同部门处理人</option>
 <option v-for="m in data.members?.filter(m=>m.org===d.org)" :key="m.userId" :value="m.userId">#{{m.userId}} · {{roles[m.role]}}</option>
</select>
<button v-for="action in actions(d)" :key="action"
 :disabled="action==='ASSIGN'&&!decision.assigneeId||d.type==='STOCK'&&action==='COMPLETE'&&(!Number.isInteger(batch)||batch<1||batch>remaining(d))"
 @click="act(d,action)">{{d.type==='STOCK'&&action==='COMPLETE'?'确认发放':d.type==='STOCK'&&action==='CANCEL'?'取消余量':labels[action]}}</button>
</div></div></template>
<template v-if="tab==='resources'">#{{d.id}} · {{d.name}} · {{d.kind==='ROOM'?'空间':'库存'}} · 总量 {{d.total}} / 预留 {{d.reserved}}
<button v-if="admin&&d.kind==='STOCK'" @click="inspect(d.id)">库存对账</button>
<div v-if="ledger?.balance.id===d.id">
<p>期初 {{ledger.balance.opening}} · 账面 {{ledger.balance.expected}} · 实存 {{ledger.balance.total}} · 单据冻结 {{ledger.balance.expectedReserved}}</p>
<b>{{ledger.balance.total===ledger.balance.expected&&ledger.balance.reserved===ledger.balance.expectedReserved?'账实一致':'存在差异，请核查流水'}}</b>
<p v-for="e in ledger.entries">流水 #{{e.id}} · 单据 #{{e.documentId}} · 版本 {{e.version}}　{{e.delta>0?'+':''}}{{e.delta}}　{{e.postedAt}}</p>
<button v-if="ledger.entries.length===50" @click="inspect(d.id,ledger.entries.at(-1).id)">更早流水</button>
</div></template>
<div class="bar" v-if="tab==='members'">
 <b>#{{d.userId}}</b><span>{{d.org}} · {{roles[d.role]}}</span>
 <small v-if="d.userId===tenant.userId">本人</small>
 <button v-else-if="admin" @click="removeMember(d)">移除成员 #{{d.userId}}</button>
</div>
<template v-if="tab==='inbox'">{{timestamp(d.createdAt)}} · #{{d.documentId}} {{d.title}} · {{labels[d.action]||d.action}}</template><template v-if="tab==='events'">事件 #{{d.id}} · 单据 #{{d.documentId}} · {{d.status}} · 尝试 {{d.attempts}} 次 <button v-if="admin&&d.status==='FAILED'" @click="save('events/'+d.id+'/retry',{})">重试</button></template>
</article>
</template>
</section><section class="panel" v-if="tab==='documents'">
<h3>{{studio?'运行已发布版本':'发起业务'}}</h3>
<form class="stack" @submit.prevent="submit">
<textarea ref="titleField" required rows="3" v-model.trim="f.title" :placeholder="studio?'描述需要处理的问题':'单据标题'"/>
<template v-if="workflow!=='analysis'">
<select v-model="f.type" aria-label="业务类型" @change="f.resourceId=null"><option v-for="(label,t) in types" :value="t">{{label}}</option></select>
<template v-if="!['AUTO','TICKET'].includes(f.type)">
<select required v-model="f.resourceId" aria-label="选择资源"><option disabled :value="null">选择资源</option><option v-for="r in data.resources?.filter(r=>r.kind===(f.type==='BOOKING'?'ROOM':'STOCK'))" :value="r.id">{{r.name}} #{{r.id}}</option></select>
<template v-if="f.type==='BOOKING'"><label>开始 <input required type="datetime-local" v-model="f.startAt"></label><label>结束 <input required type="datetime-local" :min="f.startAt" v-model="f.endAt"></label></template>
<label v-else>数量 <input required min="1" type="number" v-model.number="f.quantity"></label>
</template></template>
<template v-if="!studio"><label v-if="f.type==='TICKET'">处理时限（小时） <input type="number" min="1" required v-model.number="f.slaHours"></label>
<textarea placeholder="补充说明" v-model="f.note"/></template>
<button class="primary" :disabled="studio&&!active||!studio&&f.type==='STOCK'&&!!pending">{{studio?'运行工作流':'提交审批'}}</button></form>
<template v-if="studio">
<h3>运行记录</h3>
<select v-if="data.runs?.length" v-model="current" aria-label="运行记录"><option v-for="r in data.runs" :value="r">{{state[r.status]}} · {{r.message}}</option></select>
<article v-if="current">
<b>{{current.workflowId}} · v{{current.version}} · {{state[current.status]}}</b>
<p v-if="current.worker">执行节点 {{current.worker}} · 第 {{current.attempt}} 次领取</p>
<p v-if="current.lastFailure" role="status">第 {{current.lastFailure.attempt}} 次执行 · {{current.lastFailure.message}}（{{current.lastFailure.code}}）</p>
<button v-if="['QUEUED','RUNNING'].includes(current.status)" @click="save('@runs/'+current.id+'/cancel',{})">停止运行</button>
<p v-if="current.error" role="alert">{{current.error}}</p>
<p v-if="current.model">{{current.model}} · {{current.mode}}</p><p v-for="step in current.steps">{{step.wave?'第 '+step.wave+' 批 · ':''}}{{tools[step.tool]}} · {{step.result}} · {{step.durationMs}} ms</p>
<p role="status" v-if="current.status==='NEEDS_REVIEW'">已跳过草稿生成。请核对证据，补充问题后重新运行。</p>
<InvestigationReport v-if="current.investigation" :key="current.id" :plan="current.investigation"/>
<template v-if="current.draft"><h4>单据草稿</h4><p v-for="(v,k) in current.draft">{{k}}　{{v}}</p></template>
<div class="bar" v-if="current.status==='WAITING_CONFIRMATION'">
<button class="primary" @click="save('@runs/'+current.id+'/confirm',{})">确认创建单据</button><button @click="save('@runs/'+current.id+'/cancel',{})">取消</button></div>
<router-link v-if="current.orderId" to="/flow">查看业务单据 #{{current.orderId}} →</router-link>
</article><p v-else>运行后可在这里查看各步骤结果，确认草稿后才会提交单据。</p>
</template></section>
<section class="panel" v-if="lead&&tab==='resources'"><h3>新增资源</h3><form class="stack" @submit.prevent="save('resources',resource)"><input required placeholder="资源名称" v-model.trim="resource.name"><select aria-label="资源类型" v-model="resource.kind"><option value="STOCK">库存</option><option value="ROOM">空间</option></select><label>总量 <input required type="number" min="1" v-model.number="resource.total"></label><button class="primary">添加资源</button></form></section>
<section class="panel" v-if="admin&&tab==='members'"><h3>配置成员</h3><form class="stack" @submit.prevent="save('members',member)"><input required type="number" min="1" placeholder="用户 ID" v-model.number="member.userId"><input required placeholder="部门" v-model.trim="member.org"><select aria-label="团队角色" v-model="member.role"><option v-for="(label,r) in roles" :value="r">{{label}}</option></select><button class="primary">保存成员</button></form></section>
</template></fieldset></div>
</template>
<style scoped>
.research{border-bottom:1px solid #d8e2ee;padding:0 0 16px;margin-bottom:18px}
.research summary{color:#2156ac;cursor:pointer;font-weight:600}
.research form{margin:16px 0}
.research li{border-left:2px solid #b4ceff;padding-left:12px;margin-bottom:10px}
.research select{max-width:100%}
.flow{overflow-wrap:anywhere;line-height:1.6}
.stock{display:flex;flex-wrap:wrap;gap:4px 14px;background:#f4f7fc;padding:8px 12px;border-radius:8px;margin-top:10px}
.stock b{margin-right:auto}
.next-step{display:block;color:#2156ac;margin-top:8px;font-size:14px}
fieldset{display:grid;grid-template-columns:minmax(0,1.6fr) minmax(310px,1fr);gap:20px;align-items:start;padding:0;border:0;min-width:0;margin:0}
.bar,form{display:flex;align-items:center;flex-wrap:wrap;gap:10px}
.flow>.bar{margin-bottom:20px}
.bar form,.bar button:last-child{margin-left:auto}
.stack{display:grid;grid-template-columns:minmax(0,1fr)}
input,button,select,textarea{font:inherit;max-width:100%;min-width:0;padding:8px 12px;border:1px solid #d6dfef;border-radius:8px;color:#243857;background:white;box-sizing:border-box}
button,summary,select{cursor:pointer}
button{color:#2859cb}
button:hover,.primary{background:#265ee8;color:white;border-color:#265ee8}
button:disabled{opacity:.55;cursor:default}
article{border-top:1px solid #edf0f6;margin-top:16px;padding-top:16px}
h3:first-child{margin-top:0}
p,small,span,label{color:#586983;white-space:pre-line}
em{font-style:normal;background:#ddf6ef;color:#147663;padding:3px 10px;border-radius:8px}
[role=alert]{color:#bc364c}
.canvas,.detail{padding:14px;margin:14px 0;border-radius:10px;background:#f4f7fc}
.canvas{background-image:radial-gradient(#cedbf2 1px,transparent 1px);background-size:14px 14px}
.node{background:white;margin:auto;padding:10px 14px;border:1px solid #d5e2fc;border-left:4px solid #3268ed;border-radius:10px;max-width:340px}
.node+.node{margin-top:16px}
.node button{padding:2px 8px}
.node label{display:block}
.doc-search{margin-bottom:14px}.doc-search input{flex:1 1 170px}
.panel>.bar{margin-bottom:14px}
@media(max-width:980px){fieldset{grid-template-columns:minmax(0,1fr)}.bar form,.bar button:last-child{margin-left:0}}
</style>
