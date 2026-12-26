<!-- src/views/pages/AnnouncementManage.vue -->
<template>
  <div class="announcement-manage">

    <!-- 内容区域 -->
    <div class="content directory panel">
      <h2>公告发布 <small>{{ directoryRows.length }} / {{ announcementList.length }}</small></h2>

      <!-- 操作栏 -->
      <div class="operation-bar">
        <el-input clearable v-model="directoryTerm" placeholder="搜索标题或正文" aria-label="搜索公告发布" />
        <el-button type="primary" @click="openAddDialog">添加公告</el-button>
      </div>

      <!-- 公告列表 -->
      <el-table :data="directoryRows" style="width: 100%" border>
        <el-table-column prop="id" label="ID" width="100" />
        <el-table-column prop="title" label="标题" width="300" />
        <el-table-column prop="content" label="内容" show-overflow-tooltip />
        <el-table-column prop="createTime" label="创建时间" width="250" />
        <el-table-column label="操作" width="200">
          <template #default="{ row }">
            <el-button type="primary" size="small" @click="openEditDialog(row)">编辑</el-button>
            <el-button type="danger" size="small" @click="deleteAnnouncement(row.id)">删除</el-button>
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
            v-for="field in announcementFields"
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
import { computed as deriveRows } from 'vue'
const directoryTerm = ref('')
const directoryRows = deriveRows(() => {
  const term = directoryTerm.value.trim().toLowerCase()
  return term ? announcementList.value.filter(row =>
    [row.id, row.title, row.content].some(value => String(value ?? '').toLowerCase().includes(term))
  ) : announcementList.value
})

import { ref, onMounted } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { useAnnouncementStore, announcementFields, type Announcement } from '@/stores/announcement';

// 公告 store
const announcementStore = useAnnouncementStore();
const announcementList = ref(announcementStore.announcements);

// 弹窗控制
const dialogVisible = ref(false);
const dialogTitle = ref('添加公告');
const isEdit = ref(false);
const form = ref<Announcement>({
  id: 0,
  title: '',
  content: '',
  createTime: '',
});
const formRef = ref<FormInstance>();

// 表单校验规则
const rules = ref<FormRules>({
  title: [
    { required: true, message: '请输入标题', trigger: 'blur' },
    { min: 1, max: 100, message: '标题长度在 1 到 100 字符', trigger: 'blur' },
  ],
  content: [
    { required: true, message: '请输入内容', trigger: 'blur' },
    { min: 1, max: 1000, message: '内容长度在 1 到 1000 字符', trigger: 'blur' },
  ],
});

// 获取公告列表（无分页）
const fetchAnnouncements = async () => {
  try {
    const result = await announcementStore.fetchAnnouncements();
    announcementList.value = result;
  } catch (error) {
    ElMessage.error('获取公告列表失败');
  }
};

// 打开添加弹窗
const openAddDialog = () => {
  isEdit.value = false;
  dialogTitle.value = '添加公告';
  dialogVisible.value = true;
};

// 打开编辑弹窗
const openEditDialog = (row: Announcement) => {
  isEdit.value = true;
  dialogTitle.value = '编辑公告';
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
          await announcementStore.updateAnnouncement(form.value);
          ElMessage.success('编辑公告成功');
        } else {
          await announcementStore.createAnnouncement({
            title: form.value.title,
            content: form.value.content,
          });
          ElMessage.success('添加公告成功');
        }
        dialogVisible.value = false;
        fetchAnnouncements();
      } catch (error) {
        ElMessage.error(isEdit.value ? '编辑公告失败' : '添加公告失败');
      }
    }
  });
};

// 删除公告
const deleteAnnouncement = async (id: number) => {
  ElMessageBox.confirm('确定删除该公告吗？', '提示', {
    confirmButtonText: '确定',
    cancelButtonText: '取消',
    type: 'warning',
  })
    .then(async () => {
      try {
        await announcementStore.deleteAnnouncement(id);
        ElMessage.success('删除公告成功');
        fetchAnnouncements();
      } catch (error) {
        ElMessage.error('删除公告失败');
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
  form.value = { id: 0, title: '', content: '', createTime: '' };
};

// 初始化加载
onMounted(() => {
  fetchAnnouncements();
});
</script>

<style scoped>
.announcement-manage {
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
