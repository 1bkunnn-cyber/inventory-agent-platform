<template>
  <div class="personal-center">
    <!-- 内容区域 -->
    <div class="content">
      <!-- 菜单 -->

      <!-- 个人信息（增强版） -->
      <el-card class="info-card">
        <template #header>
          <div class="card-header">
            <h2>个人信息</h2>
          </div>
        </template>
        <el-form :model="profile" label-width="100px" disabled>
          <el-row :gutter="20">
            <el-col :span="12">
              <el-form-item label="账号">
                <el-input v-model="profile.username" disabled />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="岗位">
                <el-input v-model="profile.position" disabled />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row :gutter="20">
            <el-col :span="12">
              <el-form-item label="姓名">
                <el-input v-model="profile.employeeName" disabled />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="手机号">
                <el-input v-model="profile.employeePhone" disabled />
              </el-form-item>
            </el-col>
          </el-row>
          <el-row :gutter="20">
            <el-col :span="12">
              <el-form-item label="所属部门">
                <el-input v-model="profile.departmentName" disabled />
              </el-form-item>
            </el-col>
            <el-col :span="12">
              <el-form-item label="角色">
                <el-input v-model="profile.role" disabled />
              </el-form-item>
            </el-col>
          </el-row>
        </el-form>
      </el-card>

      <!-- 账号绑定 -->
      <el-card class="bind-card">
        <template #header>
          <div class="card-header">
            <h2>账号绑定</h2>
          </div>
        </template>
        <div class="bind-status">
          <el-tag
            :type="profile.employeeId ? 'success' : 'info'"
            size="large"
            effect="dark"
          >
            {{ profile.employeeId ? '已绑定员工：' + profile.employeeName : '未绑定员工' }}
          </el-tag>
          <p class="bind-hint">账号绑定后可在个人中心查看完整的员工信息</p>
        </div>
      </el-card>

      <!-- 修改密码 -->
      <el-card class="password-card">
        <template #header>
          <div class="card-header">
            <h2>修改密码</h2>
          </div>
        </template>
        <el-form
          :model="passwordForm"
          :rules="passwordRules"
          ref="passwordFormRef"
          label-width="100px"
        >
          <el-form-item label="旧密码" prop="oldPassword">
            <el-input
              v-model="passwordForm.oldPassword"
              type="password"
              show-password
              placeholder="请输入旧密码"
            />
          </el-form-item>
          <el-form-item label="新密码" prop="newPassword">
            <el-input
              v-model="passwordForm.newPassword"
              type="password"
              show-password
              placeholder="请输入新密码"
            />
          </el-form-item>
          <el-form-item label="确认新密码" prop="confirmPassword">
            <el-input
              v-model="passwordForm.confirmPassword"
              type="password"
              show-password
              placeholder="请再次输入新密码"
            />
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="submitPasswordForm">提交</el-button>
            <el-button @click="resetPasswordForm">重置</el-button>
          </el-form-item>
        </el-form>
      </el-card>

      <!-- 我的反馈 -->
      <el-card class="feedback-card">
        <template #header>
          <div class="card-header">
            <h2>我的反馈</h2>
          </div>
        </template>
        <el-table :data="feedbackStore.feedbacks" stripe style="width: 100%" v-loading="feedbackStore.loading">
          <el-table-column prop="createTime" label="提交时间" width="180" />
          <el-table-column prop="content" label="反馈内容" min-width="200" show-overflow-tooltip />
          <el-table-column prop="reply" label="回复内容">
            <template #default="scope">
              <span v-if="scope.row.reply" style="color: #67c23a">{{ scope.row.reply }}</span>
              <span v-else style="color: #909399">管理员正在处理中...</span>
            </template>
          </el-table-column>
          <el-table-column prop="replyTime" label="回复时间" width="180" />
        </el-table>
      </el-card>
    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, onMounted, reactive } from 'vue';
import { ElMessage, type FormInstance, type FormRules } from 'element-plus';
import { useRouter } from 'vue-router';
import { useUserStore, type UserProfile } from '@/stores/user';
import { useFeedbackStore } from '@/stores/feedback';
import axios from '@/plugins/axios';

