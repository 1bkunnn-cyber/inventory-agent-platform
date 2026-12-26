<template>
 <section class="panel" v-loading="loading">
  <div class="tools">
   <h3>分类列表</h3>
   <el-input v-model.trim="keyword" :prefix-icon="Search" clearable placeholder="搜索分类名称或编号"/>
   <el-button :icon="Refresh" @click="fetchMaterialTypes()">刷新</el-button>
   <el-button type="primary" :loading="generating" :icon="Plus" @click="openAddDialog">添加物资类型</el-button>
  </div>
  <el-alert v-if="error" type="error" :title="error" :closable="false"/>
  <template v-else>
   <el-table class="desktop-list" :data="materialTypeList" empty-text="暂无匹配的分类">
    <el-table-column label="名称 / 类型编号" min-width="160">
     <template #default="{row}"><b>{{row.name}}</b><small>{{row.typeNumber}}</small></template>
    </el-table-column>
    <el-table-column label="描述" min-width="160" show-overflow-tooltip>
     <template #default="{row}">{{row.description || '—'}}</template>
    </el-table-column>
    <el-table-column label="创建时间" width="170">
     <template #default="{row}">{{dateText(row.createTime)}}</template>
    </el-table-column>
    <el-table-column label="操作" fixed="right" width="130">
     <template #default="{row}">
      <el-button type="primary" link @click="openEditDialog(row)">编辑</el-button>
      <el-button type="danger" link :disabled="busy" @click="deleteMaterialType(row)">删除</el-button>
     </template>
    </el-table-column>
   </el-table>
   <div class="phone-list">
    <article v-for="row in materialTypeList" :key="row.id" class="phone-item">
     <div><b>{{row.name}}</b><el-tag>{{row.typeNumber}}</el-tag></div>
     <small>{{row.description || '暂无描述'}}</small>
     <el-button type="primary" link @click="openEditDialog(row)">编辑</el-button>
     <el-button type="danger" link :disabled="busy" @click="deleteMaterialType(row)">删除</el-button>
    </article>
    <el-empty v-if="!loading&&!materialTypeList.length" description="暂无匹配的分类"/>
   </div>
   <PageFooter :total="total" :current="current" @change="fetchMaterialTypes"/>
  </template>
      <el-dialog
        :title="dialogTitle"
        v-model="dialogVisible"
        width="460px" :show-close="!busy" :close-on-click-modal="false" :close-on-press-escape="!busy"
        @close="resetForm"
      >
        <el-form :model="form" :rules="rules" ref="formRef" label-position="top" :disabled="busy" @submit.prevent>
          <el-form-item
            v-for="field in materialTypeFields"
            :key="field.key"
            :label="field.label"
            :prop="field.key"
          >
            <el-input
              v-if="field.type === 'text'"
              v-model.trim="form[field.key]"
              :placeholder="field.placeholder"
              :maxlength="field.maxLength"
            />
            <el-input
              v-else-if="field.type === 'textarea'"
              v-model="form[field.key]"
              type="textarea"
              :rows="4"
              :placeholder="field.placeholder"
              :maxlength="field.maxLength"
            />
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button  :disabled="busy" @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="busy" @click="submitForm">确定</el-button>
        </template>
      </el-dialog>

 </section>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { materialTypeFields, type MaterialType } from '@/stores/materialType';

import {request,dateText} from '@/plugins/inventory'
import {Search,Plus,Refresh} from '@element-plus/icons-vue'
const busy=ref(false), generating=ref(false)
import {usePage} from '@/plugins/paging'
import PageFooter from '@/components/PageFooter.vue'
const keyword=ref('')
const {records:materialTypeList,current,total,loading,error,refresh:fetchMaterialTypes}=usePage('/material-types',()=>({keyword:keyword.value}))

// 弹窗控制
const dialogVisible = ref(false);
const dialogTitle = ref('添加物资类型');
const isEdit = ref(false);
const form = ref<MaterialType>({
  id: 0,
  typeNumber: '',
  name: '',
  description: '',
  createTime: '',
});
const formRef = ref<FormInstance>();

// 表单校验规则
const rules = ref<FormRules>({
  typeNumber: [
    { required: true, message: '请输入类型编号', trigger: 'blur' },
    { pattern: /^MT\d{3}$/, message: '类型编号格式为 MT+3位数字（如 MT001）', trigger: 'blur' },
  ],
  name: [
    { required: true, message: '请输入名称', trigger: 'blur' },
    { min: 1, max: 50, message: '名称长度在 1 到 50 字符', trigger: 'blur' },
  ],
  description: [
    { max: 500, message: '描述长度不超过 500 字符', trigger: 'blur' },
  ],
});


async function openAddDialog(){
  if(generating.value)return
  generating.value=true
  try{
    const list:MaterialType[]=await request('/material-types')
    const used=new Set(list.map(row=>row.typeNumber))
    const next=Array.from({length:999},(_,index)=>'MT'+String(index+1).padStart(3,'0')).find(code=>!used.has(code))
    if(!next)return ElMessage.warning('分类编号已用完，请联系管理员')
    form.value.typeNumber=next
    isEdit.value=false
    dialogTitle.value='添加物资类型'
    dialogVisible.value=true
  }catch(e:any){ElMessage.error(e.message)}
  finally{generating.value=false}
}
// 打开编辑弹窗
const openEditDialog = (row: MaterialType) => {
  isEdit.value = true;
  dialogTitle.value = '编辑物资类型';
  form.value = { ...row };
  dialogVisible.value = true;
};


async function submitForm(){
  if(busy.value||!formRef.value)return
  busy.value=true
  try{
    if(!await formRef.value.validate().catch(()=>false))return
    const {typeNumber,name,description}=form.value
    await request('/material-types',isEdit.value?'put':'post',isEdit.value?form.value:{typeNumber,name,description})
    dialogVisible.value=false
    ElMessage.success('物资类型已保存')
    await fetchMaterialTypes()
  }catch(e:any){ElMessage.error(e.message)}
  finally{busy.value=false}
}
async function deleteMaterialType(row:MaterialType){
  if(busy.value||!await ElMessageBox.confirm('确定删除「'+row.name+'」？','删除分类',{
    confirmButtonText:'删除',cancelButtonText:'取消',type:'warning'
  }).catch(()=>false))return
  busy.value=true
  try{
    await request('/material-types/'+row.id,'delete')
    ElMessage.success('分类已删除')
    await fetchMaterialTypes()
  }catch(e:any){ElMessage.error(e.message)}
  finally{busy.value=false}
}
// 重置表单
const resetForm = () => {
  if (formRef.value) {
    formRef.value.resetFields();
  }
  form.value = { id: 0, typeNumber: '', name: '', description: '', createTime: '' };
};

// 初始化加载
onMounted(() => {
  fetchMaterialTypes();
});
</script>


<style scoped>
small{display:block;color:#627986;overflow-wrap:anywhere}
b{color:#153546}
</style>
