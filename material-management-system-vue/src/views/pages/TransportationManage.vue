<template>
  <div class="transportation-manage">
    <div class="content directory panel">
      <h2>运输调度 <small>{{ directoryRows.length }} / {{ transportationList.length }}</small></h2>
      <div class="operation-bar">
        <el-input clearable v-model="directoryTerm" placeholder="搜索任务ID或目的地" aria-label="搜索运输调度" />
        <el-button type="primary" :icon="Plus" @click="openAddDialog">添加运输任务</el-button>
      </div>
      <div class="card-list" v-loading="loading">
        <div
          v-for="item in directoryRows"
          :key="item.id"
          class="task-card"
        >
          <div class="card-header">
            <span class="card-icon">🚚</span>
            <span class="card-title">运输任务 #{{ item.id }}</span>
          </div>
          <div class="card-body">
            <div class="card-row">
              <span class="label">📍 目的地</span>
              <span class="value">{{ item.destination || '未填写' }}</span>
            </div>
            <div class="card-row">
              <span class="label">🚗 车辆</span>
              <span class="value vehicle-info">
                {{ getVehicleLabel(item.vehicleId) }}
                <el-tag :type="getVehicleStatus(item.vehicleId) === '使用中' ? 'danger' : 'success'" size="small" effect="dark" class="vehicle-status-tag">
                  {{ getVehicleStatus(item.vehicleId) || '未知' }}
                </el-tag>
              </span>
            </div>
            <div class="card-row">
              <span class="label">📅 创建时间</span>
              <span class="value time">{{ formatTime(item.createTime) }}</span>
            </div>
            <div class="card-row" v-if="item.expectedFinishTime">
              <span class="label">⏰ 预计到达</span>
              <span class="value" :class="{ 'time-expired': isExpired(item.expectedFinishTime) }">
                {{ formatTime(item.expectedFinishTime) }}
                <el-tag :type="isExpired(item.expectedFinishTime) ? 'danger' : 'warning'" size="small" effect="dark" class="expire-tag">
                  {{ formatDuration(calcRemainingMinutes(item.expectedFinishTime) || 0) }}
                </el-tag>
              </span>
            </div>
          </div>
          <div class="card-actions">
            <el-button type="primary" size="small" :icon="Edit" text @click="openEditDialog(item)">编辑</el-button>
            <el-button type="danger" size="small" :icon="Delete" text @click="handleDeleteTransportation(item.id)">删除</el-button>
          </div>
        </div>
        <el-empty v-if="!loading && !directoryRows.length" description="暂无匹配的运输任务" />
      </div>
    </div>

    <el-dialog
      :title="dialogTitle"
      v-model="dialogVisible"
      width="450px"
      @close="resetForm"
      :close-on-click-modal="false"
    >
      <el-form :model="form" :rules="rules" ref="formRef" label-width="80px">
        <el-form-item label="选择车辆" prop="vehicleId">
          <el-select
            v-model="form.vehicleId"
            placeholder="请选择运输车辆"
            style="width: 100%"
            filterable
            clearable
            :loading="loadingVehicles"
            @visible-change="handleVehicleSelectFocus"
          >
            <el-option
              v-for="option in vehicleOptions"
              :key="option.value"
              :label="option.label"
              :value="option.value"
              :disabled="option.disabled"
            />
            <el-option v-if="!vehicleOptions.length && !loadingVehicles" disabled label="无可用车辆" :value="null" />
          </el-select>
        </el-form-item>
        <el-form-item label="目的地" prop="destination">
          <el-input
            v-model="form.destination"
            placeholder="请输入目的地"
            :maxlength="100"
            clearable
          />
        </el-form-item>
        <el-form-item label="预计到达" prop="expectedMinutes">
          <el-input-number
            v-model="form.expectedMinutes"
            :min="0"
            :max="10080"
            :step="10"
            placeholder="预计多少分钟后到达（可选，到期自动释放车辆）"
            style="width: 100%"
            controls-position="right"
          />
          <div class="form-tip">单位：分钟，最大7天（10080分钟），留空则不自动释放</div>
        </el-form-item>
      </el-form>
      <template #footer>
        <span class="dialog-footer">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button type="primary" @click="submitForm" :loading="submitLoading">确定</el-button>
        </span>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed as deriveRows } from 'vue'