const userStore = useUserStore();
const feedbackStore = useFeedbackStore();
const router = useRouter();

const profile = reactive<UserProfile>({
  id: 0,
  username: '',
  position: '',
  role: '',
  employeeName: '未绑定',
  employeePhone: '未绑定',
  departmentName: '未绑定',
  employeeId: null,
});

// 密码表单
const passwordForm = ref({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
});

const passwordFormRef = ref<FormInstance>();

// 密码校验规则
const passwordRules = ref<FormRules>({
  oldPassword: [
    { required: true, message: '请输入旧密码', trigger: 'blur' },
    { min: 6, message: '密码长度至少6位', trigger: 'blur' },
  ],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, message: '密码长度至少6位', trigger: 'blur' },
  ],
  confirmPassword: [
    { required: true, message: '请确认新密码', trigger: 'blur' },
    {
      validator: (rule: any, value: string, callback: any) => {
        if (value !== passwordForm.value.newPassword) {
          callback(new Error('两次输入的密码不一致'));
        } else {
          callback();
        }
      },
      trigger: 'blur',
    },
  ],
});

// 加载个人中心增强信息
const fetchProfile = async () => {
  if (!userStore.user?.id) {
    ElMessage.error('用户未登录');
    router.push('/login');
    return;
  }
  try {
    const data = await userStore.fetchUserProfile(userStore.user.id);
    Object.assign(profile, {
      ...data,
      employeeName: data.employeeName || '未绑定',
      employeePhone: data.employeePhone || '未绑定',
      departmentName: data.departmentName || '未绑定',
    });
  } catch (error) {
    ElMessage.error('加载个人信息失败');
  }
};

// 提交修改密码
const submitPasswordForm = async () => {
  if (!passwordFormRef.value) return;
  passwordFormRef.value.validate(async (valid) => {
    if (valid) {
      if (!userStore.user?.id) {
        ElMessage.error('用户未登录');
        router.push('/login');
        return;
      }
      try {
        const response = await axios.put('/users/password', {
          oldPassword: passwordForm.value.oldPassword,
          password: passwordForm.value.newPassword,
        });
        if (response.data.code === 200) {
          ElMessage.success('密码修改成功，请重新登录');
          userStore.logout();
          router.push('/login');
        } else {
          ElMessage.error(response.data.message || '密码修改失败');
        }
      } catch (error) {
        ElMessage.error('密码修改失败');
      }
    }
  });
};

// 重置密码表单
const resetPasswordForm = () => {
  if (!passwordFormRef.value) return;
  passwordFormRef.value.resetFields();
};

// 加载我的反馈
const fetchMyFeedbacks = async () => {
  if (userStore.user?.id) {
    try {
      await feedbackStore.fetchUserFeedbacks(userStore.user.id);
    } catch (error) {
      // 错误信息已在 store 中处理
    }
  }
};

// 初始化加载
onMounted(() => {
  fetchProfile();
  fetchMyFeedbacks();
});
</script>

<style scoped>
.personal-center {
  background:transparent;
}
.personal-center h2{font-size:18px;color:#143746;margin:0}
.personal-center .info-card{margin-top:0}
@media(max-width:680px){
  .personal-center .el-col-12{max-width:100%;flex:0 0 100%}
  .personal-center :deep(.el-form-item__content){min-width:0}
}

.content {
  padding-top: 60px;
  width: 80%;
  margin: 0 auto;
  padding-bottom: 60px;
}

.info-card,
.bind-card,
.password-card,
.feedback-card {
  margin: 20px 0;
  border-radius: 8px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
  background-color: #ffffff;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.card-header h2 {
  font-size: 20px;
  color: #333;
  margin: 0;
}

.el-form {
  padding: 20px;
}

.el-button {
  margin-right: 10px;
}

.bind-status {
  padding: 10px 20px;
}

.bind-status .bind-hint {
  margin-top: 10px;
  color: #909399;
  font-size: 13px;
}
@media(max-width:700px){
 .el-form,.bind-status{padding:0}
 .card-header h2{font-size:17px}
}
</style>
