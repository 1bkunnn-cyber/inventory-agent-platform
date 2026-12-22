<!-- src/views/AdminFrame.vue -->
<template>
  <div class="admin-frame">
    <TopBar />
    <div class="content">
      <MenuLine />
    </div>
  </div>
</template>

<script setup lang="ts">
import TopBar from '@/components/TopBar.vue';
import MenuLine from '@/components/MenuLine.vue';
</script>

<style scoped>
.admin-frame {
  min-height: 100vh;
  background-color: #f5f7fa;
}

.content {
  padding-top: 60px;
  width: 80%;
  margin: 0 auto;
  padding-bottom: 60px;
}
</style>