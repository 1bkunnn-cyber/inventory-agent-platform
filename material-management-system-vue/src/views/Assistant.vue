<script setup>
import {ref,computed,onMounted,onUnmounted,nextTick} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ChatDotRound,Plus,Position,Refresh,Clock} from '@element-plus/icons-vue'
import {useUserStore} from '@/stores/user'
import AssistantInspector from '@/components/AssistantInspector.vue'
import {ai,snapshots,statuses,tools,timestamp} from '@/plugins/assistant'

const forceModel=ref(false)
const manager=useUserStore().user.role==='MANAGER'
const route=useRoute(),router=useRouter()
const runs=ref([]),current=ref(null),input=ref(''),busy=ref(false),error=ref('')
const keyword=ref('')
const visibleRuns=computed(()=>{
 const q=keyword.value.trim().toLowerCase()
 return q?runs.value.filter(r=>[r.message,statuses[r.status]||r.status].some(v=>v?.toLowerCase().includes(q))):runs.value
})
const panel=ref('对话'),tab=ref('证据'),stream=ref(''),feed=ref(),editor=ref()
const active=computed(()=>current.value?.status==='RUNNING')
const waiting=computed(()=>current.value?.status==='WAITING_CONFIRMATION')
const thread=computed(()=>{
 const selected=current.value
 if(!selected)return []
 const index=runs.value.findIndex(r=>r.id===selected.id)
 if(index<0||!selected.conversationId)return [selected]
  const branch=[],seen=new Set()
 let node=selected
 while(node&&!seen.has(node.id)){
  seen.add(node.id)
  branch.unshift(node)
  node=node.parentRunId&&runs.value.find(r=>r.id===node.parentRunId&&r.conversationId===selected.conversationId)
 }
 return branch
})
const samples=manager?['调查库存异常','查看补货建议','查询领用审批流程']:['生成申请草稿','查询领用审批流程']
const suggestions=['调查物资 # 的库存异常','物资 # 的补货建议','请查询知识库，领用申请需要哪些步骤？']
let controller,disposed=false
function stop(){
 controller?.abort()
 stream.value=''
}
onUnmounted(()=>{disposed=true;stop()})
function update(run){
 const index=runs.value.findIndex(item=>item.id===run.id)
 if(index===-1)runs.value.unshift(run)
 else runs.value[index]=run
 current.value=run
 if(!active.value)stop()
 nextTick(()=>{if(feed.value)feed.value.scrollTop=feed.value.scrollHeight})
}
async function follow(run){
 if(disposed)return
 stop()
 update(run)
 if(!active.value)return
 controller=new AbortController()
 const signal=controller.signal
 stream.value='实时更新'
 for(let retry=0;retry<3&&!signal.aborted;retry++){if(retry){stream.value="重新连接";await new Promise(resolve=>setTimeout(resolve,800*retry))}try{await snapshots(run.id,signal,update)}catch{ /* polling below */ }}
 while(!signal.aborted){
  stream.value='定时同步'
  await new Promise(resolve=>setTimeout(resolve,2000))
  if(signal.aborted)return
  try{
   const result=await ai('runs/'+encodeURIComponent(run.id))
   if(!signal.aborted)update(result)
  }catch(e){
   if(!signal.aborted){error.value=e.message;stop()}
   break
  }
 }
}
async function runAction(action,run=current.value){
 if(busy.value)return
 busy.value=true
 error.value=''
 const message=input.value.trim()
 const path='runs/'+encodeURIComponent(run?.id)
 try{
  let result
  if(action==='list'){
   runs.value=await ai('runs')
   return
  }
  if(action==='send'){
   result=await ai('runs',{message,conversationId:run?.conversationId,parentRunId:run?.id,forceModel:forceModel.value})
   input.value=''
  }else if(action==='open'){
   result=await ai(path)
   input.value=''
  }else result=await ai(path+'/'+action,{})
  panel.value='对话'
  tab.value='证据'
  follow(result)
 }catch(e){error.value=e.message}
 finally{busy.value=false}
}
function compose(text=''){
 input.value=text
 panel.value='对话'
 nextTick(()=>{
  editor.value?.focus()
  const slot=text.indexOf('【物资名称】')
  if(slot>=0)editor.value?.setSelectionRange(slot,slot+6)
 })
}
function fresh(){
 stop()
 current.value=null
 error.value=''
 tab.value='证据'
 compose()
 if(route.query.materialId)router.replace('/assistant')
}
function send(){
 if(input.value.trim()&&!input.value.includes('【物资名称】')&&!active.value&&!waiting.value)runAction('send')
}
onMounted(()=>{
 const {materialId,name,movementId}=route.query
 if(manager&&/^\d+$/.test(materialId)){
  input.value='调查物资 #'+materialId+'（'+(name||'库存物资')+'）库存异常，核对账实和最近变动。'+
   (/^\d+$/.test(movementId)?'关联告警流水编号为 '+movementId+'。':'')
 }
 runAction('list')
})
</script>
<template>
<div class="agent">
 <nav>
  <button v-for="item in ['历史','对话','资料']" :key="item" :aria-pressed="panel===item" :class="{selected:panel===item}" @click="panel=item">{{item}}</button>
 </nav>
 <section class="panel history" :class="{shown:panel==='历史'}">
  <el-button :icon="Plus" :disabled="busy" @click="fresh">新对话</el-button>
  <h4>历史记录 <el-button link :icon="Refresh" aria-label="刷新历史" :disabled="busy||active" @click="runAction('list')"/></h4>
  <input class="filter" type="search" aria-label="筛选已加载的对话" v-model="keyword" placeholder="搜索问题或状态">
  <p v-if="!busy&&!runs.length">暂无记录</p>
  <p v-else-if="!visibleRuns.length&&!busy" role="status">没有匹配的对话。<el-button link type="primary" @click="keyword=''">清空筛选</el-button></p>
  <div class="list">
   <button v-for="r in visibleRuns" :key="r.id" :title="r.message" :disabled="busy" :class="{selected:r.id===current?.id}" @click="runAction('open',r)">
    <strong>{{r.message}}</strong>
    <small>{{timestamp(r.createdAt)}} · {{statuses[r.status]||r.status}}</small>
   </button>
  </div>
 </section>
 <section class="panel conversation" :class="{shown:panel==='对话'}">
  <div class="top">
   <el-icon><ChatDotRound/></el-icon><b>物资助手</b>
   <small>{{stream||statuses[current?.status]||'新对话'}}</small>
   <el-button v-if="current" link type="primary" @click="panel='资料';tab='证据'">查看证据</el-button>
   <el-button class="mobile" link :disabled="busy" :icon="Plus" @click="fresh">新对话</el-button>
  </div>
  <div class="feed" ref="feed" aria-live="polite">
   <div v-if="!current" class="intro">
    <el-icon><ChatDotRound/></el-icon>
    <h2>{{manager?'从一条库存异常开始':'今天需要领用什么？'}}</h2>
    <p>{{manager?'输入物资名称或编号，核对库存变动与账实差异。':'说明物资、数量和用途，核对草稿后再提交。'}}</p>
    <button v-if="manager" @click="compose('查询流水 #')">指定流水</button><button v-for="(sample,i) in samples" :key="sample" @click="compose(manager?suggestions[i].replace('物资 # ','【物资名称】'):i?suggestions[2]:'帮我申请 1 件【物资名称】，用于日常办公')">{{sample}}</button>
   </div>
   <article v-for="run in thread" :key="run.id">
    <button v-if="run.id!==current.id" class="record" :disabled="busy" @click="runAction('open',run)">{{timestamp(run.createdAt)}} · {{statuses[run.status]}} · 查看本轮</button>
    <div class="bubble">{{run.message}}</div>
    <div class="meta"><b>物资助手</b> · {{timestamp(run.createdAt)}}</div>
    <details v-if="run.steps?.length" :open="run.status==='RUNNING'">
     <summary><el-icon><Clock/></el-icon> 步骤回放 · {{run.steps.length}}</summary>
     <div class="step" v-for="(step,i) in run.steps" :key="i">
      <b>{{i+1}}. {{tools[step.name]||step.name}} {{step.durationMs!=null?step.durationMs+' ms':''}}</b>
      <div>{{step.answer}}</div>
      <small v-if="step.args">参数 {{step.args}}</small>
     </div>
    </details>
    <div class="answer">{{run.answer||(run.status==='RUNNING'?'正在处理…':statuses[run.status])}}</div>
    <div v-if="run.draft" class="draft">
     <b>领用申请 · 物资 #{{run.draft.materialId}}</b>
     <p>{{run.draft.quantity}} 件　{{run.draft.urgency}}　{{run.draft.applyReason}}</p>
     <template v-if="run.id===current.id&&waiting">
      <small>确认后创建待审核申请，审核通过后扣减库存。</small>
      <el-button type="primary" :disabled="busy" @click="runAction('confirm')">确认提交申请</el-button>
     </template>
    </div>
    <router-link v-if="run.applicationId" to="/application-manage">查看领用申请 #{{run.applicationId}} →</router-link>
   </article>
  </div>
  <el-alert v-if="error" type="error" :title="error" @close="error=''"/>
  <div v-if="active||waiting" class="controls">
   <el-button :disabled="busy" @click="runAction('cancel')">{{active?'取消任务':'取消草稿'}}</el-button>
   <el-button v-if="active&&!stream" @click="runAction('open')">重新连接</el-button>
  </div>
  <template v-else>
   <el-button v-if="['FAILED','CANCELLED'].includes(current?.status)" :disabled="busy" @click="runAction('resume')">恢复任务</el-button>
   <div class="composer">
    <label v-if="manager"><input type="checkbox" v-model="forceModel"> 请求模型规划</label><textarea ref="editor" v-model="input" :disabled="busy" maxlength="1000" rows="3" placeholder="输入物资名称、编号或问题…" @keydown.ctrl.enter.prevent="send"/>
    <div><small>{{input.includes('【物资名称】')?'请替换物资名称':'Ctrl + Enter 发送'}}</small><el-button type="primary" :icon="Position" :disabled="!input.trim()||busy||input.includes('【物资名称】')" @click="send">发送</el-button></div>
   </div>
  </template>
 </section>
 <AssistantInspector :run="current" :tab="tab" :manager="manager" :class="{shown:panel==='资料'}" @change="tab=$event" @ask="compose"/>
