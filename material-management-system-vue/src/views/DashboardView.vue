<script setup>
import {ref,computed,onMounted} from 'vue'
import {Box,Tickets,Warning,Clock,Refresh,Plus} from '@element-plus/icons-vue'
import {warning,pending,dateText} from '@/plugins/inventory'
import {fetchPage} from '@/plugins/paging'
import {useUserStore} from '@/stores/user'
const user=useUserStore().user
const staff=user.role==='EMPLOYEE'
const alerts=ref([]), apps=ref([]), loading=ref(false), error=ref(''), time=ref('')
const counts=ref({})
const metrics=computed(()=>[
 ['物资种类',counts.value.stock,Box,'#275ee9'],
 ['库存预警',counts.value.alerts,Warning,'#de6038'],
 [staff?'我的申请':'领用申请',counts.value.apps,Tickets,'#008978'],
 ['待审核申请',counts.value.pending,Clock,'#ce8100']
])
async function load(){
 loading.value=true
 error.value=''
 try{
   const [stock,low,applications,waiting]=await Promise.all([
     fetchPage('/materials',{},1,1),
     fetchPage('/materials',{lowStock:true},1,6),
     fetchPage('/material-applications',{},1,7),
     fetchPage('/material-applications',{status:'待审核'},1,1)
   ])
   counts.value={stock:stock.total,alerts:low.total,apps:applications.total,pending:waiting.total}
   alerts.value=low.records
   apps.value=applications.records
   time.value=new Date().toLocaleTimeString('zh-CN')
 }catch(e){error.value=e.message}
 finally{loading.value=false}
}
onMounted(load)
</script>
<template>
<div v-loading="loading">
 <div class="overview">
  <svg viewBox="0 0 370 180" aria-hidden="true"><defs>
   <pattern id="floor" width="68" height="34" patternUnits="userSpaceOnUse"><path d="M0 17 34 0l34 17-34 17Z" fill="none" stroke="#90f5d8" stroke-opacity=".22"/></pattern>
   <g id="crate"><path fill="#9de6ce" d="M0 0 34-17 68 0 34 17Z"/><path fill="#2d9b90" d="M0 0v34l34 17V17Z"/><path fill="#57c1aa" d="M34 17v34l34-17V0Z"/><path d="m17-8 34 17v11" fill="none" stroke="#e3fff1" stroke-width="6"/><path d="m6 22 13 6m-13-2 8 4" stroke="white"/></g>
  </defs><rect width="370" height="180" fill="url(#floor)"/><path d="M0 85 68 119l68-34 68 34 68-34 68 34" stroke="#7ce9c2" stroke-width="2" fill="none" stroke-dasharray="5 4"/>
  <use href="#crate" x="170" y="51"/><use href="#crate" x="204" y="68"/><use href="#crate" x="136" y="68"/><use href="#crate" x="170" y="85"/><use href="#crate" x="170" y="51"/><use href="#crate" x="68" y="102"/><use href="#crate" x="272" y="34"/></svg>
  <small>库存运营　/　示范中心</small><h2>库存概览</h2>
  <p v-if="time">当前有 {{counts.pending}} 条待审核申请，{{counts.alerts}} 种物资触发库存预警。</p>
  <div class="tools">
  <el-button type="primary" :icon="Plus" @click="$router.push('/application-manage?create=1')">新建申请</el-button>
  <el-button @click="$router.push('/assistant')">物资助手</el-button>
  </div>
 </div>
 <div class="tools sync">
  <span v-if="time">数据更新于 {{time}}</span>
  <el-button :icon="Refresh" @click="load">刷新</el-button>
 </div>
 <el-alert v-if="error" :title="error" type="error" :closable="false"/>
 <template v-else-if="time">
 <div class="cards">
  <div v-for="[name,value,icon,color] in metrics" :key="name" class="panel">
   <el-icon :style="{color,background:color+'12'}"><component :is="icon"/></el-icon>
   <span>{{name}}</span><b>{{value}}</b>
  </div>
 </div>
 <div class="columns">
  <section class="panel">
   <div class="tools"><h3>{{staff?'我的申请':'近期领用申请'}}</h3><router-link to="/application-manage">查看全部 →</router-link></div>
   <el-table class="desktop-list" :data="apps" empty-text="暂无申请">
    <el-table-column prop="materialName" label="物资" min-width="115"/>
    <el-table-column prop="quantity" label="数量" width="62"/>
    <el-table-column v-if="!staff" prop="applicantName" label="申请人" min-width="85"/>
    <el-table-column label="提交时间" width="152"><template #default="{row}">{{dateText(row.createTime)}}</template></el-table-column>
    <el-table-column label="状态" width="90"><template #default="{row}"><el-tag :type="pending(row)?'warning':row.status==='通过'?'success':'danger'">{{row.status}}</el-tag></template></el-table-column>
   </el-table>
   <div class="phone-list">
    <div class="line" v-for="row in apps" :key="row.id">
     <div>{{row.materialName}} × {{row.quantity}}<small>{{dateText(row.createTime)}} · {{row.applicantName}}</small></div>
     <el-tag :type="pending(row)?'warning':row.status==='通过'?'success':'danger'">{{row.status}}</el-tag>
    </div>
    <el-empty v-if="!apps.length" description="暂无申请"/>
   </div>
  </section>
  <section class="panel">
   <div class="tools"><h3>库存预警</h3><router-link v-if="!staff" to="/material-manage">库存台账 →</router-link></div>
   <div class="legend">按库存从低到高 · 共 {{counts.alerts}} 项</div>
   <div v-for="item in alerts" :key="item.id" class="line">
    <div>{{item.name}}<small>{{item.materialNumber}}</small></div>
    <b>{{item.quantity}}</b><el-tag :type="item.quantity?'warning':'danger'">{{warning(item)}}</el-tag>
    <el-button v-if="user.role==='MANAGER'" link type="primary" @click="$router.push({path:'/assistant',query:{materialId:item.id,name:item.name}})">调查</el-button>
   </div>
   <el-empty v-if="!alerts.length" description="暂无库存预警"/>
  </section>
 </div>
 </template>
