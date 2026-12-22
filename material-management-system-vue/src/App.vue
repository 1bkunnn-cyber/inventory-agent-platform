<script setup>
import { useProjectStore } from '@/stores/project/project'
const projectStore = useProjectStore()
import { computed, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useUserStore } from './stores/user'
import { Grid, Box, Tickets, Download, Upload, DataAnalysis, House, Files, Van, User, Setting, Bell, ChatLineSquare, OfficeBuilding, Menu, SwitchButton, Collection } from '@element-plus/icons-vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { ChatDotRound } from '@element-plus/icons-vue'
import './assets/work.css'
const route = useRoute()
const account = useUserStore()
const open = ref(false)
const groups = [
 ['业务协同',['dashboard','工作台',Grid],['flow','协同中心',Tickets],['studio','Agent Studio',Setting],['knowledge','团队知识库',Collection]],
 ['示范中心 · 库存与领用',['assistant','物资助手',ChatDotRound],['material-manage','库存台账',Box],['application-manage','领用申请',Tickets],['material-inbound-manage','入库管理',Download],['material-outbound-manage','出库管理',Upload],['stock-analysis','库存分析',DataAnalysis]],
 ['基础资料',['warehouse-manage','仓库管理',House],['material-type-manage','物资分类',Files],['transportation-manage','运输任务',Van],['vehicle-manage','车辆管理',Van]],
 ['组织与系统',['employee-manage','员工管理',User],['department-manage','部门管理',OfficeBuilding],['permission-manage','权限管理',Setting],['announcement-manage','公告管理',Bell],['news-manage','新闻管理',Collection],['feedback-manage','意见反馈',ChatLineSquare],['personal-center','个人中心',User],['front','信息门户',House]]
]
const role = computed(()=>account.user?.role)
const title = computed(()=>route.path!='/front' && groups.flat().find(item=>'/'+item[0]===route.path)?.[1])
function visible(path){
 if(!account.legacyAccess) return ['flow','studio','knowledge','personal-center'].includes(path)
 if(role.value==='MANAGER') return true
 if(role.value==='ADMIN') return path!=='permission-manage'
 return ['flow','studio','knowledge','dashboard','assistant','application-manage','material-inbound-manage','material-outbound-manage','personal-center','front'].includes(path)
}
watch(()=>route.path,()=>open.value=false)
function logout(){account.logout();location.replace('/login')}
</script>
<template>
<el-config-provider :locale="zhCn">
<div v-if="title && account.user" class="workspace">
  <div v-if="open" class="veil" @click="open=false"></div>
  <aside :class="{open}">
    <strong><el-icon><Box/></el-icon>{{ projectStore.getProjectName }}</strong>
    <template v-for="[group,...links] in groups" :key="group">
      <small v-if="links.some(([path])=>visible(path))">{{group}}</small>
      <router-link v-for="[path,label,icon] in links.filter(([p])=>visible(p))" :key="path" :to="'/'+path" @click="open=false">
        <el-icon><component :is="icon"/></el-icon>{{label}}
      </router-link>
    </template>
  </aside>
  <header>
    <button class="toggle" aria-label="菜单" :aria-expanded="open" @click="open=true"><el-icon><Menu/></el-icon></button>
    <b>{{title}}</b>
    <router-link to="/personal-center">{{account.user.username}} · {{({ADMIN:'管理员',MANAGER:'审核员',EMPLOYEE:'员工'})[role] || role}}</router-link>
    <button aria-label="退出登录" title="退出登录" @click="logout"><el-icon><SwitchButton/></el-icon></button>
  </header>
  <main><router-view :key="route.path"/></main>
</div>
<router-view v-else/>
</el-config-provider>
</template>
