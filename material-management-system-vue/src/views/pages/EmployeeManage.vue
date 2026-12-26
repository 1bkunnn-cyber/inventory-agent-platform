<!-- src/views/pages/EmployeeManage.vue -->
<template>
  <div class="employee-manage">

    <!-- 内容区域 -->
    <div class="content directory panel">
      <h2>员工目录 <small>{{ directoryRows.length }} / {{ employeeList.length }}</small></h2>

      <!-- 操作栏 -->
      <div class="operation-bar">
        <el-input clearable v-model="directoryTerm" placeholder="搜索姓名、电话或部门" aria-label="搜索员工目录" />
        <el-button type="primary" @click="openAddDialog">添加员工</el-button>
      </div>

      <!-- 员工列表 -->
      <el-table :data="directoryRows" style="width: 100%" border fit>
        <el-table-column prop="id" label="ID" width="80" />
        <el-table-column prop="name" label="姓名" width="120" show-overflow-tooltip />
        <el-table-column prop="phone" label="电话" width="140" />
        <el-table-column prop="departmentName" label="部门" min-width="150" />
        <el-table-column label="绑定账号" width="160">
          <template #default="{ row }">
            <el-tag v-if="row.username" type="success" size="small">{{ row.username }}</el-tag>
            <el-tag v-else type="info" size="small">未绑定</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" />
        <el-table-column label="操作" width="260">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="openEditDialog(row)">编辑</el-button>
            <el-button
              v-if="!row.userId"
              type="success"
              size="small"
              @click="openBindDialog(row)"
            >绑定账号</el-button>
            <el-button
              v-else
              type="warning"
              size="small"
              @click="unbindUser(row.id)"
            >解绑</el-button>
            <el-button type="danger" size="small" @click="deleteEmployee(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>

      <!-- 添加/编辑弹窗 -->
      <el-dialog
        :title="dialogTitle"
        v-model="dialogVisible"
        width="30%"
        @close="resetForm"
      >
        <el-form :model="form" :rules="rules" ref="formRef" label-width="80px">
          <el-form-item
            v-for="field in employeeFields"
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
            <el-select
              v-else-if="field.type === 'select'"
              v-model="form[field.key]"
              :placeholder="field.placeholder"
              style="width: 100%"
              :loading="!departmentOptions.length"
              :disabled="field.key === 'departmentId' && isEdit && !isAdmin"
              @click="handleDepartmentSelectClick(field.key)"
              @change="updateDepartmentName"
            >
              <el-option
                v-for="option in departmentOptions"
                :key="option.id"
                :label="option.name"
                :value="option.id"
              />
              <el-option v-if="!departmentOptions.length" disabled label="无可用部门" :value="0" />
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" @click="submitForm">确定</el-button>
        </template>
      </el-dialog>

      <!-- 绑定用户弹窗 -->
      <el-dialog title="绑定用户账号" v-model="bindDialogVisible" width="400px">
        <el-form label-width="80px">
          <el-form-item label="员工">
            <el-input :value="bindTargetEmployee?.name" disabled />
          </el-form-item>
          <el-form-item label="选择用户">
            <el-select
              v-model="selectedUserId"
              placeholder="请选择要绑定的用户"
              style="width: 100%"
              :loading="userOptionsLoading"
            >
              <el-option
                v-for="u in availableUsers"
                :key="u.id"
                :label="u.username + (u.position ? ' (' + u.position + ')' : '')"
                :value="u.id"
              />
              <el-option v-if="!availableUsers.length" disabled label="无可绑定用户" :value="0" />
            </el-select>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="bindDialogVisible = false">取消</el-button>
          <el-button type="primary" :loading="bindLoading" @click="confirmBind">确认绑定</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed as deriveRows } from 'vue'
const directoryTerm = ref('')
const directoryRows = deriveRows(() => {
  const term = directoryTerm.value.trim().toLowerCase()
  return term ? employeeList.value.filter(row =>
    [row.id, row.name, row.phone, row.departmentName, row.username].some(value => String(value ?? '').toLowerCase().includes(term))
  ) : employeeList.value
})

import { ref, onMounted, computed } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { useEmployeeStore, employeeFields, type Employee } from '@/stores/employee';
import { useDepartmentStore } from '@/stores/department';
import { useUserStore } from '@/stores/user';
import axios from '@/plugins/axios';

// 员工、部门和用户 store
const employeeStore = useEmployeeStore();
const departmentStore = useDepartmentStore();
const userStore = useUserStore();
const employeeList = ref<Employee[]>([]);

// 部门选项
const departmentOptions = ref<{ id: number; name: string }[]>([]);

// 判断当前用户是否为管理员
const isAdmin = computed(() => userStore.user?.role === 'MANAGER');

// 弹窗控制
const dialogVisible = ref(false);
const dialogTitle = ref('添加员工');
const isEdit = ref(false);
const form = ref<Employee>({
  id: 0,
  name: '',
  phone: '',
  departmentId: undefined,
  departmentName: '',
  createTime: '',
});
const formRef = ref<FormInstance>();

// 绑定相关
const bindDialogVisible = ref(false);
const bindTargetEmployee = ref<Employee | null>(null);
const selectedUserId = ref<number | undefined>(undefined);
const userOptions = ref<{ id: number; username: string; position: string }[]>([]);
const availableUsers = computed(() =>
  userOptions.value.filter(u => !employeeList.value.some(e => e.userId === u.id))
);
const userOptionsLoading = ref(false);
const bindLoading = ref(false);

