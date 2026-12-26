<script setup lang="ts">
import {ref,computed,watch,onMounted} from 'vue'
import {useMaterialStore,type Material} from '@/stores/material'
import {useMaterialOutboundStore,type MaterialOutbound} from '@/stores/outbound'

const inventory=useMaterialStore(), issues=useMaterialOutboundStore()
const snapshot=ref<{materials:Material[],movements:MaterialOutbound[],time:number}>()
const loading=ref(false), failed=ref(false), query=ref(''), warehouse=ref<number|''>('')
const page=ref(1), risk=ref(0), horizon=ref(30)
const buckets=['全部物资','紧急','预警','关注','充足','缺少记录']
const limits=['当前范围','≤ 3 天','> 3 至 7 天','> 7 至 30 天','超过 30 天','近 30 天无出库']
const colors=['#143947','#bc4138','#ac5a08','#426aa2','#08796e','#667786']
const warehouses=computed(()=>new Map(snapshot.value?.materials.map(m=>[m.warehouseId,m.warehouseName])))
async function refresh(){
  if(loading.value)return
  loading.value=true
  failed.value=false
  try{
    const [materials,movements]=await Promise.all([inventory.fetchMaterials(),issues.fetchOutbounds()])
    snapshot.value={materials,movements,time:Date.now()}
    if(warehouse.value!==''&&!warehouses.value.has(warehouse.value))warehouse.value=''
  }catch{failed.value=true}
  finally{loading.value=false}
}
onMounted(refresh)
const rows=computed(()=>{
  const data=snapshot.value
  if(!data)return []
  const sums=new Map<number,number>()
  for(const item of data.movements){
    const age=data.time-Date.parse(item.outboundTime)
    if(item.materialId==null||!(age>=0&&age<=30*86400000)||!['通过','APPROVED'].includes(item.status))continue
    sums.set(item.materialId,(sums.get(item.materialId)||0)+item.quantity)
  }
  return data.materials.map(m=>{
    const total=sums.get(m.id)||0
    const days=m.quantity<=0?0:total?m.quantity*30/total:Infinity
    const group=days<=3?1:days<=7?2:days<=30?3:total?4:5
    return {...m,total,days,group}
  }).sort((a,b)=>a.days-b.days||a.id-b.id)
})
const scoped=computed(()=>{
  const term=query.value.trim().toLowerCase()
  return rows.value.filter(m=>(warehouse.value===''||m.warehouseId===warehouse.value)
    &&[m.name,m.materialNumber].some(s=>s?.toLowerCase().includes(term)))
})
const counts=computed(()=>{
  const result=buckets.map(()=>0)
  for(const m of scoped.value){result[0]++;result[m.group]++}
  return result
})
const filtered=computed(()=>scoped.value.filter(m=>!risk.value||m.group===risk.value))
watch(filtered,()=>{page.value=1})
function clear(){query.value='';warehouse.value='';risk.value=0}
</script>

