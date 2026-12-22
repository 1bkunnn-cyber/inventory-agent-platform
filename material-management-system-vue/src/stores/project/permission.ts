// src/stores/permission.ts
import { defineStore } from 'pinia';

export const usePathPermissionStore = defineStore('path-permission', {

  state: () => ({

    // 无用户信息时允许访问的路径
    publicPaths: [
      '/login',
      '/register',
      '/front',
      '/news',
      '/announcement',
      '/search'
    ] as string[],

    // 不允许访问的路径（黑名单）
    permissionRules: {
      EMPLOYEE: [
        '/admin',
        '/announcement-manage',
        '/news-manage',
        '/department-manage',
        '/vehicle-manage',
        '/employee-manage',
        '/material-type-manage',
        '/material-manage',
        '/feedback-manage',
        '/stock-analysis',
        '/warehouse-manage',
        '/transportation-manage',
        '/permission-manage'
      ],
      MANAGER: [],
      ADMIN: []
    } as Record<string, string[]>,
  }),

  getters: {

    getForbiddenPaths: (state) => (role: string) => {
      return state.permissionRules[role] || [];
    },

    getPublicPaths: (state) => state.publicPaths,
  },
});
