<template>
  <div class="stock-analysis">
    <div class="content">

      <div class="page-title">
        <h1>库存分析</h1>
        <p class="subtitle">基于历史出库数据，预测物资消耗趋势，生成智能补货建议</p>
      </div>

      <!-- 分析概览 -->
      <el-row :gutter="20" class="overview-cards">
        <el-col :xs="12" :sm="6">
          <div class="overview-card card-total">
            <div class="card-icon">📦</div>
            <div class="card-info">
              <div class="card-value">{{ totalMaterials }}</div>
              <div class="card-label">物资种类</div>
            </div>
          </div>
        </el-col>
        <el-col :xs="12" :sm="6">
          <div class="overview-card card-warning">
            <div class="card-icon">⚠️</div>
            <div class="card-info">
              <div class="card-value">{{ warningCount }}</div>
              <div class="card-label">即将耗尽（≤7天）</div>
            </div>
          </div>
        </el-col>
        <el-col :xs="12" :sm="6">
          <div class="overview-card card-danger">
            <div class="card-icon">🔴</div>
            <div class="card-info">
              <div class="card-value">{{ dangerCount }}</div>
              <div class="card-label">紧急补货</div>
            </div>
          </div>
        </el-col>
        <el-col :xs="12" :sm="6">
          <div class="overview-card card-safe">
            <div class="card-icon">✅</div>
            <div class="card-info">
              <div class="card-value">{{ safeCount }}</div>
              <div class="card-label">库存充足（＞30天）</div>
            </div>
          </div>
        </el-col>
      </el-row>

      <!-- 智能预测表格 -->
      <el-card class="analysis-card">
        <template #header>
          <div class="card-header">
            <span>📊 库存消耗预测 & 智能补货建议</span>
            <el-tag effect="plain" size="small">基于近30天出库数据</el-tag>
          </div>
        </template>

        <el-table
          :data="analysisData"
          stripe
          border
          :default-sort="{ prop: 'daysRemaining', order: 'ascending' }"
          v-loading="loading"
          empty-text="暂无数据，请确保有物资和出库记录"
        >
          <el-table-column prop="name" label="物资名称" min-width="120" />
          <el-table-column prop="currentStock" label="当前库存" width="100" align="center" sortable />
          <el-table-column prop="totalOutbound30d" label="近30天出库" width="110" align="center" sortable />
          <el-table-column prop="dailyConsumption" label="日均消耗" width="100" align="center" sortable>
            <template #default="{ row }">
              {{ row.dailyConsumption > 0 ? row.dailyConsumption.toFixed(1) : '-' }}
            </template>
          </el-table-column>
          <el-table-column prop="daysRemaining" label="预计可用天数" width="140" align="center" sortable>
            <template #default="{ row }">
              <el-tag
                :type="getDaysTagType(row.daysRemaining)"
                effect="dark"
                round
              >
                {{ row.daysRemaining === Infinity ? '充足' : row.daysRemaining + ' 天' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="风险等级" width="110" align="center">
            <template #default="{ row }">
              <span :class="['risk-badge', 'risk-' + row.riskLevel]">
                {{ row.riskLabel }}
              </span>
            </template>
          </el-table-column>
          <el-table-column label="💡 智能补货建议" min-width="200">
            <template #default="{ row }">
              <div v-if="row.suggestion" class="suggestion">
                <el-icon color="#E6A23C"><WarningFilled /></el-icon>
                <span>{{ row.suggestion }}</span>
              </div>
              <span v-else class="no-suggestion">库存充足，暂无需补货</span>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <!-- 说明卡片 -->
      <el-card class="note-card">
        <template #header>
          <span>💡 算法说明</span>
        </template>
        <el-descriptions :column="1" border size="small">
          <el-descriptions-item label="日均消耗">近30天内该物资出库总量 ÷ 30</el-descriptions-item>
          <el-descriptions-item label="预计可用天数">当前库存 ÷ 日均消耗</el-descriptions-item>
          <el-descriptions-item label="建议补货量">日均消耗 × 30天安全周期 − 当前库存</el-descriptions-item>
          <el-descriptions-item label="风险等级">
            <el-tag type="danger" size="small" effect="dark" round>紧急</el-tag> ≤3天 &nbsp;
            <el-tag type="warning" size="small" effect="dark" round>预警</el-tag> ≤7天 &nbsp;
            <el-tag type="info" size="small" effect="dark" round>关注</el-tag> ≤30天 &nbsp;
            <el-tag type="success" size="small" effect="dark" round>安全</el-tag> ＞30天
          </el-descriptions-item>
        </el-descriptions>
      </el-card>

    </div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed, onMounted } from 'vue';
import { WarningFilled } from '@element-plus/icons-vue';
import { useMaterialStore, type Material } from '@/stores/material';
import { useMaterialOutboundStore, type MaterialOutbound } from '@/stores/outbound';

const materialStore = useMaterialStore();
const outboundStore = useMaterialOutboundStore();

const loading = ref(false);
const allMaterials = ref<Material[]>([]);
const allOutbounds = ref<MaterialOutbound[]>([]);

interface AnalysisRow {
  name: string;
  currentStock: number;
  totalOutbound30d: number;
  dailyConsumption: number;
  daysRemaining: number;
  riskLevel: string;
  riskLabel: string;
  suggestion: string;
}

// 计算分析数据
const analysisData = computed<AnalysisRow[]>(() => {
  const now = new Date();
  const thirtyDaysAgo = new Date(now.getTime() - 30 * 24 * 60 * 60 * 1000);

  return allMaterials.value.map(material => {
    // 统计该物资近30天已通过的出库记录总量
    const recentOutbounds = allOutbounds.value.filter(o =>
      o.materialId === material.id
      && o.outboundTime
      && new Date(o.outboundTime) >= thirtyDaysAgo
      && ['通过','APPROVED'].includes(o.status)
    );
    const totalOutbound30d = recentOutbounds.reduce((sum, o) => sum + (o.quantity || 0), 0);

    const dailyConsumption = totalOutbound30d / 30;
    const daysRemaining = dailyConsumption > 0
      ? Math.round(material.quantity / dailyConsumption)
      : (material.quantity > 0 ? Infinity : 0);

    // 风险等级
    let riskLevel = 'safe';
    let riskLabel = '安全';
    if (daysRemaining <= 3) { riskLevel = 'danger'; riskLabel = '紧急'; }
    else if (daysRemaining <= 7) { riskLevel = 'warning'; riskLabel = '预警'; }
    else if (daysRemaining <= 30) { riskLevel = 'attention'; riskLabel = '关注'; }

    // 智能补货建议
    let suggestion = '';
    if (dailyConsumption > 0 && daysRemaining <= 30) {
      const suggestQty = Math.ceil(dailyConsumption * 30 - material.quantity);
      if (suggestQty > 0) {
        if (daysRemaining <= 3) {
          suggestion = `⚡ 紧急采购 ${suggestQty} 件（仅剩 ${daysRemaining} 天用量）`;
        } else if (daysRemaining <= 7) {
          suggestion = `⚠️ 建议尽快采购 ${suggestQty} 件（满足30天需求）`;
        } else {
          suggestion = `建议采购 ${suggestQty} 件（补充至30天安全库存）`;
        }
      }
    } else if (material.quantity === 0) {
      suggestion = '⚡ 库存已清零，请立即补货';
    }

    return {
      name: material.name,
      currentStock: material.quantity,
      totalOutbound30d,
      dailyConsumption,
      daysRemaining,
      riskLevel,
      riskLabel,
      suggestion,
    };
  }).sort((a, b) => {
    // 按风险排序：紧急 > 预警 > 关注 > 安全
    const order: Record<string, number> = { danger: 0, warning: 1, attention: 2, safe: 3 };
    return (order[a.riskLevel] ?? 4) - (order[b.riskLevel] ?? 4);
  });
});

// 统计卡片
const totalMaterials = computed(() => analysisData.value.length);
const dangerCount = computed(() => analysisData.value.filter(r => r.riskLevel === 'danger').length);
const warningCount = computed(() => analysisData.value.filter(r => r.riskLevel === 'danger' || r.riskLevel === 'warning').length);
const safeCount = computed(() => analysisData.value.filter(r => r.riskLevel === 'safe').length);

const getDaysTagType = (days: number) => {
  if (days <= 3) return 'danger';
  if (days <= 7) return 'warning';
  if (days <= 30) return 'info';
  return 'success';
};

onMounted(async () => {
  loading.value = true;
  try {
    const [materials, outbounds] = await Promise.all([
      materialStore.fetchMaterials(),
      outboundStore.fetchOutbounds(),
    ]);
    allMaterials.value = materials;
    allOutbounds.value = outbounds;
  } catch (e) {
    console.error('加载数据失败:', e);
  } finally {
    loading.value = false;
  }
});
</script>

<style scoped>
.stock-analysis {
  min-height: 100vh;
  background-color: #f5f7fa;
}

.content {
  padding-top: 60px;
  width: 90%;
  max-width: 1400px;
  margin: 0 auto;
  padding-bottom: 40px;
}

.page-title {
  text-align: center;
  margin-bottom: 28px;
}

.page-title h1 {
  font-size: 26px;
  color: #303133;
  margin: 10px 0 5px;
}

.subtitle {
  color: #909399;
  font-size: 14px;
  margin: 0;
}

/* 概览卡片 */
.overview-cards {
  margin-bottom: 24px;
}

.overview-card {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 18px 20px;
  border-radius: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
  color: white;
  transition: transform 0.2s;
}

.overview-card:hover {
  transform: translateY(-3px);
}

.card-total { background: linear-gradient(135deg, #667eea 0%, #764ba2 100%); }
.card-warning { background: linear-gradient(135deg, #f6d365 0%, #fda085 100%); }
.card-danger { background: linear-gradient(135deg, #f093fb 0%, #f5576c 100%); }
.card-safe { background: linear-gradient(135deg, #43e97b 0%, #38f9d7 100%); }

.card-icon { font-size: 32px; }
.card-value { font-size: 26px; font-weight: bold; line-height: 1.2; }
.card-label { font-size: 12px; opacity: 0.9; }

/* 分析卡片 */
.analysis-card {
  margin-bottom: 20px;
  border-radius: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-weight: 600;
  font-size: 16px;
}

/* 风险等级 */
.risk-badge {
  display: inline-block;
  padding: 2px 10px;
  border-radius: 20px;
  font-size: 12px;
  font-weight: 600;
}

.risk-danger { background: #FEF0F0; color: #F56C6C; }
.risk-warning { background: #FDF6EC; color: #E6A23C; }
.risk-attention { background: #F4F4F5; color: #909399; }
.risk-safe { background: #F0F9EB; color: #67C23A; }

/* 补货建议 */
.suggestion {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
  color: #E6A23C;
  font-weight: 500;
}

.no-suggestion {
  font-size: 13px;
  color: #C0C4CC;
}

/* 说明卡片 */
.note-card {
  border-radius: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
}
</style>
