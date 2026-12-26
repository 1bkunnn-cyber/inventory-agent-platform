<script setup>
import {ref, computed, onMounted} from 'vue'
import {ElMessage, ElMessageBox} from 'element-plus'
import {Search, Refresh, Plus, OfficeBuilding} from '@element-plus/icons-vue'
import {request, dateText} from '@/plugins/inventory'
import PageFooter from '@/components/PageFooter.vue'

const rows=ref([]), query=ref(''), page=ref(1), name=ref('')
const loading=ref(false), busy=ref(false), error=ref(''), dialog=ref(false)
const filtered=computed(()=>rows.value.filter(row=>
  row.name.toLowerCase().includes(query.value.toLowerCase()) || String(row.id)===query.value
))
async function load(){
  loading.value=true
  error.value=''
  try{
    rows.value=await request('/warehouses')
    if((page.value-1)*20>=filtered.value.length)page.value=1
  }catch(e){error.value=e.message}
  finally{loading.value=false}
}
async function save(){
  if(busy.value||!name.value)return
  busy.value=true
  try{
    await request('/warehouses','post',{name:name.value})
    dialog.value=false
    ElMessage.success('仓库已添加')
    query.value=''
    await load()
  }catch(e){ElMessage.error(e.message)}
  finally{busy.value=false}
}
async function remove(row){
  if(busy.value||!await ElMessageBox.confirm('确定删除「'+row.name+'」？请先确认仓库内没有物资。','删除仓库',
    {type:'warning',confirmButtonText:'删除',cancelButtonText:'取消'}).catch(()=>false))return
  busy.value=true
  try{
    await request('/warehouses/'+row.id,'delete')
    ElMessage.success('仓库已删除')
    await load()
  }catch(e){ElMessage.error(e.message)}
  finally{busy.value=false}
}
onMounted(load)
</script>
<template>
 <section class="panel" v-loading="loading">
  <div class="tools">
   <h3>仓库目录</h3>
   <el-input v-model.trim="query" clearable :prefix-icon="Search" placeholder="搜索仓库名称或 ID" @input="page=1"/>
   <el-button :icon="Refresh" @click="load">刷新</el-button>
   <el-button :icon="Plus" type="primary" @click="name='';dialog=true">添加仓库</el-button>
  </div>
  <el-alert v-if="error" :title="error" type="error" :closable="false"/>
  <template v-else>
   <div class="houses">
    <article v-for="row in filtered.slice((page-1)*20,page*20)" :key="row.id">
     <el-icon><OfficeBuilding/></el-icon>
     <div><b>{{row.name}}</b><small>#{{row.id}} · 创建于 {{dateText(row.createTime)}}</small></div>
     <el-button link type="danger" :disabled="busy" @click="remove(row)">删除</el-button>
    </article>
   </div>
   <el-empty v-if="!loading&&!filtered.length" :description="query?'未找到匹配的仓库':'尚未添加仓库'"/>
   <PageFooter :total="filtered.length" :current="page" @change="page=$event"/>
  </template>
  <el-dialog v-model="dialog" title="添加仓库" width="440px" :close-on-click-modal="false" :show-close="!busy" :close-on-press-escape="!busy">
   <el-form label-position="top" @submit.prevent="save">
    <el-form-item label="仓库名称" required>
     <el-input v-model.trim="name" placeholder="例如：上海一号仓" maxlength="50" show-word-limit :disabled="busy"/>
    </el-form-item>
   </el-form>
   <template #footer>
    <el-button :disabled="busy" @click="dialog=false">取消</el-button>
    <el-button type="primary" :loading="busy" :disabled="!name" @click="save">确定</el-button>
   </template>
  </el-dialog>
 </section>
</template>
<style scoped>
.houses{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,310px),1fr));gap:14px}
article{display:flex;align-items:center;gap:12px;padding:18px 14px;border:1px solid #dce8e7;border-radius:12px}
article .el-icon{border-radius:10px;padding:10px;background:#e4f5f1;color:#087f73;font-size:21px}
article div{flex:1;overflow-wrap:anywhere}
small{display:block;margin-top:6px;color:#637987}
</style>
