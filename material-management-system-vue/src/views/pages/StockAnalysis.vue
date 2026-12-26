<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import api from '@/plugins/axios'
import { useUserStore } from '@/stores/user'

interface AnalysisRow {
  id: number
  name: string
  materialNumber: string
  warehouseName: string
  quantity: number
  total: number
  group: number
}
interface Report {
  asOf: string
  counts: number[]
  records: AnalysisRow[]
  trend: {date: string, quantity: number}[]
}

const account = useUserStore()
const route = useRoute()
const routeKeyword = () => typeof route.query.keyword === 'string' ? route.query.keyword.slice(0,100) : ''
const query = ref(routeKeyword())
const warehouse = ref<number | ''>('')
const warehouses = ref<{id: number, name: string}[]>([])
const warehouseError = ref(false)
const page = ref(1), risk = ref(0), horizon = ref(30)
const loading = ref(false), failed = ref(false)
const snapshot = ref<Report>()
const updated = ref('')
const buckets = ['全部物资','紧急','预警','关注','充足','缺少记录']
const limits = ['当前范围','≤ 3 天','> 3 至 7 天','> 7 至 30 天','超过 30 天','近 30 天无出库']
const colors = ['#143947','#bc4138','#ac5a08','#426aa2','#08796e','#667786']

const rows = computed(() => snapshot.value?.records.map(m => ({
  ...m, days: m.quantity <= 0 ? 0 : m.total ? m.quantity*30/m.total : Infinity
})) ?? [])
const matched = computed(() => snapshot.value?.counts[risk.value] ?? 0)
const period = ref(31)
const selectedDate = ref('')
const days = computed(() => snapshot.value?.trend.slice(-period.value) ?? [])
const peak = computed(() => Math.max(0,...days.value.map(d => d.quantity)))
const total = computed(() => days.value.reduce((sum,d) => sum+d.quantity,0))
const selected = computed(() => days.value.find(d => d.date === selectedDate.value) ?? days.value[days.value.length-1])
function move(event: KeyboardEvent, step: number) {
  const target = event.currentTarget as HTMLButtonElement
  const sibling = step < 0 ? target.previousElementSibling : target.nextElementSibling
  if (sibling instanceof HTMLButtonElement) sibling.focus()
}

let active: AbortController | undefined
let directory: AbortController | undefined
let delayed: ReturnType<typeof setTimeout> | undefined
async function loadWarehouses() {
  directory?.abort()
  const controller = directory = new AbortController()
  try {
    const {data} = await api.get('/warehouses',{signal:controller.signal})
    if (controller.signal.aborted) return
    if (data.code !== 200 || !Array.isArray(data.data)) throw Error()
    warehouses.value = data.data
    warehouseError.value = false
  } catch {
    if (!controller.signal.aborted) warehouseError.value = true
  }
}
async function refresh() {
  clearTimeout(delayed)
  active?.abort()
  const controller = active = new AbortController()
  loading.value = true
  failed.value = false
  const params = {
    keyword:query.value.trim() || undefined, warehouseId:warehouse.value || undefined,
    risk:risk.value, page:page.value
  }
  try {
    const {data} = await api.get('/materials/analysis',{params,signal:controller.signal})
    if (controller.signal.aborted) return
    if (data.code !== 200 || data.data?.counts?.length !== buckets.length ||
        !Array.isArray(data.data.records) || !Array.isArray(data.data.trend)) throw Error()
    const lastPage = Math.max(1,Math.ceil(data.data.counts[risk.value]/20))
    if (page.value > lastPage) {
      page.value = lastPage
      return
    }
    snapshot.value = data.data
    updated.value = new Date().toLocaleTimeString()
  } catch {
    if (!controller.signal.aborted) {
      snapshot.value = undefined
      failed.value = true
    }
  } finally {
    if (!controller.signal.aborted) loading.value = false
  }
}

watch(() => route.query.keyword,() => { query.value = routeKeyword() })
watch([query,warehouse,risk],() => { page.value = 1 },{flush:'sync'})
watch([query,warehouse,risk,page],([term,id,group],[previous,oldId,oldGroup]) => {
  active?.abort()
  clearTimeout(delayed)
  loading.value = true
  if (term !== previous && id === oldId && group === oldGroup) delayed = setTimeout(refresh,250)
  else refresh()
})
function clear() { query.value = ''; warehouse.value = ''; risk.value = 0; page.value = 1 }
onMounted(() => { loadWarehouses(); refresh() })
onBeforeUnmount(() => { clearTimeout(delayed); active?.abort(); directory?.abort() })
</script>