const directoryTerm = ref('')
const directoryRows = deriveRows(() => {
  const term = directoryTerm.value.trim().toLowerCase()
  return term ? transportationList.value.filter(row =>
    [row.id, row.destination].some(value => String(value ?? '').toLowerCase().includes(term))
  ) : transportationList.value
})

import { ref, onMounted } from 'vue';
import { ElMessage, ElMessageBox, type FormInstance, type FormRules } from 'element-plus';
import { Plus, Edit, Delete } from '@element-plus/icons-vue';
import { useTransportationStore, type Transportation, type TransportationPayload, type VehicleOption } from '@/stores/transportation';

const transportationStore = useTransportationStore();

const transportationList = ref<Transportation[]>([]);
const vehicleOptions = ref<VehicleOption[]>([]);
const loading = ref(false);
const loadingVehicles = ref(false);
const dialogVisible = ref(false);
const dialogTitle = ref('添加运输任务');
const isEdit = ref(false);
const submitLoading = ref(false);
const form = ref<TransportationPayload>({
  vehicleId: null,
  destination: '',
  expectedMinutes: undefined,
});
const formRef = ref<FormInstance>();

const rules = ref<FormRules>({
  vehicleId: [
    { required: true, message: '请选择运输车辆', trigger: 'change' },
  ],
  destination: [
    { required: true, message: '请输入目的地', trigger: 'blur' },
    { min: 1, max: 100, message: '目的地长度在 1 到 100 字符', trigger: 'blur' },
  ],
});

const fetchTransportations = async () => {
  loading.value = true;
  try {
    transportationList.value = await transportationStore.fetchTransportations();
  } catch (error) {
    transportationList.value = [];
  } finally {
    loading.value = false;
  }
};

const fetchVehicles = async () => {
  if (loadingVehicles.value) return;
  loadingVehicles.value = true;
  try {
    const vehiclesData = await transportationStore.fetchVehiclesForSelect();
    vehicleOptions.value = vehiclesData.map((v: any) => ({
      value: v.id,
      label: `${v.licensePlate || '未知车牌'} (${v.brand || ''} ${v.model || ''})`,
      disabled: v.status !== '可用',
    }));
  } catch (error) {
    vehicleOptions.value = [];
  } finally {
    loadingVehicles.value = false;
  }
};

const handleVehicleSelectFocus = async (visible: boolean) => {
  if (visible && !loadingVehicles.value) {
    await fetchVehicles();
  }
};

const getVehicleLabel = (vehicleId: number | null) => {
  if (!vehicleId) return '未分配车辆';
  const opt = vehicleOptions.value.find((v) => v.value === vehicleId);
  return opt ? opt.label : `车辆 #${vehicleId}`;
};

const getVehicleStatus = (vehicleId: number | null) => {
  if (!vehicleId) return null;
  const opt = vehicleOptions.value.find((v) => v.value === vehicleId);
  if (!opt) return null;
  return opt.disabled ? '使用中' : '可用';
};

const formatTime = (time: string | undefined) => {
  if (!time) return '-';
  return time.replace('T', ' ').substring(0, 19);
};

const isExpired = (time: string) => {
  if (!time) return false;
  return new Date(time).getTime() < Date.now();
};

const calcRemainingMinutes = (expectedFinishTime: string | undefined): number | undefined => {
  if (!expectedFinishTime) return undefined;
  const diff = new Date(expectedFinishTime).getTime() - Date.now();
  if (diff <= 0) return 0;
  return Math.ceil(diff / 60000);
};

const formatDuration = (minutes: number): string => {
  if (minutes <= 0) return '已到期';
  if (minutes < 60) return `${minutes}分钟`;
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  if (h < 24) return m > 0 ? `${h}小时${m}分钟` : `${h}小时`;
  const d = Math.floor(h / 24);
  const rh = h % 24;
  if (rh > 0 && m > 0) return `${d}天${rh}小时${m}分钟`;
  if (rh > 0) return `${d}天${rh}小时`;
  return `${d}天`;
};

