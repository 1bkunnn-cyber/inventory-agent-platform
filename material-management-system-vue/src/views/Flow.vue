<script setup>
import {defineAsyncComponent} from 'vue'
const WorkflowMap=defineAsyncComponent(()=>import('./WorkflowMap.vue'))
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
const stockItems=computed(()=>(data.value.resources||[]).filter(r=>r.kind==='STOCK'))
const countRows=ref([]), countForm=ref({}), countMode=ref('blind'), countNotice=ref(''), countReady=ref(false)
const countStates={OPEN:'待录数',PENDING:'待复核',STALE:'需重新盘点',APPROVED:'已通过',REJECTED:'已驳回'}
const myOpen=computed(()=>countRows.value.filter(c=>c.counterId===tenant.value?.userId&&c.status==='OPEN'))
const countName=id=>stockItems.value.find(r=>r.id===id)?.name||'物资 #'+id
function resetCounts(){
 countRows.value=[];countForm.value={};countMode.value='blind';countNotice.value='';countReady.value=false
}
async function fetchCounts(){
 const team=tenant.value
 countReady.value=false
 const rows=await request('counts')
 if(team!==tenant.value)return
 countRows.value=rows
 countReady.value=true
}
function enterCounts(){
 tab.value='counts';selected.value=null;q.value=''
 guard(fetchCounts)
}
function resumeCount(c){
 countForm.value={id:c.id,resourceId:c.resourceId,note:''}
 countMode.value='blind'
 countNotice.value=''
}
function beginCount(){
 const f=countForm.value
 guard(async()=>{
  f.requestId ||= key()
  const c=await request('resources/'+f.resourceId+'/counts',{requestId:f.requestId})
  if(c.status==='OPEN')resumeCount(c)
  else {countForm.value={};countMode.value='history';countNotice.value='该盘点已处理，请核对记录。'}
  await fetchCounts()
 })
}
function decideCount(c,action){
 const submit=action==='SUBMIT'
 if(!submit&&!window.confirm('确认'+(action==='APPROVE'?'通过':'驳回')+'盘点 #'+c.id+'（'+countName(c.resourceId)+'）？'+(action==='APPROVE'?'通过将按差异调整库存。':'')))return
 guard(async()=>{
  let result
  try{
   result=await request('counts/'+c.id,submit?{action,counted:c.counted,note:c.note}:{action})
  }catch(e){
   if(e.response?.status===409){
    await fetchCounts()
    if(submit&&!myOpen.value.some(row=>row.id===c.id)){countForm.value={};countMode.value='history'}
   }
   throw e
  }
  countForm.value={};countMode.value='history'
  countNotice.value=result.status==='STALE'?'盘点期间库存已变化，本次未调账。请重新盲盘。':
   '盘点 #'+c.id+' · '+countStates[result.status]
  ledger.value=null
  await fetchCounts()
  if(result.status==='APPROVED'||result.status==='STALE')await load()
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
 if(nodes.length>=12)return ElMessage.warning('每个流程最多 12 个节点')
 const draft=nodes.find(n=>n.tool==='draft')
 if(draft){
  if(tool==='draft')return ElMessage.warning('只能有一个草稿节点')
  nodes.splice(nodes.indexOf(draft),0,{id,tool,after:[...draft.after]})
  draft.after=[id]
 }else nodes.push({id,tool,after:nodes.length?[nodes.at(-1).id]:[]})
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
 resetCounts()
 showQueue('all')
 tenant.value=null
 pending.value=null
 receipt.value=null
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
const batch=ref(null), pending=ref(null), receipt=ref(null)
function lookupReceipt(){
 guard(async()=>{
  const cmd=pending.value
  const result=await request('commands/receipt'+(cmd.id?'?documentId='+cmd.id:''),cmd.body)
  if(cmd!==pending.value)return
  receipt.value=result
  if(result.status!=='COMMITTED')return
  remember(null)
  selected.value=ledger.value=null
  if(!cmd.id){reset();showQueue('mine')}
  await load()
 })
}
const pendingKey=()=> 'flow:stock:'+tenant.value.id+':'+tenant.value.userId+
 (tenant.value.grantRevision?':'+tenant.value.grantRevision:'')
function remember(command){
 if(command)sessionStorage.setItem(pendingKey(),JSON.stringify(command))
 else sessionStorage.removeItem(pendingKey())
 pending.value=command
}
function stockCommand(command){
 guard(async()=>{
  receipt.value=null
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
function rewire(id,after){
 if(admin.value) graph.value.nodes.find(n=>n.id===id).after=after
}
const graphError=computed(()=>{
 const nodes=graph.value.nodes
 if(!nodes.length||nodes.length>12)return '流程需有 1 到 12 个节点'
 const drafts=nodes.filter(n=>n.tool==='draft')
 if(drafts.length>1)return '只能有一个草稿节点'
 if(drafts.length&&(!drafts[0].after.length||nodes.some(n=>n.after.includes(drafts[0].id))))return '草稿必须有前置依赖且位于终点'
 const done=new Set()
 for(let i=0;i<nodes.length;i++){
  const next=nodes.find(n=>!done.has(n.id)&&n.after.every(id=>done.has(id)))
  if(!next)return '依赖形成循环或节点缺失'
  done.add(next.id)
 }
 return ''
})
function publish(){
 if(graphError.value)return
 const {id,name,nodes,version}=graph.value
 save('@workflows',{name,nodes,...(['support','purchase','analysis'].includes(id)?{}:{id,version})})
}
</script>
<template>
<div class="flow">
<div class="bar team-strip">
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
<h3>{{matches?'检索结果':'制度与流程'}} · {{(matches||data.documents||[]).length}} 篇</h3>
<form @submit.prevent="guard(async()=>matches=await request('@search?q='+encodeURIComponent(q)))"><input required v-model.trim="q" placeholder="搜索团队制度和流程"><button class="primary">检索</button><button type="button" @click="matches=null;q=''">全部文档</button></form>
<article v-for="x in matches||data.documents" :key="x.id">
<b>{{x.title}}</b> <small>{{x.source||'版本 '+x.revision}} {{x.restricted?' · 受限':''}} {{x.score!=null?'相关度 '+x.score:''}}</small>
<p>{{x.text||x.body}}</p><button v-if="admin&&!matches" @click="article={...x}">编辑</button> <button v-if="admin&&!matches" @click="archive(x)">撤下</button></article>
<p v-if="!(matches||data.documents)?.length">{{matches?'没有匹配的文档，请缩短关键词或查看全部文档。':'暂无文档'}}</p>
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
<p class="guide">{{admin?'选择版本后编辑节点。发布前请检查工具和审批步骤。':'选择已发布的流程，查看每一步需要的工具。'}}</p>
<select aria-label="工作流" :value="workflow" @change="choose(data.workflows[$event.target.selectedIndex])"><option v-for="w in data.workflows" :value="w.id">{{w.name}} · v{{w.version}}</option></select>
<WorkflowMap v-if="graph.nodes.length" :items="graph.nodes" :labels="tools" :editable="admin" @change="rewire"/>
<p v-if="graphError" role="alert">{{graphError}}</p>
<details><summary>节点与依赖列表</summary><div class="canvas">
<div v-for="(node,i) in graph.nodes" class="node" :key="node.id">
<small>{{node.after.length?'↓ '+node.after.join(' + '):'输入'}} </small>
<div><b>{{tools[node.tool]}}</b> · {{node.id}} <button v-if="admin" @click="remove(node.id)">移除</button></div>
<details v-if="admin"><summary>连接前置节点</summary><label v-for="prev in graph.nodes.filter(p=>p.id!==node.id)"><input type="checkbox" v-model="node.after" :value="prev.id">{{tools[prev.tool]}} · {{prev.id}}</label></details>
</div></div></details>
<template v-if="admin">
<div class="bar"><button v-for="(label,t) in tools" :key="t" :disabled="t==='investigate' && graph.nodes.some(n=>n.tool===t)" @click="add(t)">＋{{label}}</button></div>
<small>每个工作流最多添加一个调查节点。复核未通过时将跳过草稿生成。</small>
<form @submit.prevent="publish"><input required placeholder="流程名称" v-model.trim="graph.name"><button :disabled="!!graphError">{{['support','purchase','analysis'].includes(graph.id)?'发布副本':'发布版本'}}</button>
<button type="button" @click="choose()">新建</button>
<button type="button" v-if="graph.id&&!['support','purchase','analysis'].includes(graph.id)" @click="guard(async()=>versions=await request('@workflows/'+graph.id+'/versions'))">版本记录</button></form>
<button v-for="v in versions" :disabled="v.version===graph.version" @click="save('@workflows/'+graph.id+'/rollback',{version:v.version})">回滚至 v{{v.version}}</button>
</template>
</template>
<template v-else>
<div class="bar page-tabs"><button v-for="(label,k) in tabs" :key="k" :aria-pressed="tab===k" @click="tab=k;q='';selected=null">{{label}}</button>
<button v-if="lead" :aria-pressed="tab==='counts'" @click="enterCounts">实物盘点</button></div>
<section v-if="lead&&tab==='counts'" aria-label="实物盘点">
<div class="bar">
 <button :aria-pressed="countMode==='blind'" @click="countMode='blind'">盲盘录数</button>
 <button :disabled="!!countForm.id" :aria-pressed="countMode==='history'" @click="countMode='history'">复核与历史</button>
 <button @click="guard(fetchCounts)">刷新盘点</button>
</div>
<p role="status" v-if="countNotice">{{countNotice}}</p>
<template v-if="countReady&&countMode==='blind'">
 <h3>现场盲盘</h3>
 <div class="stages"><span :aria-current="!countForm.id?'step':null">01 选择物资</span><span :aria-current="countForm.id?'step':null">02 清点录数</span><span>03 等待复核</span></div>
 <p>先开始盘点，再清点货架上的全部实物，包含已预留但未发出的物资。此处不显示系统数量。</p>
 <form v-if="!countForm.id" class="stack" @submit.prevent="beginCount">
  <select required aria-label="盘点物资" v-model="countForm.resourceId" @change="countForm.requestId=null">
   <option disabled :value="undefined">选择库存物资</option>
   <option v-for="r in stockItems" :key="r.id" :value="r.id">#{{r.id}} · {{r.name}}</option>
  </select>
  <button class="primary" :disabled="!countForm.resourceId||myOpen.some(c=>c.resourceId===countForm.resourceId)">开始盘点</button>
  <button type="button" v-for="c in myOpen" :key="c.id" @click="resumeCount(c)">继续盘点 #{{c.id}} · {{countName(c.resourceId)}}</button>
 </form>
 <form v-else class="stack" @submit.prevent="decideCount(countForm,'SUBMIT')">
  <b>盘点 #{{countForm.id}} · {{countName(countForm.resourceId)}}</b>
  <label>实盘数量 <input required type="number" aria-label="实盘数量" inputmode="numeric" min="0" max="1000000000" step="1" v-model.number="countForm.counted"></label>
  <textarea required maxlength="300" aria-label="盘点说明" placeholder="记录库位、清点依据及异常" v-model.trim="countForm.note"></textarea>
  <div class="bar">
   <button class="primary" :disabled="!Number.isInteger(countForm.counted)||countForm.counted<0||!countForm.note">提交复核</button>
   <button type="button" @click="countForm={}">稍后重录</button>
  </div>
 </form>
</template>
<template v-else-if="countReady">
 <p>{{admin?'全部盘点，须由另一位管理员复核':'仅本人记录'}} · 最近 100 条</p>
 <p v-if="!countRows.length">暂无盘点记录</p>
 <article v-for="c in countRows" :key="c.id">
  <div class="bar"><b>#{{c.id}} · {{countName(c.resourceId)}}</b><em>{{countStates[c.status]}}</em></div>
  <small>盘点人 #{{c.counterId}} · {{timestamp(c.createdAt)}} <template v-if="c.reviewerId"> · 复核人 #{{c.reviewerId}}</template></small>
  <div class="stock" v-if="c.counted!=null&&c.bookTotal!=null">
   <span>账面 {{c.bookTotal}} · 已预留 {{c.bookReserved}}</span><span>实盘 {{c.counted}}</span>
   <b :class="{variance:c.counted!==c.bookTotal}">差异 {{c.counted>c.bookTotal?'+':''}}{{c.counted-c.bookTotal}}</b>
  </div>
  <p v-if="c.note">{{c.note}}</p>
  <template v-if="c.status==='PENDING'">
   <div class="bar" v-if="admin&&c.counterId!==tenant.userId">
    <button class="primary" @click="decideCount(c,'APPROVE')">通过并核账</button>
    <button @click="decideCount(c,'REJECT')">驳回盘点</button>
   </div>
   <small v-else>等待其他管理员复核</small>
  </template>
 </article>
</template>
</section>
<template v-else>
<div class="detail" v-if="pending" role="status">
领用请求{{pending.id?' #'+pending.id:' · '+pending.body.title}} · {{labels[pending.body.action]||'提交申请'}} {{pending.body.quantity||''}}
<template v-if="!busy">{{receipt?.status==='UNKNOWN'?'暂未查到提交记录，可能仍在处理。':'结果未确认。'}}请先查回执，切勿重复交货。
<button class="primary" @click="lookupReceipt">只查回执</button><button @click="stockCommand(pending)">重试原请求</button></template>
</div>
<p role="status" v-if="receipt?.status==='COMMITTED'">已核实提交 · 单据 #{{receipt.documentId}} · {{labels[receipt.action]||'提交申请'}} · 提交时版本 {{receipt.version}} · 审计 #{{receipt.auditId}}。本次查询未重复执行。</p>
<template v-if="tab==='documents'">
<div class="bar">
 <b>发起申请 → 审批 → 履约</b>
 <button class="primary" @click="titleField.focus()">＋ 发起申请</button>
</div>
<div class="bar queues" role="group" aria-label="单据进度">
 <button v-for="(label,k) in queues" :key="k" :aria-pressed="queue===k" @click="queue=k;searchDocs()">{{label}} <strong>{{result?.counts[k]??'…'}}</strong></button>
</div>
<form class="doc-search" @submit.prevent="searchDocs()">
 <input type="search" aria-label="搜索单据" maxlength="80" v-model="search" @input="searchDocs(300)" placeholder="标题、编号、状态或类型">
 <button>搜索</button>
 <button type="button" v-if="search" @click="search='';searchDocs()">清空</button>
</form>
<p role="status" v-if="fetching">正在查询单据…</p>
<p role="alert" v-else-if="pageError">{{pageError}} <button @click="fetchPage()">重试查询</button></p>
<div class="bar pagination" v-else-if="result" aria-label="单据分页">
 <button :disabled="!cursors.length" @click="fetchPage(cursors.slice(0,-1))">上一页</button>
 <span aria-live="polite">第 {{cursors.length+1}} 页 · 共 {{result.counts[queue]}} 条</span>
 <button :disabled="!result.nextBefore" @click="fetchPage([...cursors,result.nextBefore])">下一页</button>
</div>
</template>
<p v-if="tab==='members'">{{admin?'全租户':'本部门'}} · 共 {{data.members?.length||0}} 人</p>
<input v-if="tab!=='documents'" v-model.trim="q" :placeholder="tab==='members'?'筛选用户 ID 或部门':'筛选标题、编号或状态'">
<p v-if="!rows.length&&!busy&&!error&&(tab!=='documents'||result)">{{tab==='documents'&&!search&&!result?.counts.all?'还没有单据，填写标题即可发起第一张服务工单。':tab==='documents'&&!search&&['review','work'].includes(queue)?'当前没有待处理的单据':'暂无匹配记录'}}</p>
<article v-for="d in rows" :key="d.id||d.userId||d.eventId" :class="{document:tab==='documents'}">
<template v-if="tab==='documents'">
<div class="bar"><small>#{{d.id}} · {{types[d.type]}}</small><b>{{d.title}}</b><em>{{state[d.status]}}</em><button @click="openDoc(d)">处理与记录</button></div>
<div v-if="d.type==='STOCK'" class="stock">
 <b>{{data.resources?.find(r=>r.id===d.resourceId)?.name||'资源 #'+d.resourceId}}</b>
 <span>已发放 {{d.fulfilled||0}} / {{d.quantity}}</span>
 <progress v-if="d.quantity>0" aria-label="发放进度" :value="d.fulfilled||0" :max="d.quantity"/>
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
<p>期初 {{ledger.balance.opening}} · 流水推算 {{ledger.balance.expected}} · 系统结存 {{ledger.balance.total}} · 单据冻结 {{ledger.balance.expectedReserved}}</p>
<b>{{ledger.balance.total===ledger.balance.expected&&ledger.balance.reserved===ledger.balance.expectedReserved?'系统账与流水一致，未核验货架实物':'存在差异，请核查流水'}}</b>
<p v-for="a in ledger.adjustments" :key="a.id">调账 #{{a.id}} · 盘点 #{{a.countId}} · {{a.delta>0?'+':''}}{{a.delta}} · {{a.postedAt}}</p>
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
</template></section><section class="panel" v-if="tab==='documents'">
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
<div v-if="current" class="run-status"><span>运行 #{{current.id}}</span><b>{{state[current.status]||current.status}}</b></div>
<select v-if="data.runs?.length" v-model="current" aria-label="运行记录"><option v-for="r in data.runs" :value="r">{{state[r.status]}} · {{r.message}}</option></select>
<article v-if="current">
<b>{{current.workflowId}} · v{{current.version}} · {{state[current.status]}}</b>
<p v-if="current.worker">执行节点 {{current.worker}} · 第 {{current.attempt}} 次领取</p>
<p v-if="current.lastFailure" role="status">第 {{current.lastFailure.attempt}} 次执行 · {{current.lastFailure.message}}（{{current.lastFailure.code}}）</p>
<button v-if="['QUEUED','RUNNING'].includes(current.status)" @click="save('@runs/'+current.id+'/cancel',{})">停止运行</button>
<p v-if="current.error" role="alert">{{current.error}}</p>
<p v-if="current.model">{{current.model}} · {{current.mode}}</p><p class="run-step" v-for="step in current.steps"><b>{{step.wave?'第 '+step.wave+' 批 · ':''}}{{tools[step.tool]}}</b> · {{step.result}} · <small>{{step.durationMs}} ms</small></p>
<p role="status" v-if="current.status==='NEEDS_REVIEW'">已跳过草稿生成。请核对证据，补充问题后重新运行。</p>
<InvestigationReport v-if="current.investigation" :key="current.id" :plan="current.investigation"/>
<template v-if="current.draft"><h4>单据草稿</h4><p v-for="(v,k) in current.draft">{{k}}　{{v}}</p></template>
<div class="bar" v-if="current.status==='WAITING_CONFIRMATION'">
<button class="primary" @click="save('@runs/'+current.id+'/confirm',{})">确认创建单据</button><button @click="save('@runs/'+current.id+'/cancel',{})">取消</button></div>
<router-link v-if="current.orderId" to="/flow">查看业务单据 #{{current.orderId}} →</router-link>
</article><p v-else class="guide">运行后可在这里查看各步骤结果，确认草稿后才会提交单据。</p>
</template></section>
<section class="panel" v-if="lead&&tab==='resources'"><h3>新增资源</h3><form class="stack" @submit.prevent="save('resources',resource)"><input required placeholder="资源名称" v-model.trim="resource.name"><select aria-label="资源类型" v-model="resource.kind"><option value="STOCK">库存</option><option value="ROOM">空间</option></select><label>总量 <input required type="number" min="1" v-model.number="resource.total"></label><button class="primary">添加资源</button></form></section>
<section class="panel" v-if="admin&&tab==='members'"><h3>配置成员</h3><form class="stack" @submit.prevent="save('members',member)"><input required type="number" min="1" placeholder="用户 ID" v-model.number="member.userId"><input required placeholder="部门" v-model.trim="member.org"><select aria-label="团队角色" v-model="member.role"><option v-for="(label,r) in roles" :value="r">{{label}}</option></select><button class="primary">保存成员</button></form></section>
</template></fieldset></div>
</template>
<style scoped>
.guide{font-size:13px;color:#516b7c;line-height:1.65}
.run-status{display:flex;gap:8px;flex-wrap:wrap;justify-content:space-between;background:#edf7f6;color:#155956;padding:12px;border-radius:10px;margin-bottom:12px;font-size:13px}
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
button{color:#087f73}
button:hover,.primary,button[aria-pressed=true]{background:#087f73;color:white;border-color:#087f73}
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
fieldset>.panel:only-child{grid-column:1/-1}
fieldset>.panel{min-width:0}
.team-strip{padding:14px 18px;background:white;border:1px solid #dae6e4;border-radius:14px}
.team-strip label{font-weight:600}
.team-strip span{font-size:14px}
.team-strip form{min-width:0}
.team-strip input{flex:1 1 120px;width:150px}
button:focus-visible,input:focus-visible,textarea:focus-visible,select:focus-visible{outline:3px solid #69c6b9;outline-offset:2px}
.bar.page-tabs{gap:4px;border-bottom:1px solid #dae6e4;margin-bottom:20px}
.page-tabs button{margin:0 0 -1px!important;border:0;border-bottom:3px solid transparent;border-radius:6px 6px 0 0;color:#435965;font-weight:600}
.page-tabs button:hover,.page-tabs button[aria-pressed=true]{background:#eef9f6;color:#07695f;border-color:#087f73}
.queues{gap:7px}
.queues button{flex:1 1 88px;text-align:left;background:#f5f8f7;color:#435965;padding:10px;font-size:13px;border:1px solid transparent}
.queues button:hover{border-color:#087f73}
.queues button[aria-pressed=true]{background:#087f73;color:white}
.queues strong{display:block;font-size:22px;line-height:1.3;font-variant-numeric:tabular-nums}
.pagination{justify-content:space-between;font-size:13px;gap:5px}
.pagination button:last-child{margin:0}
.pagination button{padding:5px 9px}
.document{padding:16px;border:1px solid #dce6e5;border-radius:12px;margin-top:12px}
.document:hover,.document:focus-within{border-color:#8bc5bb}
.document>.bar>b{flex:1 1 130px}
.document>.bar button{font-size:14px;padding:6px 10px}
.document>p{font-size:13px;margin:8px 0 0}
.stock,.detail,.canvas{background-color:#f2f8f6}
.stock{align-items:center;font-size:14px}
.stock progress{accent-color:#087f73;width:76px;height:9px}
.stages{display:flex;gap:6px}
.stages span{flex:1;border-top:3px solid #dae6e4;padding-top:6px;font-size:13px}
.stages [aria-current]{color:#087f73;border-color:currentColor;font-weight:bold}
.variance{color:#a44312}
.run-step{margin:0;padding:6px 14px;border-left:2px solid #9ccec4}
.node{border-left-color:#087f73}
.next-step{color:#07695f}
.node+.node{position:relative}
.node+.node:before{content:'';position:absolute;bottom:100%;height:17px;border-left:2px solid #84b9ae;left:50%}
[role=alert]{background:#fff2ef;padding:12px;border-radius:8px}
@media(max-width:600px){
.team-strip,.document{padding:12px}
.team-strip label,.team-strip form{width:100%}
.team-strip select{max-width:80%}
.queues button{flex-basis:30%;padding:8px}
.page-tabs button{padding:8px;font-size:14px}
.document>.bar small{width:100%}
.document>.bar button{margin-left:auto}
.pagination button{padding:5px}
}
</style>
