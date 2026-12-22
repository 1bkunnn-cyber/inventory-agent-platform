<template>
  <div class="menu-bar">
    <el-link
      v-for="(name, path) in menuNames"
      :key="path"
      :href="path"
      :underline="false"
      :class="{ active: $route.path === path || isActivePath(path) }"
      @click.prevent="handleMenuClick(path)"
    >
      {{ name }}
    </el-link>
  </div>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router';
import { useMenuStore } from '@/stores/project/menu';
import { useUserStore } from '@/stores/user';
import { computed } from 'vue';

const route = useRoute();
const router = useRouter();
const menuStore = useMenuStore();
const userStore = useUserStore();

const menuNames = computed<Record<string,string>>(() => ({
  ...menuStore.frontMenuNames,
  ...(userStore.user ? { '/dashboard': '工作台' } : { '/login': '登录' })
}));

// 处理子路由高亮
const isActivePath = (path: string) => {
  return route.path.includes(path) && path !== '/front';
};

// 处理菜单点击
const handleMenuClick = (path: string) => {
  try {
    router.push(path);
  } catch (error) {
    console.error('MenuLine: 导航失败:', error);
  }
};
</script>

<style scoped>
.menu-bar {
  display: flex;
  justify-content: center;
  gap: clamp(10px, 4vw, 30px);
  flex-wrap: wrap;
  padding: 20px 0;
  background-color: #f5f7fa;
}

.menu-bar .el-link {
  font-size: 16px;
  color: #333;
}

.menu-bar .el-link.active {
  color: #409eff;
  font-weight: bold;
}
</style>