const openAddDialog = async () => {
  isEdit.value = false;
  dialogTitle.value = '添加运输任务';
  resetForm();
  await fetchVehicles();
  dialogVisible.value = true;
};

const openEditDialog = async (row: Transportation) => {
  isEdit.value = true;
  dialogTitle.value = '编辑运输任务';
  await fetchVehicles();
  form.value = {
    id: row.id,
    vehicleId: row.vehicleId,
    destination: row.destination,
    expectedMinutes: calcRemainingMinutes(row.expectedFinishTime),
  };
  dialogVisible.value = true;
};

const submitForm = async () => {
  if (!formRef.value) return;
  await formRef.value.validate(async (valid) => {
    if (valid) {
      submitLoading.value = true;
      try {
        if (isEdit.value) {
          await transportationStore.updateTransportation(form.value);
          ElMessage.success('编辑成功');
        } else {
          await transportationStore.createTransportation({
            vehicleId: form.value.vehicleId,
            destination: form.value.destination,
            expectedMinutes: form.value.expectedMinutes,
          });
          ElMessage.success('添加成功');
        }
        dialogVisible.value = false;
        await Promise.all([fetchTransportations(), fetchVehicles()]);
      } catch (error) {
        console.error('提交错误:', error);
      } finally {
        submitLoading.value = false;
      }
    } else {
      ElMessage.error('请检查表单输入项');
    }
  });
};

const handleDeleteTransportation = async (id: number) => {
  try {
    await ElMessageBox.confirm('确定删除该运输任务吗？关联车辆将变为空闲。', '警告', {
      confirmButtonText: '确定删除',
      cancelButtonText: '取消',
      type: 'warning',
    });
    await transportationStore.deleteTransportation(id);
    ElMessage.success('删除成功');
    await Promise.all([fetchTransportations(), fetchVehicles()]);
  } catch (error: any) {
    if (error !== 'cancel') {
      console.error('删除错误:', error);
    }
  }
};

const resetForm = () => {
  if (formRef.value) {
    formRef.value.resetFields();
  }
  form.value = { vehicleId: null, destination: '', expectedMinutes: undefined };
};

onMounted(async () => {
  await Promise.all([fetchVehicles(), fetchTransportations()]);
});
</script>

<style scoped>
.transportation-manage {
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
  display: flex;
  justify-content: flex-start;
}

.card-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(360px, 1fr));
  gap: 20px;
}

.task-card {
  background: #fff;
  border-radius: 12px;
  border-left: 4px solid #409eff;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.06);
  padding: 20px;
  transition: transform 0.25s ease, box-shadow 0.25s ease;
  cursor: default;
}

.task-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 24px rgba(64, 158, 255, 0.15);
}

.card-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  padding-bottom: 10px;
  border-bottom: 1px solid #f0f0f0;
}

.card-icon {
  font-size: 22px;
}

.card-title {
  font-size: 16px;
  font-weight: 600;
  color: #303133;
}

.card-body {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 14px;
}

.card-row {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-row .label {
  color: #909399;
  font-size: 13px;
  white-space: nowrap;
  min-width: 80px;
}

.card-row .value {
  color: #303133;
  font-size: 13px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.card-row .value.vehicle-info {
  display: flex;
  align-items: center;
  gap: 8px;
}

.vehicle-status-tag {
  flex-shrink: 0;
}

.card-row .time {
  color: #909399;
  font-size: 12px;
}

.card-row .time-expired {
  color: #f56c6c;
  display: flex;
  align-items: center;
  gap: 6px;
}

.expire-tag {
  flex-shrink: 0;
}

.form-tip {
  color: #909399;
  font-size: 12px;
  margin-top: 4px;
  line-height: 1.4;
}

.card-actions {
  display: flex;
  justify-content: flex-end;
  gap: 4px;
  padding-top: 10px;
  border-top: 1px solid #f5f5f5;
}

.dialog-footer {
  text-align: right;
}
</style>