// 表单校验规则
const rules = ref<FormRules>({
  name: [
    { required: true, message: '请输入姓名', trigger: 'blur' },
    { min: 1, max: 20, message: '姓名长度在 1 到 20 字符', trigger: 'blur' },
  ],
  phone: [
    { required: true, message: '请输入电话', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '请输入有效的手机号码', trigger: 'blur' },
  ],
  departmentId: [
    { required: true, message: '请选择部门', trigger: 'change' },
  ],
});

// 获取员工列表并映射部门名称和用户信息
const fetchEmployees = async () => {
  try {
    const employees = await employeeStore.fetchEmployees();
    employeeList.value = employees.map(employee => ({
      ...employee,
      departmentName: departmentOptions.value.find(dept => dept.id === employee.departmentId)?.name || '未知部门',
    }));
  } catch (error) {
    ElMessage.error('获取员工列表失败');
  }
};

// 获取部门选项
const fetchDepartments = async () => {
  try {
    const departments = await departmentStore.fetchDepartments();
    departmentOptions.value = departments.map(dept => ({
      id: dept.id,
      name: dept.name,
    }));
  } catch (error) {
    ElMessage.error('获取部门列表失败');
  }
};

// 获取用户列表（用于绑定）
const fetchUserOptions = async () => {
  userOptionsLoading.value = true;
  try {
    const users = await userStore.fetchUsers();
    userOptions.value = users.map((u: any) => ({
      id: u.id,
      username: u.username,
      position: u.position || '',
    }));
  } catch (error) {
    ElMessage.error('获取用户列表失败');
  } finally {
    userOptionsLoading.value = false;
  }
};

// 更新表单中的 departmentName
const updateDepartmentName = (departmentId: number) => {
  const dept = departmentOptions.value.find(opt => opt.id === departmentId);
  form.value.departmentName = dept ? dept.name : '';
};

// 处理部门选择框点击
const handleDepartmentSelectClick = (key: string) => {
  if (key === 'departmentId' && isEdit.value && !isAdmin.value) {
    ElMessage.warning('只有管理员可以修改部门');
  }
};

// 打开添加弹窗
const openAddDialog = async () => {
  isEdit.value = false;
  dialogTitle.value = '添加员工';
  await fetchDepartments();
  form.value = {
    id: 0,
    name: '',
    phone: '',
    departmentId: departmentOptions.value[0]?.id,
    departmentName: departmentOptions.value[0]?.name || '',
    createTime: '',
  };
  dialogVisible.value = true;
};

// 打开编辑弹窗
const openEditDialog = async (row: Employee) => {
  isEdit.value = true;
  dialogTitle.value = '编辑员工';
  await fetchDepartments();
  form.value = {
    ...row,
    departmentName: departmentOptions.value.find(dept => dept.id === row.departmentId)?.name || row.departmentName,
  };
  dialogVisible.value = true;
};

// 打开绑定弹窗
const openBindDialog = async (row: Employee) => {
  bindTargetEmployee.value = row;
  selectedUserId.value = undefined;
  await fetchUserOptions();
  bindDialogVisible.value = true;
};

// 确认绑定
const confirmBind = async () => {
  if (!selectedUserId.value || !bindTargetEmployee.value) return;
  bindLoading.value = true;
  try {
    await axios.post(`/employees/${bindTargetEmployee.value.id}/bind-user`, {
      userId: selectedUserId.value,
    });
    ElMessage.success('绑定成功');
    bindDialogVisible.value = false;
    await fetchEmployees();
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || '绑定失败');
  } finally {
    bindLoading.value = false;
  }
};

// 解绑用户
const unbindUser = async (employeeId: number) => {
  ElMessageBox.confirm('确定解除该员工的账号绑定吗？', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
  .then(async () => {
    try {
      await axios.post(`/employees/${employeeId}/unbind-user`);
      ElMessage.success('解绑成功');
      await fetchEmployees();
    } catch (error: any) {
      ElMessage.error(error?.response?.data?.message || '解绑失败');
    }
  })
  .catch(() => {});
};

// 提交表单（添加或编辑）
const submitForm = async () => {
  if (!formRef.value) return;
  formRef.value.validate(async (valid) => {
    if (valid) {
      try {
        const payload = {
          ...form.value,
          departmentId: isEdit.value && !isAdmin.value ? employeeList.value.find(e => e.id === form.value.id)?.departmentId : form.value.departmentId,
        };
        if (isEdit.value) {
          await employeeStore.updateEmployee(payload);
          ElMessage.success('编辑员工成功');
        } else {
          await employeeStore.createEmployee({
            name: form.value.name,
            phone: form.value.phone,
            departmentId: form.value.departmentId,
          });
          ElMessage.success('添加员工成功');
        }
        dialogVisible.value = false;
        await fetchEmployees();
      } catch (error) {
        ElMessage.error(isEdit.value ? '编辑员工失败' : '添加员工失败');
      }
    }
  });
};

// 删除员工
const deleteEmployee = async (id: number) => {
  ElMessageBox.confirm('确定删除该员工吗？', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
  .then(async () => {
    try {
      await employeeStore.deleteEmployee(id);
      ElMessage.success('删除员工成功');
      await fetchEmployees();
    } catch (error) {
      ElMessage.error('删除员工失败');
    }
  })
  .catch(() => {});
};

// 重置表单
const resetForm = () => {
  if (formRef.value) {
    formRef.value.resetFields();
  }
  form.value = {
    id: 0,
    name: '',
    phone: '',
    departmentId: undefined,
    departmentName: '',
    createTime: '',
  };
};

// 初始化加载
onMounted(async () => {
  await fetchDepartments();
  await fetchEmployees();
});
</script>

<style scoped>
.employee-manage {
  min-height: 100vh;
  background-color: #f5f7fa;
}

.content {
  padding-top: 60px;
  width: 80%;
  margin: 0 auto;
  padding-bottom: 60px;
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
