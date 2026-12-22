<!-- src/views/pages/MaterialTypeManage.vue -->
<template>
  <div class="material-type-manage">

    <!-- 内容区域 -->
    <div class="content">

      <!-- 操作栏 -->
      <div class="tools">
        <h3>分类列表</h3>
        <el-input v-model.trim="keyword" clearable placeholder="搜索分类名称或编号"/>
        <el-button type="primary" @click="openAddDialog">添加物资类型</el-button>
      </div>

      <!-- 物资类型列表 -->
      <el-table :data="materialTypeList" style="width: 100%" border>
        <el-table-column prop="id" label="ID" width="100" />
        <el-table-column prop="typeNumber" label="类型编号" width="150" />
        <el-table-column prop="name" label="名称" width="200" />
        <el-table-column prop="description" label="描述" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="250" />
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="openEditDialog(row)">编辑</el-button>
            <el-button type="danger" size="small" @click="deleteMaterialType(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <PageFooter :total="total" :current="current" @change="fetchMaterialTypes"/>
      <el-alert v-if="error" type="error" :title="error"/>

      <!-- 添加/编辑弹窗 -->
      <el-dialog
        :title="dialogTitle"
        v-model="dialogVisible"
        width="30%"
        @close="resetForm"
      >
        <el-form :model="form" :rules="rules" ref="formRef" label-width="80px">
          <el-form-item
            v-for="field in materialTypeFields"
            :key="field.key"
            :label="field.label"
            :prop="field.key"
          >
            <el-input
              v-if="field.type === 'text'"
              v-model="form[field.key]"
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
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" @click="submitForm">确定</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { useMaterialTypeStore, materialTypeFields, type MaterialType } from '@/stores/materialType';

// 物资类型 store
const materialTypeStore = useMaterialTypeStore();
import {usePage} from '@/plugins/paging'
import PageFooter from '@/components/PageFooter.vue'
const keyword=ref('')
const {records:materialTypeList,current,total,error,refresh:fetchMaterialTypes}=usePage('/material-types',()=>({keyword:keyword.value}))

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

// 生成候选类型编号（MT + 3位数字，取当前列表最大编号+1）
const generateTypeNumber = async (): Promise<string> => {
  const pattern = /^MT(\d{3})$/;
  let maxNum = 0;
  for (const item of await materialTypeStore.fetchMaterialTypes()) {
    const match = pattern.exec(item.typeNumber);
    if (match) {
      const num = parseInt(match[1], 10);
      if (num > maxNum) maxNum = num;
    }
  }
  const next = maxNum + 1;
  return 'MT' + String(next).padStart(3, '0');
};

// 打开添加弹窗
const openAddDialog = async () => {
  isEdit.value = false;
  dialogTitle.value = '添加物资类型';
  try { form.value.typeNumber = await generateTypeNumber(); }
  catch { return ElMessage.error('无法获取分类编号'); }
  dialogVisible.value = true;
};

// 打开编辑弹窗
const openEditDialog = (row: MaterialType) => {
  isEdit.value = true;
  dialogTitle.value = '编辑物资类型';
  form.value = { ...row };
  dialogVisible.value = true;
};

// 提交表单（添加或编辑）
const submitForm = async () => {
  if (!formRef.value) return;
  formRef.value.validate(async (valid) => {
    if (valid) {
      try {
        if (isEdit.value) {
          await materialTypeStore.updateMaterialType(form.value);
          ElMessage.success('编辑物资类型成功');
        } else {
          await materialTypeStore.createMaterialType({
            typeNumber: form.value.typeNumber,
            name: form.value.name,
            description: form.value.description,
          });
          ElMessage.success('添加物资类型成功');
        }
        dialogVisible.value = false;
        fetchMaterialTypes();
      } catch (error) {
        ElMessage.error(isEdit.value ? '编辑物资类型失败' : '添加物资类型失败');
      }
    }
  });
};

// 删除物资类型
const deleteMaterialType = async (id: number) => {
  ElMessageBox.confirm('确定删除该物资类型吗？', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
    .then(async () => {
      try {
        await materialTypeStore.deleteMaterialType(id);
        ElMessage.success('删除物资类型成功');
        fetchMaterialTypes();
      } catch (error: any) {
        // 显示后端返回的具体错误信息（如：该类型下存在关联物资，无法删除）
        const msg = error?.response?.data?.message || error?.message || '删除物资类型失败';
        ElMessage.error(msg);
      }
    })
    .catch(() => {
      ElMessage.info('取消删除');
    });
};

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
.material-type-manage {
  min-height: 100vh;
  background-color: #f5f7fa;
}

.content {
  padding-top: 60px; /* 留出顶栏高度 */
  width: 80%;
  margin: 0 auto;
  padding-bottom: 60px; /* 底部留白 */
}

.operation-bar {
  margin: 20px 0;
}

.el-table {
  background-color: #ffffff;
  border-radius: 8px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
}
</style>
