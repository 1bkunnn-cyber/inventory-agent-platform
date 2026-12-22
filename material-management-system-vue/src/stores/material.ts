// src/stores/material.ts
import { defineStore } from 'pinia';
import axios from '@/plugins/axios';

// 物资数据接口
export interface Material {
  id: number;
  materialNumber: string;
  name: string;
  typeId: number;
  typeName: string;
  warehouseId: number;
  warehouseName: string;
  quantity: number;
  lowStock: boolean;
  status: string;
  createTime: string;
}

export const useMaterialStore = defineStore('material', {
  state: () => ({
    materials: [] as Material[],
  }),
  actions: {
    // 获取物资列表（无分页）
    async fetchMaterials() {
      try {
        const response = await axios.get('/materials');
        if (response.data.code === 200) {
          this.materials = response.data.data;
          return this.materials;
        }
        throw new Error(response.data.message || '获取物资失败');
      } catch (error) {
        throw new Error('获取物资失败');
      }
    },
    // 创建物资
    async createMaterial(data: { materialNumber: string; name: string; typeId: number; warehouseId: number; status: string }) {
      try {
        const response = await axios.post('/materials', data);
        if (response.data.code === 200) {
          return response.data.data;
        }
        throw new Error(response.data.message || '创建物资失败');
      } catch (error) {
        throw error;
      }
    },
    // 更新物资
    async updateMaterial({id,materialNumber,name,typeId,warehouseId,status}: Pick<Material, 'id' | 'materialNumber' | 'name' | 'typeId' | 'warehouseId' | 'status'>) {
      try {
        const response = await axios.put('/materials', {id,materialNumber,name,typeId,warehouseId,status});
        if (response.data.code === 200) {
          return response.data.data;
        }
        throw new Error(response.data.message || '更新物资失败');
      } catch (error) {
        throw error;
      }
    },
    // 删除物资
    async deleteMaterial(id: number) {
      try {
        const response = await axios.delete(`/materials/${id}`);
        if (response.data.code === 200) {
          return response.data.data;
        }
        throw new Error(response.data.message || '删除物资失败');
      } catch (error) {
        throw error;
      }
    },
    // 获取候选物资编号（后端基于已有记录生成 M001、M002...）
    async getNextCandidateNumber(): Promise<string> {
      try {
        const response = await axios.get('/materials/next-number');
        if (response.data.code === 200) {
          return response.data.data;
        }
        throw new Error(response.data.message || '获取候选编号失败');
      } catch (error) {
        throw error;
      }
    },
  },
});