<template>
<div class="analysis panel" :aria-busy="loading">
  <div class="line">
    <div><h2>库存覆盖与补货</h2><small>近 30 天已审核通过的出库量 · 不含在途采购</small></div>
    <div class="line"><small v-if="snapshot">更新于 {{ updated }}</small>
      <el-button @click="refresh" :loading="loading">刷新数据</el-button></div>
  </div>
  <el-alert v-if="account.user?.role==='ADMIN'" type="warning" :closable="false"
    title="仅统计你本人经办的出库记录。预测未覆盖其他人的出库需求，采购前请向审核员核实。"/>
  <div class="tools">
    <el-input v-model="query" clearable maxlength="100" placeholder="查找物资名称或编号" aria-label="查找物资" @keyup.enter="refresh"/>
    <select v-model="warehouse" aria-label="分析仓库"><option value="">全部仓库</option>
      <option v-for="w in warehouses" :key="w.id" :value="w.id">{{ w.name }}</option>
    </select>
    <el-button text @click="clear">重置筛选</el-button>
    <el-button v-if="warehouseError" link type="danger" @click="loadWarehouses">仓库加载失败，重试</el-button>
  </div>
  <el-alert v-if="failed" type="error" :closable="false" title="加载失败，请点击刷新数据重试"/>
  <el-skeleton v-if="loading && !snapshot" :rows="6" animated/>
  <template v-if="snapshot">
    <div class="buckets" role="group" aria-label="筛选补货清单">
      <button v-for="(name,i) in buckets" :key="name" :aria-pressed="risk===i" @click="risk=i" :style="{'--tone':colors[i]}">
        {{ name }}<strong>{{ snapshot.counts[i] }}</strong><small>{{ limits[i] }}</small>
      </button>
    </div>
    <section v-if="days.length" class="trend" aria-label="每日出库趋势">
      <div class="line">
        <h3>出库趋势 <span>{{ days.length }} 个日期合计 <b>{{ total.toLocaleString() }}</b></span></h3>
        <div class="period" role="group" aria-label="趋势区间">
          <button v-for="n in [7,31]" :key="n" :aria-pressed="period===n" @click="period=n">{{ n===7?'近 7 天':'完整区间' }}</button>
        </div>
      </div>
      <div class="line">
        <div class="day-readout" aria-live="polite" v-if="selected">{{ selected.date }} · 出库 <b>{{ selected.quantity.toLocaleString() }}</b></div>
        <small>{{ peak?'单日峰值 '+peak.toLocaleString():'该区间暂无出库' }}</small>
        <router-link v-if="selected && selected.quantity && !loading" :to="{path:'/material-outbound-manage',query:{issueDay:selected.date,asOf:snapshot.asOf,warehouseId:warehouse||undefined,keyword:query.trim()||undefined}}">查看当日出库单 →</router-link>
      </div>
      <div class="trend-bars" role="group" aria-label="选择日期查看当日出库量">
        <button v-for="d in days" :key="d.date" type="button"
          :aria-label="d.date+' 出库 '+d.quantity" :aria-pressed="selected?.date===d.date"
          :tabindex="selected?.date===d.date?0:-1"
          @focus="selectedDate=d.date" @click="selectedDate=d.date"
          @keydown.left.prevent="move($event,-1)" @keydown.right.prevent="move($event,1)">
          <i :style="{height:(peak?d.quantity/peak*100:0)+'%'}" :class="{zero:!d.quantity}"/>
        </button>
      </div>
      <div class="axis"><span>{{ days[0].date.slice(5) }}</span><span>{{ days[Math.floor(days.length/2)].date.slice(5) }}</span><span>{{ days[days.length-1].date.slice(5) }}</span></div>
      <small>点击柱形或用左右键查看每日出库量。完整区间按最近 30 × 24 小时统计，首尾日期可能不足全天。风险筛选仅影响下方清单。</small>
    </section>
    <div class="line"><h3 aria-live="polite">{{ loading ? '正在更新补货清单…' : '补货清单 · '+matched+' 项' }}</h3>
      <label>目标覆盖 <select v-model="horizon" aria-label="目标覆盖天数">
        <option v-for="n in [7,14,30,60]" :key="n" :value="n">{{ n }} 天</option>
      </select></label>
    </div>
    <div class="results" v-loading="loading">
      <div class="head"><span>物资 / 仓库</span><span>现存量</span><span>30 天出库</span><span>预计覆盖</span><span>建议补货</span><span>操作</span></div>
      <article v-for="m in rows" :key="m.id" :style="{'--tone':colors[m.group]}">
        <div><b>{{ m.name }}</b><small>{{ m.materialNumber }} · {{ m.warehouseName }}</small></div>
        <div><em>现存量</em>{{ m.quantity }}</div>
        <div><em>30 天出库</em>{{ m.total }}</div>
        <div class="meter">{{ buckets[m.group] }} {{ Number.isFinite(m.days) ? (m.days>0 && m.days<0.1?'不足 0.1':+m.days.toFixed(1))+' 天' : '' }}
          <div v-if="m.total"><i :style="{width:Math.min(100,m.days/horizon*100)+'%'}"/></div>
        </div>
        <b><em>建议补货</em>{{ m.total ? Math.max(0,Math.ceil(m.total*horizon/30)-m.quantity) : '需核实' }}</b>
        <router-link :to="{path:'/material-manage',query:{keyword:m.materialNumber}}">查看台账</router-link>
      </article>
      <el-empty v-if="!matched" :description="risk || warehouse!=='' || query.trim()?'没有匹配的物资':'暂无库存资料'"/>
    </div>
    <el-pagination v-if="matched>20" v-model:current-page="page" :page-size="20" :total="matched" :pager-count="5" layout="prev,pager,next"/>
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
.head,article{display:grid;grid-template-columns:2fr 1fr 1fr 1.4fr 1fr 74px;align-items:center;gap:12px;padding:14px;overflow-wrap:anywhere}
.head{background:#f2f7f8;color:#506876;font-size:13px;border-radius:8px}
article{border-bottom:1px solid #e2ebee}
article:last-of-type{border:0}
article:hover{background:#f8fbfa}
.analysis a{font-size:13px;font-weight:600;color:#08796e}
.analysis article a:hover{text-decoration:underline}
.tools{margin:0}
.trend{border:1px solid #dce8e8;border-radius:14px;padding:16px 20px;display:grid;gap:12px;min-width:0}
.trend h3 span{font-size:13px;color:#526c77;font-weight:400;display:inline-block;margin-left:10px}
.trend b{font-size:16px;color:#0a655c}
.period{display:flex;gap:2px;background:#edf3f4;border-radius:9px;padding:3px}
.period button{border:0;background:none;border-radius:7px;padding:6px 12px;color:#526c77;cursor:pointer}
.period button[aria-pressed=true]{color:#066458;background:white;box-shadow:0 1px 3px #0e35441a;font-weight:600}
.day-readout{font-size:13px;color:#385663}
.trend-bars{display:flex;height:106px;background:repeating-linear-gradient(to top,#e8efef 0 1px,transparent 1px 33.33%)}
.trend-bars button{min-width:0;flex:1;display:flex;align-items:end;justify-content:center;border:0;padding:0;cursor:pointer;background:transparent}
.trend-bars i{width:65%;min-height:3px;max-width:48px;background:#75c2b5;border-radius:4px 4px 0 0}
.trend-bars i.zero{min-height:2px;background:#bacaca}
.trend-bars button:hover i,.trend-bars button[aria-pressed=true] i{background:#066458}
.trend-bars button[aria-pressed=true]{background:#08796e0c;border-radius:5px}
.axis{display:flex;justify-content:space-between;font-size:12px;color:#536d79}
.analysis button:focus-visible{outline:2px solid #086258;outline-offset:2px}
.meter{color:var(--tone);font-weight:600}
.meter div{height:5px;background:#edf1f3;max-width:120px;margin-top:6px;border-radius:4px}
i{display:block;background:var(--tone);height:100%;border-radius:4px}
em{display:none}
@media(max-width:1150px){.buckets{grid-template-columns:repeat(3,1fr)}}
@media(max-width:760px){
.buckets{grid-template-columns:repeat(2,1fr)}
.head{display:none}
article{grid-template-columns:repeat(3,1fr);padding:14px 0}
article>div:first-child{grid-column:1/3}
article a{grid-row:1;grid-column:3;text-align:right}
.trend{padding:12px}
.meter{grid-column:1/-1}
.meter{grid-row:2}
em{display:block;font-style:normal;color:#5c7280;font-size:12px;margin-bottom:4px}
}
</style>
