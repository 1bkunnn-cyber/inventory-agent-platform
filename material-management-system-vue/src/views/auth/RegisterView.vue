<!-- src/views/auth/Register.vue -->
<template>
  <div class="register-container">
    <el-card class="register-card">
      <h1>{{ projectStore.getProjectName }}</h1>
      <h2>注册</h2>
      <p>注册后请登录，再联系团队管理员加入租户。邀请码只能使用一次。</p>
      <el-form
        :model="form"
        :rules="rules"
        ref="formRef"
        @submit.prevent="onSubmit"
      >
        <el-form-item
          v-for="field in userFields"
          :key="field.key"
          :prop="field.key"
        >
          <el-input
              v-model="form[field.key]"
            :type="field.type"
            :placeholder="field.placeholder"
            :prefix-icon="getIcon(field.key)"
            :show-password="field.type === 'password'"
            clearable
          />
        </el-form-item>
        <el-form-item>
          <el-button
            type="primary"
            :loading="loading"
            native-type="submit"
            style="width: 100%"
          >
            注册
          </el-button>
        </el-form-item>
        <el-form-item>
          <el-link type="primary" @click="$router.push('/login')"
            >已有账号？去登录</el-link
          >
        </el-form-item>
      </el-form>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue';
import { ElMessage, type FormInstance } from 'element-plus';
import { useRouter } from 'vue-router';
import { useUserStore, userFields } from '@/stores/user';
import { useProjectStore } from '@/stores/project/project';
import { User, Lock, UserFilled } from '@element-plus/icons-vue';

const router = useRouter();
const userStore = useUserStore();
const projectStore = useProjectStore();


// 动态表单数据
const form = ref<Record<string, string>>({});
userFields.forEach((field) => {
  form.value[field.key] = field.type === 'select' ? 'EMPLOYEE' : '';
});

// 动态验证规则
const rules = computed(() => {
  const result: Record<string, any[]> = {};
  userFields.forEach((field) => {
    const fieldRules = [];
    if (field.required) {
      fieldRules.push({
        required: true,
        message: field.placeholder || `请输入${field.label}`,
        trigger: field.type === 'select' ? 'change' : 'blur',
      });
    }
    if (field.minLength) {
      fieldRules.push({
        min: field.minLength,
        message: `${field.label}长度至少${field.minLength}位`,
        trigger: 'blur',
      });
    }
    result[field.key] = fieldRules;
  });
  return result;
});

// 表单引用
const formRef = ref<FormInstance | null>(null);

// 加载状态
const loading = ref(false);

// 动态图标
const getIcon = (key: string) => {
  const iconMap: Record<string, any> = {
    username: User,
    password: Lock,
    position: UserFilled,
  };
  return iconMap[key] || User;
};

// 表单提交
const onSubmit = async () => {
  if (!formRef.value || loading.value) return;

  try {
    loading.value = true;
    if (!await formRef.value.validate().catch(() => false)) return;
    await userStore.register(form.value);
    ElMessage.success('注册成功');
    router.replace('/login');
  } catch (error: any) {
    ElMessage.error(error.response?.data?.message || '结果未确认，请先尝试登录，再联系管理员核实邀请码');
  } finally {
    loading.value = false;
  }
};
</script>

<style scoped>
.register-container {
  display: flex;
  justify-content: center;
  align-items: center;
  height: 100vh;
  background-color: #f5f7fa;
}

.register-card {
  width: min(400px, 94vw);
  padding: 20px;
}

h1 {
  text-align: center;
  margin-bottom: 10px;
  font-size: 24px;
  color: #409eff;
}

h2 {
  text-align: center;
  margin-bottom: 20px;
}
</style>