</div>
</template>
<style scoped>
.cards,.columns{display:grid;grid-template-columns:repeat(4,1fr);gap:18px;margin-bottom:22px}
.columns{grid-template-columns:minmax(0,1.9fr) minmax(290px,1fr)}
.overview{background:linear-gradient(115deg,#102735,#13464a 70%,#135953);padding:24px 30px;color:white;position:relative;isolation:isolate;overflow:hidden;border-radius:18px}
.overview svg{height:115%;position:absolute;right:0;top:-5%;z-index:-1;mask-image:linear-gradient(90deg,transparent,black 26%)}
.overview small{color:#87dfc8;letter-spacing:2px;margin:0}
.overview h2{font-size:28px;margin:10px 0 5px}
.overview p{color:#d1e5e5;margin:0 0 20px}
.overview .tools{margin:0}.overview .el-button{margin:0;border:none;height:36px}
.overview .el-button--primary{background:#8eedcd;color:#103c37}
.sync{justify-content:flex-end;margin:12px 0;font-size:12px}
.sync .el-button{border:none;background:none;color:#087f73;padding:0}
@media(max-width:730px){.overview{padding:20px}.overview svg{opacity:.22;right:-110px}.overview p{max-width:230px;line-height:1.65}}
.cards b{display:block;font-size:32px;margin-top:10px}
.cards .el-icon{float:right;padding:11px;border-radius:12px;font-size:23px}
span,small,.legend{color:#64758e}
.tools a{color:#265ee8}
.line,.legend{display:flex;gap:10px;align-items:center;border-bottom:1px solid #edf0f6;padding:13px 0}
.legend{background:#f6f8fc;padding:15px 12px}
.line div{margin-right:auto}
small{display:block;margin-top:5px}
@media(max-width:1160px){.columns{grid-template-columns:1fr}.cards{grid-template-columns:repeat(2,1fr)}}
@media(max-width:580px){.cards{gap:9px}.cards .el-icon{font-size:16px;padding:6px}.cards b{font-size:25px}}
</style>