</div>
</template>
<style scoped>
.agent{display:grid;grid-template-columns:minmax(184px,1fr) minmax(0,2.35fr) minmax(246px,1.3fr);gap:16px;height:calc(100dvh - 120px);min-height:530px;overflow-wrap:anywhere}
.agent>section{display:flex;flex-direction:column;min-height:0;padding:18px}
nav,.mobile{display:none}
button:not(.el-button){font:inherit;color:inherit;cursor:pointer;background:none;border:none}
h4,.top,.composer>div{display:flex;align-items:center;justify-content:space-between}
small,.meta,p{color:#637590;line-height:1.7;font-size:12px}
p{font-size:14px}
.list,.feed{overflow:auto;scrollbar-width:thin;flex:1}
.list button{display:block;width:100%;text-align:left;border-radius:9px;padding:12px 9px;margin-bottom:4px}
.list strong{font-weight:500;display:block;white-space:nowrap;text-overflow:ellipsis;overflow:hidden;margin-bottom:6px}
.filter{font:inherit;min-width:0;padding:10px 12px;border:1px solid #d4e3e1;border-radius:9px;margin-bottom:12px;background:#f6faf9;color:inherit}
.filter:focus-visible{outline:2px solid #087f73}
.agent button.selected,.list button:hover,.intro button:hover{background:#e4f5f1;color:#066458}
.list button.selected{box-shadow:inset 3px 0 #087f73}
.top{border-bottom:1px solid #e7edf6;padding-bottom:14px;gap:8px}
.top b{margin-right:auto}
.top .el-icon{font-size:21px;color:#087f73}
.feed{padding:15px 5px}
.intro{text-align:center;padding:clamp(20px,9vh,112px) 4px 15px}
.intro>.el-icon{font-size:34px;background:#e6f6f2;color:#087f73;border-radius:19px;padding:16px}
.intro button:not(.el-button){border:1px solid #c9dfdb;border-radius:20px;margin:5px;padding:9px 13px;color:#07695e}
.bubble{background:#e6f6f2;padding:12px 16px;max-width:82%;width:fit-content;margin:18px 0 18px auto;border-radius:16px 4px 16px 16px;line-height:1.7;white-space:pre-wrap}
.answer{white-space:pre-wrap;line-height:1.85;margin:12px 0}
article .record,article a{font-size:13px;color:#087f73}
details,.draft{background:#f3f8f7;border-radius:10px;padding:13px;margin:9px 0;line-height:1.7}
summary{cursor:pointer;color:#165d56}
.step{border-left:2px solid #8ecfc4;padding-left:12px;margin-top:14px}
.draft{background:#fff6e7}
.draft small{display:block;margin-bottom:9px}
.composer{border:1px solid #cddedc;padding:12px;border-radius:13px;margin-top:12px}
.composer:focus-within{border-color:#087f73;box-shadow:0 0 0 3px #087f7312}
textarea{border:none;outline:none;resize:none;width:100%;font:inherit;line-height:1.6;color:inherit}
@media(max-width:1100px){
 .agent{display:flex;flex-direction:column;height:calc(100dvh - 118px);gap:10px;min-height:470px}
 .agent>section{display:none}
 .agent>section.shown{display:flex;flex:1;padding:13px}
 nav{display:flex;gap:5px}
 nav button{padding:8px 14px;border-radius:7px}
 .agent nav button.selected{background:#087f73;color:white}
 .mobile{display:inline-flex}
 .top{flex-wrap:wrap}
 .top .el-button{margin:0}
 .intro{padding-top:22px}
 .intro h2{font-size:19px}
}
</style>
