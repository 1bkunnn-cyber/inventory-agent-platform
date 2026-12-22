<script setup>
defineProps({current:Number,total:Number})
defineEmits(['change'])
</script>
<template>
 <div class="pages">
  <span>共 {{total}} 条</span>
  <el-pagination v-if="total>20" small background :pager-count="5"
   :current-page="current" :total="total" :page-size="20"
   layout="prev,pager,next" @current-change="$emit('change',$event)" />
 </div>
</template>
<style scoped>
.pages{display:flex;align-items:center;justify-content:space-between;gap:8px;flex-wrap:wrap;margin-top:18px;color:#65738b;font-size:13px}
</style>
