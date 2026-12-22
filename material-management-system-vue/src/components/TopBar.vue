<!-- src/components/TopBar.vue -->
<template>
  <el-header class="top-bar">
    <div class="project-name">{{ projectStore.getProjectName }}</div>
    <div class="search-container">
      <el-input
        v-model="searchQuery"
        placeholder="搜索新闻..."
        clearable
        aria-label="搜索新闻"
        @keyup.enter="handleSearch"
      />
      <el-button type="primary" @click="handleSearch">搜索</el-button>
    </div>
    <el-dropdown trigger="click" @command="handleDropdownCommand">
      <span class="user-menu">
        <el-icon><User /></el-icon>
        <span>个人</span>
      </span>
      <template #dropdown>
        <el-dropdown-menu>
          <el-dropdown-item v-if="userStore.user" command="personal-center">个人中心</el-dropdown-item>
          <el-dropdown-item command="login">{{userStore.user ? "退出登录" : "系统登录"}}</el-dropdown-item>
        </el-dropdown-menu>
      </template>
    </el-dropdown>
  </el-header>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue';
import { useRouter } from 'vue-router';
import { ElMessage } from 'element-plus';
import { useUserStore } from '@/stores/user';
import { useProjectStore } from '@/stores/project/project';
import { User } from '@element-plus/icons-vue';

// 定义 props
const props = defineProps<{
  initialQuery?: string;
}>();

const router = useRouter();
const userStore = useUserStore();
const projectStore = useProjectStore();

// 搜索框
const searchQuery = ref('');

// 初始化搜索框内容
watch(
  () => props.initialQuery,
  (newQuery) => {
    searchQuery.value = newQuery || '';
  },
  { immediate: true }
);

// 搜索按钮
const handleSearch = () => {
  if (!searchQuery.value.trim()) {
    ElMessage.warning('请输入搜索关键词');
    return;
  }
  router.push(`/search?q=${encodeURIComponent(searchQuery.value.trim())}`);
};

// 下拉菜单命令
const handleDropdownCommand = (command: string) => {
  if (command === 'personal-center') {
    router.push('/personal-center');
  } else if (command === 'login') {
    if(userStore.user) userStore.logout();
    router.push('/login');
  }
};
</script>

<style scoped>
.top-bar {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 20px;
  background-color: #fff;
  box-shadow: 0 2px 4px rgba(0, 0, 0, 0.1);
  z-index: 1000;
}

.project-name {
  font-size: 20px;
  font-weight: bold;
  color: #409eff;
  flex-shrink: 0;
}

.search-container {
  flex-grow: 1;
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0 20px;
}

.search-container .el-input {
  flex-grow: 1;
}

.user-menu {
  display: flex;
  align-items: center;
  gap: 5px;
  cursor: pointer;
  color: #409eff;
  flex-shrink: 0;
}
@media(max-width:650px){
  .project-name{display:none}
  .search-container{margin:0 14px 0 0;min-width:0}
}
</style>
