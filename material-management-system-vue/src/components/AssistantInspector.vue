<script setup>
import {ref, watch, computed} from 'vue'
import {ai, modes, tools, timestamp} from '@/plugins/assistant'
const props=defineProps({run:Object,manager:Boolean,tab:String})
defineEmits(['change','ask'])
const query=ref(''), matches=ref(null), report=ref(null), pending=ref(false), error=ref('')
const sources=computed(()=> (props.run?.steps||[]).flatMap(step=>
  (step.evidence||[]).map(row=>({label:tools[step.name]||step.name,row}))))
const types={material:'物资库存',reconciliation:'账实核对',movement:'库存流水',missingMovement:'缺失流水',replenishment:'补货统计',knowledge:'知识条目'}
function describe(row){
 switch(row.type){
  case 'material': return '库存 '+row.quantity+' · 预警线 '+row.threshold
  case 'reconciliation': return '应存 '+row.expected+' · 实存 '+row.actual+' · 差异 '+row.difference
  case 'movement': return (row.sourceType==='INBOUND'?'入库单':'出库单')+' #'+row.sourceId+' · 变动 '+row.delta
  case 'replenishment': return '近 '+row.windowDays+' 天 · 出库 '+row.outboundCount+' 笔'
  default: return row.source||row.text||''
 }
}
let version=0
async function fetchData(){
 const id=++version
 error.value=''
 pending.value=true
 try{
  if(props.tab==='知识库'){
   matches.value=null
   const data=await ai('knowledge?q='+encodeURIComponent(query.value))
   if(id===version)matches.value=data
  }else{
   const data=await ai('evaluation')
   if(id===version)report.value=data
  }
 }catch(e){if(id===version)error.value=e.message}
 finally{if(id===version)pending.value=false}
}
watch(()=>props.tab,tab=>{
 ++version
 pending.value=false
 error.value=''
 if(tab==='评测')fetchData()
},{immediate:true})
</script>
<template>
<section class="panel inspect">
 <div class="tabs">
  <button v-for="item in (manager?['证据','知识库','评测']:['证据','知识库'])" :key="item" :class="{chosen:tab===item}" @click="$emit('change',item)">{{item}}</button>
 </div>
 <div class="scroll">
  <template v-if="tab==='证据'">
   <h4>引用来源 · {{sources.length}}</h4>
   <p v-if="!sources.length">工具返回的库存记录、单据或知识条目将在这里列出。</p>
   <details v-for="({label,row},i) in sources" :key="i">
    <summary>{{i+1}} · {{row.title||row.name||types[row.type]||row.type||label}} {{row.id!=null?'#'+row.id:''}}
     <small style="display:block">{{describe(row)}}</small>
    </summary>
    <small>{{label}} · {{row.source||row.type}}</small>
    <pre>{{JSON.stringify(row,null,2)}}</pre>
   </details>
   <template v-if="run">
    <h4>本轮用量</h4>
    <small>{{timestamp(run.createdAt)}} · 运行编号 {{run.id}}</small>
    <dl>
     <dt>执行方式</dt><dd>{{modes[run.mode]||run.mode||'—'}}</dd>
     <dt>模型</dt><dd>{{run.model||'—'}}</dd>
     <dt>提示词版本</dt><dd>{{run.promptVersion||'未报告'}}</dd>
     <dt>父轮</dt><dd>{{run.parentRunId||"首轮"}}</dd><dt>Token 消耗</dt><dd>{{run.tokens??'未报告'}}</dd>
     <dt>估算费用</dt><dd>{{run.estimatedUsd==null?'暂无估算':run.estimatedUsd+' USD'}}</dd>
     <dt>执行耗时</dt><dd>{{run.durationMs!=null?run.durationMs+' ms':'—'}}</dd>
    </dl>
    <details v-for="a in run.attempts"><summary>第 {{a.attempt}} 次 · {{a.status}} · {{a.durationMs}} ms</summary><p>{{a.answer}}</p><p v-for="step in a.steps">{{step.name}} · {{step.status}} · {{step.durationMs}} ms</p></details><p>用量来自运行记录，实际费用以模型服务账单为准。</p>
   </template>
  </template>
  <template v-if="tab==='知识库'">
   <form @submit.prevent="fetchData">
    <el-input v-model.trim="query" clearable placeholder="输入制度或流程关键词"/>
    <el-button type="primary" native-type="submit" :disabled="!query" :loading="pending">检索</el-button>
   </form>
   <p v-if="matches?.length===0">未找到相关条目，试试其他关键词。</p>
   <article v-for="hit in matches" :key="hit.id">
    <b>{{hit.title}}</b><p>{{hit.text}}</p>
    <small>{{hit.source}} · 相关度 {{hit.score}}</small>
    <el-button link type="primary" :disabled="['RUNNING','WAITING_CONFIRMATION'].includes(run?.status)" @click="$emit('ask','请查阅知识库，说明'+hit.title+'的规定并列出来源。')">继续提问</el-button>
   </article>
  </template>
  <template v-if="tab==='评测'">
   <h4>最近一次评测 <el-button link type="primary" :loading="pending" @click="fetchData">刷新</el-button></h4>
   <template v-if="report?.total">
    <b>{{report.passed}} / {{report.total}} 项通过</b>
    <p>{{timestamp(report.createdAt)}} · {{modes[report.mode]||report.mode}} · {{report.status}}</p>
    <p v-if="report.recallAt5!=null">Recall@5 {{(report.recallAt5*100).toFixed(1)}}% · {{report.retrievalQueries}} 次检索</p><p v-for="(count,mode) in report.modes">{{modes[mode]||mode}} · {{count}} 次</p><article v-for="group in report.groups" :key="group.name">
     {{tools[group.name]||group.name}}　{{group.passed}} / {{group.total}}
     <progress :value="group.passed" :max="group.total||1"/>
    </article>
   </template>
   <p v-else-if="!pending&&!error">暂无评测报告</p>
  </template>
  <p v-if="error" role="alert">{{error}}</p>
 </div>
</section>
</template>
<style scoped>
.inspect{display:flex;flex-direction:column;min-height:0;overflow-wrap:anywhere}
.scroll{overflow:auto;padding-right:4px}
.tabs,form{display:flex;gap:7px}
.tabs{border-bottom:1px solid #e7edf6;margin-bottom:16px}
.tabs button{background:none;border:none;color:#58708b;padding:0 9px 12px;cursor:pointer}
.tabs .chosen{color:#235be2;border-bottom:2px solid;font-weight:bold}
h4{margin:15px 0}
dl{display:grid;grid-template-columns:auto 1fr;gap:12px}
dd{text-align:right;margin:0}
p,dt,small{color:#657690;line-height:1.7;font-size:13px}
article,details{border-bottom:1px solid #e8eef7;padding:13px 0}
summary{cursor:pointer;line-height:1.7}
progress{width:100%;display:block;margin-top:9px;accent-color:#2461e7}
pre{white-space:pre-wrap;font-size:12px;background:#f5f8fc;padding:10px}
[role=alert]{color:#ad3822}
</style>
