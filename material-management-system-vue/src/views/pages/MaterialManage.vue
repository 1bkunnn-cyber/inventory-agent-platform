<script setup>
import {computed,onMounted,ref} from 'vue'
import {ElMessage,ElMessageBox} from 'element-plus'
import {Plus,Search,Refresh} from '@element-plus/icons-vue'
import {request,warning,dateText} from '@/plugins/inventory'
import {useUserStore} from '@/stores/user'
import {usePage,fetchPage} from '@/plugins/paging'
import PageFooter from '@/components/PageFooter.vue'
import {useRoute} from 'vue-router'
const initialKeyword=useRoute().query.keyword
const alerts=ref([]),low=ref(null)
const manager=useUserStore().user.role==='MANAGER'
const tab=ref('stock'), query=ref(typeof initialKeyword==='string'?initialKeyword:''),page=ref(1),itemId=ref(null)
const stock=ref([]),types=ref([]),houses=ref([]),entries=ref([]),balances=ref([])
const loading=ref(false),busy=ref(false),form=ref({}),dialog=ref(false),error=ref('')
const {records:visible,current,total,refresh,loading:searching,error:searchError}=usePage('/materials',()=>({keyword:query.value,lowStock:low.value}))
const onlyMismatch=ref(false), balanceQuery=ref(''), balancePage=ref(1)
const mismatches=computed(()=>balances.value.filter(i=>i.expected!==i.actual))
const discrepancies=computed(()=>mismatches.value.length)
const checked=computed(()=>(onlyMismatch.value?mismatches.value:balances.value)
 .filter(i=>i.name.toLowerCase().includes(balanceQuery.value.toLowerCase())))
