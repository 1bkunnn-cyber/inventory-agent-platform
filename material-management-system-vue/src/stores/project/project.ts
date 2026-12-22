// src/stores/project.ts
import { defineStore } from 'pinia';

export interface ProjectInfo {
  projectName: string;       // 项目名称
  projecVersion: string;     // 项目版本
  projecDescription: string; // 项目描述
}

export const useProjectStore = defineStore('project', {
  state: () => ({

    projectInfo: {
      projectName: '智能库存管理平台',
      projecVersion: '1.0.0',
      projecDescription: '库存对账、领用审批与智能助手',

    } as ProjectInfo,
  }),

  getters: {
    getProjectName: (state) => state.projectInfo.projectName,
    getProjecVersion: (state) => state.projectInfo.projecVersion,
    getProjecDescription: (state) => state.projectInfo.projecDescription,
  },
});