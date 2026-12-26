<script setup>
import {computed,ref,onMounted} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {Search,Plus,Refresh} from '@element-plus/icons-vue'
import {request,pending,dateText} from '@/plugins/inventory'
import {useUserStore} from '@/stores/user'
import {usePage,fetchPage} from '@/plugins/paging'
import PageFooter from '@/components/PageFooter.vue'
const route=useRoute(),router=useRouter(),user=useUserStore().user
const props=defineProps({kind:{type:String,required:true}})
const apply=props.kind==='application', inbound=props.kind==='inbound'
const endpoint=apply?'/material-applications':inbound?'/material-inbounds':'/material-outbounds'
const label=apply?'申请':inbound?'入库单':'出库单'
const stock=ref([]),query=ref(''),filter=ref(''),busy=ref(false)
const form=ref({}),dialog=ref(false),review=ref(false)
const own=row=>(apply?row.applicantId:row.operatorId)===user.id
const documentId=/^[1-9]\d{0,18}$/.test(String(route.query.documentId))?String(route.query.documentId):null
const drill=!apply&&!inbound&&!documentId&&route.query.issueDay ? {
 issueDay:route.query.issueDay,asOf:route.query.asOf,warehouseId:route.query.warehouseId,keyword:route.query.keyword
}:null
const {records:visible,current,total,refresh:load,loading,error}=usePage(endpoint,()=>({keyword:query.value,status:filter.value,documentId,...drill}))
const selected=computed(()=>stock.value.find(i=>i.id===form.value.materialId))
const statuses=['待审核','通过',apply?'未通过':'拒绝']
const balance=computed(()=>{
 const current=selected.value?.quantity, amount=form.value.quantity
 if(!Number.isSafeInteger(current)||!Number.isSafeInteger(amount)||amount<1)return null
 return current+(inbound?amount:-amount)
})
const searching=ref(false),searchError=ref(''),lastKeyword=ref('')
function resetFilters(){query.value='';filter.value=''}
const operator=row=>row.operatorName||(row.operatorId===user.id?user.username:'用户 #'+row.operatorId)
let searchId=0
let creationKey, submittedData
function newKey(){
 return crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint8Array(16)),n=>n.toString(16).padStart(2,'0')).join('')
}
async function search(keyword=''){
 const id=++searchId
 lastKeyword.value=keyword
 searching.value=true
 searchError.value=''
 try{
  const result=await fetchPage('/materials',{keyword})
  if(id!==searchId)return
  const keep=selected.value
  stock.value=keep&&!result.records.some(r=>r.id===keep.id)?[keep,...result.records]:result.records
 }catch(e){
  if(id===searchId){
   stock.value=selected.value?[selected.value]:[]
   searchError.value=e.message
  }
 }finally{if(id===searchId)searching.value=false}
}
async function open(row={},approve=false){
 if(busy.value)return
 if(apply&&!row.id){
  creationKey=newKey()
  submittedData=undefined
 }
 const id=++searchId
 searching.value=false
 searchError.value=''
 stock.value=[]
 if(row.materialId){
  try{
   const material=await request('/materials/'+row.materialId)
   if(id!==searchId)return
   stock.value=[material]
  }
  catch(e){if(id===searchId)ElMessage.error(e.message);return}
 }
 if(!approve)search()
 review.value=approve
 form.value={quantity:1,urgency:'普通',applyReason:'',...row,status:'通过',reviewComments:''}
 dialog.value=true
}
async function execute(action){
 if(busy.value)return
 busy.value=true
 try{
   await action()
   window.dispatchEvent(new Event('inventory-changed'))
   dialog.value=false
   ElMessage.success('操作成功')
   await load()
 }catch(e){ElMessage.error(e.message);await load()}
 finally{busy.value=false}
}
function submit(){
 const {id,materialId,quantity,urgency,applyReason,expirationDate,status,reviewComments}=form.value
 if(review.value)return execute(()=>request(endpoint+'/review','put',{id,status,...(apply?{reviewComments}:{})}))
 if(!selected.value)return ElMessage.warning('请选择物资')
 if(!Number.isSafeInteger(quantity)||quantity<1)return ElMessage.warning('数量必须为正整数')
 if(!inbound && quantity>selected.value.quantity)return ElMessage.warning('数量超过当前库存，请调整后提交')
 const data={id,materialId,quantity}
 if(apply) Object.assign(data,{urgency,applyReason})
 if(inbound)data.expirationDate=expirationDate || null
 if(apply&&!id){
  const signature=JSON.stringify(data)
  if(submittedData!==undefined&&submittedData!==signature)creationKey=newKey()
  submittedData=signature
  return execute(()=>request(endpoint,'post',data,{'Idempotency-Key':creationKey}))
 }
 return execute(()=>request(endpoint,id?'put':'post',data))
}
async function revoke(row){
 if(await ElMessageBox.confirm('确认撤销这笔'+label+'？','撤销确认').catch(()=>false))
   execute(()=>request(endpoint+'/'+row.id,'delete'))
}
onMounted(async()=>{
 await load()
 if(route.query.create){open();router.replace(route.path)}
})
</script>
<template>
<section class="panel documents">
 <header class="doc-head">
  <div>
   <h3>{{user.role==='EMPLOYEE'?'我的':''}}{{label}}列表 · {{total}}</h3>
   <p>{{apply?'待审核申请不占用库存，审核通过后扣减。':'审核通过后更新库存，待审核时可编辑或撤销自己的单据。'}}</p>
  </div>
  <el-button v-if="!drill" :icon="Plus" type="primary" @click="open()">新建{{label}}</el-button>
 </header>
 <div v-if="documentId" class="review-context">
   消息中心 · {{label}} #{{documentId}}
   <el-button link type="primary" @click="router.replace(route.path)">查看全部单据</el-button>
   <p v-if="!loading&&!error&&!visible.length">该单据已移除或当前账号无权查看。</p>
 </div>
 <div v-else-if="drill" class="review-context">
   库存分析 · {{drill.issueDay}} 已通过出库单
   <small v-if="drill.warehouseId"> · 仓库 #{{drill.warehouseId}}</small>
   <small v-if="drill.keyword"> · {{drill.keyword}}</small>
   <el-button link type="primary" @click="router.replace(route.path)">查看全部单据</el-button>
   <p>按分析时段查询当前单据，后续审核或资料变更可能影响结果。</p>
 </div>
 <div v-else class="doc-controls">
  <div class="status-switch" role="group" aria-label="按单据状态筛选">
   <button v-for="s in ['',...statuses]" :key="s" :aria-pressed="filter===s" @click="filter=s">{{s||'全部'}}</button>
  </div>
  <el-input v-model.trim="query" :prefix-icon="Search" :placeholder="apply?'搜索物资、申请人或原因':'搜索物资或单号'" clearable/>
  <el-button :icon="Refresh" aria-label="刷新单据" :loading="loading" @click="load()"/>
 </div>
 <el-alert v-if="error" :title="error" type="error" :closable="false"><el-button link type="primary" @click="load()">重新加载</el-button></el-alert>
 <div v-else-if="!visible.length && !loading" class="doc-empty">
  <b>{{query||filter?'暂无匹配单据':'暂无单据'}}</b>
  <el-button v-if="query||filter" link type="primary" @click="resetFilters">清空筛选</el-button>
 </div>
 <div v-else v-loading="loading" class="doc-results">
 <el-table class="desktop-list" :data="visible" row-key="id" empty-text="正在读取单据">
  <el-table-column type="expand"><template #default="{row}">
   <el-descriptions :column="2" border>
    <el-descriptions-item label="单据 ID">{{row.id}}</el-descriptions-item>
    <el-descriptions-item v-if="row.applicationId" label="关联申请">#{{row.applicationId}}</el-descriptions-item>
    <el-descriptions-item label="审核人">{{row.reviewerName || row.reviewerId || '—'}}</el-descriptions-item>
    <el-descriptions-item v-if="apply" label="申请原因">{{row.applyReason || '—'}}</el-descriptions-item>
    <el-descriptions-item v-if="apply" label="审核意见">{{row.reviewComments || '—'}}</el-descriptions-item>
    <el-descriptions-item v-if="inbound" label="有效期至">{{row.expirationDate || '—'}}</el-descriptions-item>
   </el-descriptions>
  </template></el-table-column>
  <el-table-column v-if="!apply" :prop="inbound?'inboundNumber':'outboundNumber'" label="单号" min-width="175"/>
  <el-table-column prop="materialName" label="物资名称" min-width="150">
   <template #default="{row}"><b>{{row.materialName}}</b><small v-if="apply" class="doc-id">申请 #{{row.id}}</small></template>
  </el-table-column>
  <el-table-column prop="quantity" label="数量" width="75"/>
  <el-table-column v-if="apply" prop="urgency" label="紧急程度" width="90">
   <template #default="{row}"><span :class="{urgent:row.urgency==='紧急'}">{{row.urgency||'—'}}</span></template>
  </el-table-column>
  <el-table-column :label="apply?'申请人':'操作人'" min-width="100"><template #default="{row}">{{apply?row.applicantName:operator(row)}}</template></el-table-column>
  <el-table-column label="时间" width="155"><template #default="{row}">{{dateText(row.createTime||row.inboundTime||row.outboundTime)}}</template></el-table-column>
  <el-table-column label="状态" width="92"><template #default="{row}"><el-tag :type="pending(row)?'warning':row.status==='通过'?'success':'danger'">{{row.status}}</el-tag></template></el-table-column>
  <el-table-column label="操作" fixed="right" width="120"><template #default="{row}">
    <template v-if="pending(row)&&own(row)">
     <el-button link type="primary" @click="open(row)">编辑</el-button>
     <el-button link type="danger" @click="revoke(row)">撤销</el-button>
    </template>
    <el-button v-else-if="pending(row)&&user.role==='MANAGER'" link type="primary" @click="open(row,true)">审核</el-button>
    <span v-else>—</span>
  </template></el-table-column>
 </el-table>
 <div class="phone-list">
  <article class="phone-item" v-for="row in visible" :key="row.id">
    <div><b>{{row.materialName}} × {{row.quantity}}</b><el-tag :type="pending(row)?'warning':row.status==='通过'?'success':'danger'">{{row.status}}</el-tag></div>
    <small><span v-if="apply">#{{row.id}} · <span v-if="row.urgency==='紧急'" class="urgent">紧急 · </span></span>{{apply?row.applicantName:operator(row)}} · {{dateText(row.createTime||row.inboundTime||row.outboundTime)}}</small>
    <small>{{apply?row.applyReason:row.inboundNumber||row.outboundNumber}}</small>
    <small v-if="row.reviewComments">审核意见　{{row.reviewComments}}</small>
    <template v-if="pending(row)&&own(row)">
     <el-button link type="primary" @click="open(row)">编辑</el-button>
     <el-button link type="danger" @click="revoke(row)">撤销</el-button>
    </template>
    <el-button v-else-if="pending(row)&&user.role==='MANAGER'" link type="primary" @click="open(row,true)">审核</el-button>
  </article>
 </div>
 </div>
 <PageFooter :total="total" :current="current" @change="load"/>
 <el-dialog v-model="dialog" width="490px" :close-on-click-modal="false" :close-on-press-escape="!busy" :show-close="!busy" :title="(review?'审核':form.id?'编辑':'新建')+label">
  <el-form label-position="top" :disabled="busy">
   <template v-if="review">
    <div class="review-context">
     <b>{{form.materialName}} × {{form.quantity}}</b>
     <p>#{{form.id}} · {{apply?form.applicantName:operator(form)}} · {{dateText(form.createTime||form.inboundTime||form.outboundTime)}}</p>
     <p v-if="apply"><span :class="{urgent:form.urgency==='紧急'}">{{form.urgency}}</span>　{{form.applyReason || '未填写申请原因'}}</p>
     <p v-if="inbound && form.expirationDate">有效期至 {{form.expirationDate}}</p>
    </div>
    <el-form-item label="审核结果"><el-radio-group v-model="form.status">
     <el-radio value="通过">通过</el-radio><el-radio :value="apply?'未通过':'拒绝'">拒绝</el-radio>
    </el-radio-group></el-form-item>
    <el-form-item v-if="apply" label="审核意见"><el-input v-model="form.reviewComments" type="textarea"/></el-form-item>
   </template>
   <template v-else>
    <el-form-item label="物资"><el-select v-model="form.materialId" filterable remote :loading="searching" :remote-method="search" @focus="search()" placeholder="搜索物资名称或编号">
     <el-option v-for="i in stock" :key="i.id" :value="i.id" :label="i.name+' · '+i.materialNumber+'（库存 '+i.quantity+'）'" :disabled="!inbound&&!i.quantity"/>
    </el-select></el-form-item>
    <el-alert v-if="searchError" :title="searchError" type="error" :closable="false"><el-button link @click="search(lastKeyword)">重试搜索</el-button></el-alert>
    <el-form-item label="数量"><el-input-number v-model="form.quantity" :min="1" step-strictly/></el-form-item>
    <el-form-item v-if="inbound" label="有效期至"><el-date-picker v-model="form.expirationDate" value-format="YYYY-MM-DD"/></el-form-item>
    <template v-if="apply">
     <el-form-item label="紧急程度"><el-radio-group v-model="form.urgency"><el-radio value="普通">普通</el-radio><el-radio value="紧急">紧急</el-radio></el-radio-group></el-form-item>
     <el-form-item label="申请原因"><el-input type="textarea" v-model="form.applyReason" maxlength="200" show-word-limit :rows="3" placeholder="填写用途、使用地点或期望领用时间"/></el-form-item>
    </template>
    <small>{{apply?'待审核申请不占用库存，审核通过后扣减。':'单号由系统生成，审核通过后更新库存。'}}</small>
   </template>
   <div v-if="balance!==null" class="balance" aria-live="polite">
    <span>当前库存 <b>{{selected.quantity}}</b></span>
    <span v-if="review && form.status!=='通过'">拒绝后库存不变</span>
    <span v-else-if="balance<0" class="urgent">库存不足，缺 {{-balance}} 件</span>
    <span v-else>通过后预计 <b>{{balance}}</b></span>
   </div>
  </el-form>
  <template #footer><el-button :disabled="busy" @click="dialog=false">取消</el-button><el-button type="primary" :loading="busy" @click="submit">{{review?'确认审核':'提交'}}</el-button></template>
 </el-dialog>
