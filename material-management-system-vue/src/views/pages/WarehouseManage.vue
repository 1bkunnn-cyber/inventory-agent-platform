<template>
  <div class="warehouse-manage">

    <!-- 内容区域 -->
    <div class="content">

      <!-- 操作栏 -->
      <div class="operation-bar">
        <el-button type="primary" @click="openAddDialog">添加仓库</el-button>
      </div>

      <!-- 仓库列表 -->
      <el-table :data="warehouseList" style="width: 100%" border>
        <el-table-column prop="id" label="ID" width="100" />
        <el-table-column prop="name" label="仓库名称" width="200" />
        <el-table-column prop="createTime" label="创建时间" width="250" />
        <el-table-column label="操作" width="150">
          <template #default="{ row }">
            <el-button type="danger" size="small" @click="deleteWarehouse(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 添加弹窗 -->
      <el-dialog
        title="添加仓库"
        v-model="dialogVisible"
        width="30%"
        @close="resetForm"
      >
        <el-form :model="form" :rules="rules" ref="formRef" label-width="100px">
          <el-form-item
            v-for="field in warehouseFields"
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
import { useWarehouseStore, warehouseFields, type Warehouse } from '@/stores/warehouse';

// 仓库 store
const warehouseStore = useWarehouseStore();
const warehouseList = ref<Warehouse[]>([]);

// 弹窗控制
const dialogVisible = ref(false);
const form = ref<{ name: string }>({
  name: '',
});
const formRef = ref<FormInstance>();

// 表单校验规则
const rules = ref<FormRules>({
  name: [
    { required: true, message: '请输入仓库名称', trigger: 'blur' },
    { min: 1, max: 50, message: '仓库名称长度在 1 到 50 字符', trigger: 'blur' },
  ],
});

// 获取仓库列表
const fetchWarehouses = async () => {
  try {
    const result = await warehouseStore.fetchWarehouses();
    warehouseList.value = result;
  } catch (error) {
    ElMessage.error('获取仓库列表失败');
  }
};

// 打开添加弹窗
const openAddDialog = () => {
  dialogVisible.value = true;
};

// 提交表单（添加仓库）
const submitForm = async () => {
  if (!formRef.value) return;
  formRef.value.validate(async (valid) => {
    if (valid) {
      try {
        await warehouseStore.createWarehouse({
          name: form.value.name,
        });
        ElMessage.success('添加仓库成功');
        dialogVisible.value = false;
        fetchWarehouses();
      } catch (error) {
        ElMessage.error('添加仓库失败');
      }
    }
  });
};

// 删除仓库
const deleteWarehouse = async (id: number) => {
  ElMessageBox.confirm('确定删除该仓库吗？删除前请确保仓库内没有物资。', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
    .then(async () => {
      try {
        await warehouseStore.deleteWarehouse(id);
        ElMessage.success('删除仓库成功');
        fetchWarehouses();
      } catch (error: any) {
        const errorMsg = error?.message || error?.response?.data?.message || '删除仓库失败';
        if (errorMsg.includes('还存在物资')) {
          ElMessage.error(errorMsg);
        } else {
          ElMessage.error(errorMsg || '删除仓库失败');
        }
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
  form.value = { name: '' };
};

// 初始化加载
onMounted(() => {
  fetchWarehouses();
});
</script>

<style scoped>
.warehouse-manage {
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
