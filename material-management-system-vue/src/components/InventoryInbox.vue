<script setup>
import {computed,onMounted,onUnmounted,ref} from 'vue'
import {useRouter} from 'vue-router'
import {Bell,ArrowRight} from '@element-plus/icons-vue'
import {request,dateText} from '@/plugins/inventory'
import PageFooter from './PageFooter.vue'

const props=defineProps({user:{type:Object,required:true}})
const router=useRouter()
const opened=ref(false), loading=ref(false), error=ref(false)
const items=ref([]), total=ref(0), page=ref(1)
const manager=props.user.role==='MANAGER'
const storage='flowmind:inbox:1:'+props.user.id+':'+props.user.role
const history=ref(new Set())
const persistent=ref(true)
function restore(){
  try{
    const rows=JSON.parse(localStorage.getItem(storage)||'[]')
    if(Array.isArray(rows))history.value=new Set(rows.slice(-500))
  }catch{persistent.value=false}
}
function sync(e){if(e.key===storage)restore()}
const key=row=>[row.kind,row.id,row.status,row.time].join(':')
const unread=computed(()=>items.value.filter(row=>!history.value.has(key(row))))
function mark(rows){
  const next=new Set(history.value)
  for(const row of rows)next.add(key(row))
  const saved=[...next].slice(-500)
  history.value=new Set(saved)
  try{localStorage.setItem(storage,JSON.stringify(saved))}catch{persistent.value=false}
}
const paths={application:'/application-manage',inbound:'/material-inbound-manage',outbound:'/material-outbound-manage'}
async function visit(row){
  const target={path:paths[row.kind],query:{documentId:String(row.id)}}
  await router.push(target)
  if(router.currentRoute.value.fullPath===router.resolve(target).fullPath){
    mark([row])
    opened.value=false
  }
}
let sequence=0, timer
async function load(target=page.value){
  const token=++sequence
  loading.value=true
  try{
    const result=await request('/material-applications/inbox?page='+target)
    if(token!==sequence)return
    if(target>1&&!result.items.length)return load(1)
    items.value=result.items
    total.value=result.total
    page.value=target
    error.value=false
  }catch{if(token===sequence)error.value=true}
  finally{if(token===sequence)loading.value=false}
}
function update(){if(!document.hidden&&!loading.value)load(opened.value?page.value:1)}
function refresh(){load(1)}
onMounted(()=>{
  restore()
  refresh()
  timer=setInterval(update,60000)
  document.addEventListener('visibilitychange',update)
  window.addEventListener('storage',sync)
  window.addEventListener('inventory-changed',refresh)
})
onUnmounted(()=>{
  ++sequence
  clearInterval(timer)
  document.removeEventListener('visibilitychange',update)
  window.removeEventListener('storage',sync)
  window.removeEventListener('inventory-changed',refresh)
})
</script>

<template>
  <button class="inbox-trigger" aria-label="消息中心" :title="error?'通知刷新失败':unread.length?'本页有未读通知':'消息中心'" @click="opened=true;refresh()">
    <el-icon :size="19"><Bell/></el-icon><i v-if="unread.length||error" :class="{error}"/>
  </button>
  <el-drawer v-model="opened" title="消息中心" size="min(440px, 100vw)" append-to-body>
    <div class="inbox">
      <div class="summary">
        <strong>{{manager?'待我审核':'我的审批结果'}} · {{total}}</strong>
        <button @click="refresh" :disabled="loading">刷新消息</button>
      </div>
      <p>示范中心 · {{manager?'仅展示他人提交的待审单据，处理后自动移出。':'仅展示本人提交且已处理的单据。'}}</p>
      <div class="toolbar"><span>本页未读 {{unread.length}}</span>
        <button :disabled="!unread.length||loading" @click="mark(items)">本页标为已读</button>
      </div>
      <el-alert v-if="error" type="error" :closable="false" title="刷新失败，请重试。已显示的消息可能已过期。"/>
      <div v-loading="loading" class="messages">
        <button v-for="row in items" :key="key(row)" :class="{new:!history.has(key(row))}" @click="visit(row)">
          <span><b>{{row.title}}</b><small>{{row.materialName||'未命名物资'}} × {{row.quantity}}</small>
          <small>{{dateText(row.time)}}</small></span>
          <span>{{row.status}}</span><el-icon><ArrowRight/></el-icon>
        </button>
        <el-empty v-if="!error&&!loading&&!items.length" :image-size="76" :description="manager?'暂无待审核单据':'暂无审批结果'"/>
      </div>
      <PageFooter v-if="total>20" :total="total" :current="page" @change="load"/>
      <p>{{persistent?'已读状态仅保存在此浏览器，最多保留 500 条。':'浏览器存储不可用，已读状态可能无法保留。'}}时间为单据记录时间。</p>
    </div>
  </el-drawer>
</template>

<style scoped>
.inbox-trigger{position:relative;padding:6px}
.inbox-trigger i:not(.el-icon){position:absolute;right:4px;top:3px;background:#078878;border-radius:50%;width:8px;height:8px;border:1px solid white}
.inbox-trigger i.error{background:#d56430}
.inbox{color:#193c4c;font-size:14px}
.summary,.toolbar,.messages button{display:flex;align-items:center;justify-content:space-between;gap:10px}
.summary{background:#e8f6f2;padding:16px;border-radius:12px}
.inbox p,.inbox small{display:block;font-size:12px;color:#617681;line-height:1.7;margin:8px 0}
.toolbar{padding:14px 0;border-bottom:1px solid #dfebed}
.inbox button{cursor:pointer;border:0;background:none;color:#08766c;font:inherit;padding:4px}
.inbox button:disabled{color:#74858b;cursor:default}
.messages{min-height:100px}
.messages button{padding:16px 8px;width:100%;border-bottom:1px solid #dfebed;text-align:left}
.messages button:hover{background:#f2f9f8}
.messages span:first-child{flex:1;min-width:0;overflow-wrap:anywhere;color:#203c49}
.messages small{margin:3px 0 0}
.new b:before{content:'';display:inline-block;width:7px;height:7px;background:#078878;border-radius:50%;margin:0 7px 2px 0}
</style>