<template>
<div class="analysis panel" v-loading="loading">
  <div class="line">
    <div><h2>库存覆盖与补货</h2><small>按近 30 天已审核通过的出库量估算 · 不含在途采购</small></div>
    <div class="line"><small v-if="snapshot">更新于 {{ new Date(snapshot.time).toLocaleTimeString() }}</small>
      <el-button @click="refresh" :loading="loading">刷新数据</el-button></div>
  </div>
  <el-alert v-if="failed" type="error" :closable="false" :title="snapshot?'刷新失败，仍显示上次数据':'加载失败，请点击刷新数据重试'"/>
  <template v-if="snapshot">
    <div class="tools">
      <el-input v-model="query" clearable placeholder="查找物资名称或编号" aria-label="查找物资"/>
      <select v-model="warehouse" aria-label="分析仓库"><option value="">全部仓库</option>
        <option v-for="[id,name] in warehouses" :key="id" :value="id">{{ name || '未分配仓库' }}</option>
      </select>
      <el-button text @click="clear">重置筛选</el-button>
    </div>
    <div class="buckets">
      <button v-for="(name,i) in buckets" :key="name" :aria-pressed="risk===i" @click="risk=i" :style="{'--tone':colors[i]}">
        {{ name }}<strong>{{ counts[i] }}</strong><small>{{ limits[i] }}</small>
      </button>
    </div>
    <div class="line"><h3>补货清单 · {{ filtered.length }} 项</h3>
      <label>目标覆盖 <select v-model="horizon" aria-label="目标覆盖天数">
        <option v-for="n in [7,14,30,60]" :key="n" :value="n">{{ n }} 天</option>
      </select></label>
    </div>
    <div class="head"><span>物资 / 仓库</span><span>现存量</span><span>30 天出库</span><span>预计覆盖</span><span>建议补货</span></div>
    <article v-for="m in filtered.slice((page-1)*20,page*20)" :key="m.id" :style="{'--tone':colors[m.group]}">
      <div><b>{{ m.name }}</b><small>{{ m.materialNumber }} · {{ m.warehouseName }}</small></div>
      <div><em>现存量</em>{{ m.quantity }}</div>
      <div><em>30 天出库</em>{{ m.total }}</div>
      <div class="meter">{{ buckets[m.group] }} {{ Number.isFinite(m.days) ? (m.days>0 && m.days<0.1?'不足 0.1':+m.days.toFixed(1))+' 天' : '' }}
        <div v-if="m.total"><i :style="{width:Math.min(100,m.days/horizon*100)+'%'}"/></div>
      </div>
      <b><em>建议补货</em>{{ m.total ? Math.max(0,Math.ceil(m.total*horizon/30)-m.quantity) : '需核实' }}</b>
    </article>
    <el-empty v-if="!filtered.length" :description="rows.length?'没有匹配的物资':'暂无库存资料'"/>
    <el-pagination v-if="filtered.length>20" v-model:current-page="page" :page-size="20" :total="filtered.length" :pager-count="5" layout="prev,pager,next"/>
    <small>日均出库量乘以目标天数向上取整，再扣除现存量，最低为零。无出库记录时需人工核实。零库存优先列为紧急。</small>
  </template>
</div>
</template>

<style scoped>
.analysis{display:grid;gap:20px;grid-template-columns:minmax(0,1fr);font-size:14px;font-variant-numeric:tabular-nums}
.line,.tools{display:flex;align-items:center;gap:12px;flex-wrap:wrap}
.line{justify-content:space-between}
h2,h3{margin:0}
small{display:block;color:#5c7280;line-height:1.6;margin-top:4px;font-size:12px}
.tools .el-input{max-width:300px}
select{background:white;color:inherit;padding:8px 12px;border:1px solid #d5e1e5;border-radius:8px;max-width:100%}
.buckets{display:grid;grid-template-columns:repeat(6,1fr);gap:8px}
.buckets button{text-align:left;border-radius:12px;padding:14px;background:#f5f8f9;border:1px solid transparent;color:inherit;cursor:pointer}
.buckets button:hover,.buckets button[aria-pressed=true]{border-color:var(--tone);background:white}
strong{display:block;font-size:26px;color:var(--tone);margin-top:6px}
.head,article{display:grid;grid-template-columns:2fr 1fr 1fr 1.4fr 1fr;align-items:center;gap:12px;padding:14px;margin-bottom:-20px;overflow-wrap:anywhere}
.head{background:#f2f7f8;color:#506876;font-size:13px;border-radius:8px}
article{border-bottom:1px solid #e2ebee}
article:last-of-type{margin-bottom:0}
.meter{color:var(--tone);font-weight:600}
.meter div{height:5px;background:#edf1f3;max-width:120px;margin-top:6px;border-radius:4px}
i{display:block;background:var(--tone);height:100%;border-radius:4px}
em{display:none}
@media(max-width:1150px){.buckets{grid-template-columns:repeat(3,1fr)}}
@media(max-width:760px){
.buckets{grid-template-columns:repeat(2,1fr)}
.head{display:none}
article{grid-template-columns:repeat(3,1fr);padding:14px 0}
article>div:first-child,.meter{grid-column:1/-1}
.meter{grid-row:2}
em{display:block;font-style:normal;color:#5c7280;font-size:12px;margin-bottom:4px}
}
</style>
