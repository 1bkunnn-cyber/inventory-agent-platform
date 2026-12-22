// src/router/index.js
import { createRouter, createWebHistory } from 'vue-router';
import { ElMessage } from 'element-plus';

import { useUserStore } from '@/stores/user';
import { usePermissionStore } from '@/stores/permission';

const routes = [
  ...['flow','studio','knowledge'].map(path=>({path:'/'+path,component:()=>import('@/views/Flow.vue')})),
  { path: '/assistant', component: () => import('@/views/Assistant.vue') },
  { path: '/', redirect: '/dashboard' },
  { path: '/dashboard', name: 'Dashboard', component: () => import('@/views/DashboardView.vue') },
  { path: '/stock-analysis', name: 'StockAnalysis', component: () => import('@/views/pages/StockAnalysis.vue') },
  { path: '/front', name: 'FrontFrame', component: () => import('../views/FrontFrame_Pro.vue') },
  { path: '/admin', name: 'AdminFrame', redirect: '/dashboard' },

  { path: '/login', name: 'LoginView', component: () => import('../views/auth/LoginView_Pro.vue') },
  { path: '/register', name: 'RegisterView', component: () => import('../views/auth/RegisterView.vue') },

  { path: '/news', name: 'NewsView', component: () => import('@/views/front/NewsView.vue') },
  { path: '/news/:id', name: 'NewsDetail', component: () => import('../views/pages/NewsDetail.vue') },
  { path: '/announcement', name: 'AnnounceView', component: () => import('@/views/front/AnnounceView.vue') },
  { path: '/personal-center', name: 'PersonalCenterView', component: () => import('@/views/front/PersonalCenterView.vue') },
  { path: '/search', name: 'SearchResults', component: () => import('@/views/front/SearchResults.vue') },

  { path: '/announcement-manage', name: 'AnnouncementManage', component: () => import('@/views/pages/AnnouncementManage.vue') },
  { path: '/news-manage', name: 'NewsManage', component: () => import('@/views/pages/NewsManage.vue') },
  { path: '/department-manage', name: 'DepartmentManage', component: () => import('@/views/pages/DepartmentManage.vue') },
  { path: '/vehicle-manage', name: 'VehicleManage', component: () => import('@/views/pages/VehicleManage.vue') },
  { path: '/employee-manage', name: 'EmployeeManage', component: () => import('@/views/pages/EmployeeManage.vue') },
  { path: '/material-type-manage', name: 'MaterialTypeManage', component: () => import('@/views/pages/MaterialTypeManage.vue') },
  { path: '/material-manage', name: 'MaterialManage', component: () => import('@/views/pages/MaterialManage.vue') },
  { path: '/warehouse-manage', name: 'WarehouseManage', component: () => import('@/views/pages/WarehouseManage.vue') },
  { path: '/material-inbound-manage', name: 'MaterialInboundManage', component: () => import('@/views/pages/MaterialInboundManage.vue') },
  { path: '/material-outbound-manage', name: 'MaterialIOutboundManage', component: () => import('@/views/pages/MaterialIOutboundManage.vue') },
  { path: '/feedback-manage', name: 'FeedbackManage', component: () => import('@/views/pages/FeedbackManage.vue') },
  { path: '/application-manage', name: 'ApplicationManage', component: () => import('@/views/pages/ApplicationManage.vue') },
  { path: '/transportation-manage', name: 'TransportationManage', component: () => import('@/views/pages/TransportationManage.vue') },
  { path: '/permission-manage', name: 'PermissionManage', component: () => import('@/views/pages/PermissionManage.vue') },
];

const router = createRouter({
  history: createWebHistory(),
  routes
});

router.beforeEach(async (to, from, next) => {

  const { usePathPermissionStore } = await import('@/stores/project/permission');

  const userStore = useUserStore();
  const pathPermissionStore = usePathPermissionStore();
  const permissionStore = usePermissionStore();

  const user = userStore.user;
  const userRole = user?.role;
  const publicPaths = pathPermissionStore.publicPaths;

  // 1. 检查是否是公共路径（直接放行）
  if (publicPaths.some(path => to.path === path || to.path.startsWith(path + "/"))) {
    return next();
  }

  // 2. 如果未登录且访问非公共路径，强制跳转到登录页
  if (!user || !localStorage.getItem('token')) {
    return next('/login');
  }

  if (userStore.legacyAccess === null) await userStore.checkLegacyAccess().catch(() => false);
  if (!userStore.legacyAccess && !['/flow','/studio','/knowledge','/personal-center'].includes(to.path)) return next('/flow');

  if (to.path === '/permission-manage' && userRole !== 'MANAGER') return next('/dashboard');
  if (['/flow','/studio','/knowledge','/assistant'].includes(to.path)) return next();
  if (['/dashboard','/application-manage','/material-inbound-manage','/material-outbound-manage','/personal-center'].includes(to.path)) return next();
  // 3. 管理员和经理角色默认拥有全量权限
  if (userRole === 'ADMIN' || userRole === 'MANAGER') {
    return next();
  }

  // 4. 加密动态授权检查（管理员可能为授权了某些管理页面）
  if (Object.keys(permissionStore.permissions).length === 0) {
    await permissionStore.fetchPermissions().catch(() => ({}));
  }
  const userCustomPermissions = permissionStore.permissions[user.id] || [];
  if (userCustomPermissions.some(p => to.path.startsWith(p))) {
    return next();
  }

  // 5. 检查基于角色的默认受限路径（黑名单）
  const restrictedPaths = pathPermissionStore.getForbiddenPaths(userRole || '');
  if (restrictedPaths.some(path => to.path.startsWith(path))) {
    ElMessage.error('权限不足，无法访问该页面');
    return next('/dashboard');
  }

  next();
});

export default router;