</section>
</template>
<style scoped>
.doc-head,.doc-controls,.balance{display:flex;align-items:center;justify-content:space-between;gap:12px;flex-wrap:wrap}
.doc-head{border-bottom:1px solid #e5eeec;padding-bottom:18px}
.doc-head h3{margin:0;font-size:18px}
.doc-head p,.doc-id,.review-context p{color:#587079;font-size:13px;line-height:1.6;margin:6px 0 0}
.doc-controls{margin:18px 0;gap:8px}
.doc-controls .el-input{flex:1 1 205px;max-width:300px}
.status-switch{display:flex;background:#f0f5f5;border-radius:9px;padding:4px;margin-right:auto}
.status-switch button{border:0;border-radius:6px;background:transparent;padding:7px 15px;cursor:pointer;color:#48606a;font:inherit}
.status-switch button:hover{color:#087f73}
.status-switch button[aria-pressed=true]{background:white;color:#066458;font-weight:600;box-shadow:0 1px 4px #183c391a}
.doc-results{min-height:90px}
.doc-empty{display:grid;justify-items:center;gap:10px;padding:46px 0;color:#587079}
.doc-id{display:block;margin-top:2px;font-size:12px}
.urgent{color:#aa4316;font-weight:600}
.review-context,.balance{border-radius:10px;background:#f1f6f6;padding:14px;margin:12px 0;overflow-wrap:anywhere}
.review-context b{font-size:16px;color:#152f3d}
.balance{background:#e8f7f3;color:#066458;font-size:13px}
.balance b{font-size:17px;margin-left:4px}
@media(max-width:720px){
 .doc-head{align-items:start;flex-wrap:nowrap}
 .doc-head p{font-size:12px}
 .status-switch{flex-basis:100%}
 .status-switch button{flex:1;padding:8px 1px;font-size:13px}
 .doc-controls .el-input{max-width:none;flex-basis:140px}
}
</style>
