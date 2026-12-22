<script setup>
import {computed,ref,onMounted} from 'vue'
import {useRoute,useRouter} from 'vue-router'
import {ElMessage,ElMessageBox} from 'element-plus'
import {Search,Plus} from '@element-plus/icons-vue'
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
const {records:visible,current,total,refresh:load,loading,error}=usePage(endpoint,()=>({keyword:query.value,status:filter.value}))
const selected=computed(()=>stock.value.find(i=>i.id===form.value.materialId))
const operator=row=>row.operatorName||(row.operatorId===user.id?user.username:'用户 #'+row.operatorId)
let searchId=0
let creationKey, submittedData
function newKey(){
 return crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint8Array(16)),n=>n.toString(16).padStart(2,'0')).join('')
}
async function search(keyword=''){
 const id=++searchId
 try{
  const result=await fetchPage('/materials',{keyword})
  if(id!==searchId)return
  const keep=selected.value
  stock.value=keep&&!result.records.some(r=>r.id===keep.id)?[keep,...result.records]:result.records
 }catch(e){ElMessage.error(e.message)}
}
async function open(row={},approve=false){
 if(apply&&!row.id){
  creationKey=newKey()
  submittedData=undefined
 }
 ++searchId
 stock.value=[]
 if(row.materialId){
  try{stock.value=[await request('/materials/'+row.materialId)]}
  catch(e){return ElMessage.error(e.message)}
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
<section class="panel" v-loading="loading">
 <div class="tools">
  <h3>{{user.role==='EMPLOYEE'?'我的':''}}{{label}}列表 · {{total}}</h3>
  <el-input v-model.trim="query" :prefix-icon="Search" :placeholder="apply?'搜索物资、申请人或原因':'搜索物资或单号'" clearable/>
  <el-select v-model="filter" clearable placeholder="全部状态" style="width:125px">
   <el-option v-for="s in ['待审核','通过',apply?'未通过':'拒绝']" :key="s" :value="s"/>
  </el-select>
  <el-button :icon="Plus" type="primary" @click="open()">新建{{label}}</el-button>
 </div>
 <el-alert v-if="error" :title="error" type="error" :closable="false"/>
 <el-table class="desktop-list" :data="visible" empty-text="暂无匹配单据">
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
  <el-table-column prop="materialName" label="物资名称" min-width="135"/>
  <el-table-column prop="quantity" label="数量" width="75"/>
  <el-table-column v-if="apply" prop="urgency" label="紧急程度" width="90"/>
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
    <small>{{apply?row.applicantName:operator(row)}} · {{dateText(row.createTime||row.inboundTime||row.outboundTime)}}</small>
    <small>{{apply?row.applyReason:row.inboundNumber||row.outboundNumber}}</small>
    <small v-if="row.reviewComments">审核意见　{{row.reviewComments}}</small>
    <template v-if="pending(row)&&own(row)">
     <el-button link type="primary" @click="open(row)">编辑</el-button>
     <el-button link type="danger" @click="revoke(row)">撤销</el-button>
    </template>
    <el-button v-else-if="pending(row)&&user.role==='MANAGER'" link type="primary" @click="open(row,true)">审核</el-button>
  </article>
  <el-empty v-if="!visible.length && !loading" description="暂无匹配单据"/>
 </div>
 <PageFooter :total="total" :current="current" @change="load"/>
 <el-dialog v-model="dialog" width="470px" :title="(review?'审核':form.id?'编辑':'新建')+label">
  <el-form label-position="top">
   <template v-if="review">
    <p>{{form.materialName}} × {{form.quantity}}　当前库存 {{selected?.quantity}}</p>
    <p v-if="apply">申请原因　{{form.applyReason || '未填写'}}</p>
    <el-form-item label="审核结果"><el-radio-group v-model="form.status">
     <el-radio value="通过">通过</el-radio><el-radio :value="apply?'未通过':'拒绝'">拒绝</el-radio>
    </el-radio-group></el-form-item>
    <el-form-item v-if="apply" label="审核意见"><el-input v-model="form.reviewComments" type="textarea"/></el-form-item>
   </template>
   <template v-else>
    <el-form-item label="物资"><el-select v-model="form.materialId" filterable remote :remote-method="search" @focus="search()" placeholder="搜索物资名称或编号">
     <el-option v-for="i in stock" :key="i.id" :value="i.id" :label="i.name+' · '+i.materialNumber+'（库存 '+i.quantity+'）'" :disabled="!inbound&&!i.quantity"/>
    </el-select></el-form-item>
    <el-form-item label="数量"><el-input-number v-model="form.quantity" :min="1" step-strictly/></el-form-item>
    <el-form-item v-if="inbound" label="有效期至"><el-date-picker v-model="form.expirationDate" value-format="YYYY-MM-DD"/></el-form-item>
    <template v-if="apply">
     <el-form-item label="紧急程度"><el-radio-group v-model="form.urgency"><el-radio value="普通">普通</el-radio><el-radio value="紧急">紧急</el-radio></el-radio-group></el-form-item>
     <el-form-item label="申请原因"><el-input type="textarea" v-model="form.applyReason" maxlength="200"/></el-form-item>
    </template>
    <small>{{apply?'待审核申请不占用库存，审核通过后扣减。':'单号由系统生成，审核通过后更新库存。'}}</small>
   </template>
  </el-form>
  <template #footer><el-button @click="dialog=false">取消</el-button><el-button type="primary" :loading="busy" @click="submit">{{review?'确认审核':'提交'}}</el-button></template>
 </el-dialog>
</section>
</template>