const stats=computed(()=>[
 ['匹配物资',total.value],['本页正常',visible.value.filter(i=>i.quantity>0&&!i.lowStock).length],
 ['本页低库存',visible.value.filter(i=>i.quantity>0&&i.lowStock).length],
 ['本页缺货',visible.value.filter(i=>i.quantity===0).length]
])
const sourceName=row=>({INBOUND:'入库',OUTBOUND:'出库'}[row.sourceType]||row.sourceType)
const nameOf=(list,id)=>list.find(i=>i.id===id)?.name || id
let sequence=0, searchSequence=0
async function search(keyword=''){
 const id=++searchSequence
 try{
  const records=(await fetchPage('/materials',{keyword})).records
  if(id!==searchSequence)return
  const keep=stock.value.find(i=>i.id===itemId.value)
  stock.value=keep&&!records.some(i=>i.id===keep.id)?[keep,...records]:records
 }catch(e){ElMessage.error(e.message)}
}
async function load(){
 const id=++sequence
 loading.value=true
 error.value=''
 try{
  if(tab.value==='ledger'){
   if(!houses.value.length)houses.value=await request('/warehouses')
   if(!stock.value.length)await search()
   const result=await request('/materials/ledger?page='+page.value+'&size=20'+(itemId.value?'&materialId='+itemId.value:''))
   if(id===sequence)entries.value=result
  }else if(tab.value==='alerts'){
   const rows=await request('/warehouses/alerts')
   if(id===sequence)alerts.value=rows
  }else if(tab.value==='balance'){
   const rows=await request('/materials/reconciliation')
   if(id===sequence){balances.value=rows;balancePage.value=1}
  }else{
   await refresh()
  }
 }catch(e){if(id===sequence)error.value=e.message}
 finally{if(id===sequence)loading.value=false}
}
function ledger(id){
 const material=visible.value.find(i=>i.id===id)||balances.value.find(i=>i.id===id)||alerts.value.find(i=>i.materialId===id)
 if(material)stock.value=[{...material,id}]
 else stock.value=[]
 itemId.value=id
 tab.value='ledger'
 page.value=1
 load()
}
async function edit(row){
 try{[types.value,houses.value]=await Promise.all([request('/material-types'),request('/warehouses')])}
 catch(e){return ElMessage.error(e.message)}
 if(row)form.value={...row}
 else{
   try{form.value={materialNumber:await request('/materials/next-number'),status:'AVAILABLE'}}
   catch(e){return ElMessage.error(e.message)}
 }
 dialog.value=true
}
async function save(){
 if(busy.value)return
 const {id,name,materialNumber,typeId,warehouseId,status}=form.value
 if(!name||!materialNumber||!typeId||!warehouseId)return ElMessage.warning('请填写完整物资资料')
 busy.value=true
 try{
   await request('/materials',id?'put':'post',{id,name,materialNumber,typeId,warehouseId,status})
   dialog.value=false
   ElMessage.success('物资资料已保存')
   await load()
 }catch(e){ElMessage.error(e.message)}
 finally{busy.value=false}
}
async function remove(row){
 if(!await ElMessageBox.confirm('确认删除物资「'+row.name+'」？','删除确认').catch(()=>false))return
 try{await request('/materials/'+row.id,'delete');await load()}
 catch(e){ElMessage.error(e.message)}
}
onMounted(load)
</script>
<template>
<section v-loading="loading||searching" class="panel stock-book">
 <div class="tools">
  <el-radio-group v-model="tab" @change="load">
   <el-radio-button value="stock">物资资料</el-radio-button>
   <el-radio-button v-if="manager" value="ledger">库存流水</el-radio-button>
   <el-radio-button v-if="manager" value="balance">库存对账</el-radio-button>
   <el-radio-button v-if="manager" value="alerts">历史告警</el-radio-button>
  </el-radio-group>
  <el-button :icon="Refresh" @click="load">刷新</el-button>
  <el-button v-if="tab==='stock' && manager" type="primary" :icon="Plus" @click="edit()">新增物资</el-button>
 </div>
 <dl v-if="tab==='stock'&&!searchError" class="totals">
  <div v-for="[label,value] in stats" :key="label"><dt>{{label}}</dt><dd>{{value}}</dd></div>
 </dl>
 <div v-if="tab==='stock'||tab==='ledger'" class="tools">
  <el-input v-if="tab==='stock'" v-model.trim="query" :prefix-icon="Search" clearable placeholder="搜索物资名称或编号"/>
  <el-select v-if="tab==='stock'" v-model="low" clearable placeholder="全部库存" style="width:120px">
    <el-option label="库存预警" :value="true"/><el-option label="库存正常" :value="false"/>
  </el-select>
  <el-select v-if="tab==='ledger'" v-model="itemId" placeholder="全部物资" clearable filterable remote :remote-method="search" @focus="search()" style="width:200px" @change="page=1;load()">
   <el-option v-for="i in stock" :key="i.id" :value="i.id" :label="i.name+' · '+(i.materialNumber||'#'+i.id)"/>
  </el-select>
  <el-button v-if="tab==='stock'&&(query||low!=null)" text type="primary" @click="query='';low=null">清空筛选</el-button>
  <el-button v-if="tab==='ledger'&&itemId" text type="primary" @click="itemId=null;page=1;load()">查看全部流水</el-button>
 </div>
 <el-alert v-if="error" type="error" :title="error" :closable="false"/>
 <el-alert v-if="tab==='stock'&&searchError" :title="searchError" type="error" :closable="false"/>
 <el-table class="desktop-list" v-if="tab==='stock'" :data="visible" empty-text="暂无匹配物资">
  <el-table-column label="物资 / 编号" min-width="168"><template #default="{row}">
   <b>{{row.name}}</b><small class="code">{{row.materialNumber}}</small>
   <router-link :to="{path:'/stock-analysis',query:{keyword:row.materialNumber}}">查看补货分析</router-link>
  </template></el-table-column>
  <el-table-column label="分类" min-width="104"><template #default="{row}">{{row.typeName||row.typeId}}</template></el-table-column>
  <el-table-column label="仓库" min-width="130"><template #default="{row}">{{row.warehouseName||row.warehouseId}}</template></el-table-column>
  <el-table-column prop="quantity" label="当前库存" width="98"/>
  <el-table-column label="库存状态" width="102"><template #default="{row}"><el-tag :type="!row.quantity?'danger':row.lowStock?'warning':'success'">{{warning(row)}}</el-tag></template></el-table-column>
  <el-table-column v-if="manager" label="操作" fixed="right" width="162"><template #default="{row}">
    <el-button type="primary" link @click="ledger(row.id)">流水</el-button>
    <el-button type="primary" link @click="edit(row)">编辑</el-button>
    <el-button type="danger" link :disabled="row.quantity!==0" @click="remove(row)">删除</el-button>
  </template></el-table-column>
 </el-table>
 <template v-if="tab==='stock'">
  <div class="phone-list">
   <article class="phone-item" v-for="row in visible" :key="row.id">
    <div><b>{{row.name}} · {{row.quantity}}</b><el-tag :type="!row.quantity?'danger':row.lowStock?'warning':'success'">{{warning(row)}}</el-tag></div>
    <small>{{row.materialNumber}} · {{row.typeName}} · {{row.warehouseName}}</small>
    <router-link :to="{path:'/stock-analysis',query:{keyword:row.materialNumber}}">查看补货分析</router-link>
    <template v-if="manager">
     <el-button type="primary" link @click="ledger(row.id)">流水</el-button>
     <el-button type="primary" link @click="edit(row)">编辑</el-button>
     <el-button type="danger" link :disabled="row.quantity!==0" @click="remove(row)">删除</el-button>
    </template>
   </article>
   <el-empty v-if="!visible.length&&!searching" description="暂无匹配物资"/>
  </div>
  <PageFooter :total="total" :current="current" @change="refresh"/>
 </template>
 <template v-if="tab==='alerts'&&!error">
  <el-alert type="info" :closable="false" title="显示最近 100 条低库存告警。库存量为告警处理时的快照，当前库存请查看物资资料。"/>
  <el-table :data="alerts" empty-text="暂无告警记录">
   <el-table-column label="告警时间" width="166"><template #default="{row}">{{dateText(row.createdAt)}}</template></el-table-column>
   <el-table-column prop="name" label="物资名称" min-width="130"/>
   <el-table-column label="告警时库存" width="116"><template #default="{row}"><el-tag type="warning">{{row.quantity}}</el-tag></template></el-table-column>
   <el-table-column prop="threshold" label="阈值" width="76"/>
   <el-table-column prop="movementId" label="流水 ID" width="96"/>
   <el-table-column label="操作" width="125" fixed="right"><template #default="{row}">
    <el-button link type="primary" @click="ledger(row.materialId)">流水</el-button>
    <el-button link type="primary" @click="$router.push({path:'/assistant',query:{materialId:row.materialId,name:row.name,movementId:row.movementId}})">调查</el-button>
   </template></el-table-column>
  </el-table>
 </template>
 <template v-if="tab==='ledger'&&!error">
  <el-table :data="entries" empty-text="暂无库存流水">
   <el-table-column prop="id" label="流水 ID" width="90"/>
   <el-table-column label="入账时间" width="170"><template #default="{row}">{{dateText(row.createdAt)}}</template></el-table-column>
   <el-table-column prop="name" label="物资名称" min-width="145"/>
   <el-table-column label="仓库" min-width="124"><template #default="{row}">{{nameOf(houses,row.warehouseId)}}</template></el-table-column>
   <el-table-column label="来源单据" min-width="110"><template #default="{row}">{{sourceName(row)}} #{{row.sourceId}}</template></el-table-column>
   <el-table-column label="变动量" width="100"><template #default="{row}"><el-tag :type="row.delta>0?'success':'warning'">{{row.delta>0?'+':''}}{{row.delta}}</el-tag></template></el-table-column>
   <el-table-column prop="actorId" label="操作人 ID" width="110"/>
  </el-table>
  <p><el-button :disabled="page===1" @click="page--;load()">上一页</el-button>　第 {{page}} 页　<el-button :disabled="entries.length<20" @click="page++;load()">下一页</el-button></p>
 </template>
 <template v-if="tab==='balance'&&!error&&!loading">
  <el-alert :type="discrepancies?'warning':'success'" :title="'共核对 '+balances.length+' 种物资，发现 '+discrepancies+' 项差异'" :closable="false"/>
  <div class="tools reconciliation">
   <el-input v-model.trim="balanceQuery" clearable :prefix-icon="Search" placeholder="在对账结果中查找物资" @input="balancePage=1"/>
   <el-switch v-model="onlyMismatch" active-text="只看差异" @change="balancePage=1"/>
  </div>
  <el-table :data="checked.slice((balancePage-1)*20,balancePage*20)" :empty-text="onlyMismatch?'未找到匹配的差异':'暂无匹配的对账记录'">
   <el-table-column prop="name" label="物资名称" min-width="146"/>
   <el-table-column prop="opening" label="期初库存" min-width="96"/>
   <el-table-column prop="delta" label="累计变动" min-width="96"/>
   <el-table-column prop="expected" label="应有库存" min-width="96"/>
   <el-table-column prop="actual" label="当前库存" min-width="96"/>
   <el-table-column label="核对结果" width="106"><template #default="{row}"><el-tag :type="row.expected===row.actual?'success':'danger'">{{row.expected===row.actual?'一致':'差异 '+(row.actual-row.expected)}}</el-tag></template></el-table-column>
   <el-table-column label="操作" fixed="right" width="80"><template #default="{row}"><el-button link type="primary" @click="ledger(row.id)">流水</el-button></template></el-table-column>
  </el-table>
  <PageFooter :total="checked.length" :current="balancePage" @change="balancePage=$event"/>
 </template>
 <el-dialog v-model="dialog" width="460px" :title="form.id?'编辑物资':'新增物资'">
  <el-form label-position="top">
   <el-form-item label="物资编号"><el-input v-model.trim="form.materialNumber" maxlength="10"/></el-form-item>
   <el-form-item label="物资名称"><el-input v-model.trim="form.name" maxlength="50"/></el-form-item>
   <el-form-item label="分类"><el-select v-model="form.typeId"><el-option v-for="i in types" :key="i.id" :value="i.id" :label="i.name"/></el-select></el-form-item>
   <el-form-item label="仓库"><el-select v-model="form.warehouseId" :disabled="!!form.quantity"><el-option v-for="i in houses" :key="i.id" :value="i.id" :label="i.name"/></el-select></el-form-item>
   <small>新物资初始库存为零。请通过出入库单调整库存。</small>
  </el-form>
  <template #footer><el-button @click="dialog=false">取消</el-button><el-button type="primary" :loading="busy" @click="save">保存</el-button></template>
 </el-dialog>
</section>
</template>
<style scoped>
.stock-book{font-variant-numeric:tabular-nums}
.stock-book .el-radio-group{margin-right:auto;row-gap:6px}
.stock-book .tools>.el-button+.el-button{margin-left:0}
.totals{display:grid;grid-template-columns:repeat(4,1fr);margin:0 0 22px;gap:10px}
.totals div{padding:15px 18px;background:#f3f7f8;border-radius:10px}
.totals div:first-child{background:#087f73;color:white}
.totals dt{font-size:13px;opacity:.9}
.totals dd{margin:6px 0 0;font:600 26px system-ui}
.totals div:nth-child(3) dd{color:#9d5c0c}
.totals div:last-child dd{color:#b4423c}
.code{display:block;color:#647d86;font:12px/1.6 monospace}
.stock-book b{color:#143342}
.reconciliation{margin-top:18px}
@media(max-width:700px){
 .totals{grid-template-columns:1fr 1fr}
 .totals div{padding:10px 14px}
 .stock-book :deep(.el-radio-button__inner){padding:9px 7px;font-size:12px}
 .stock-book .tools .el-input{max-width:none}
}
</style>
