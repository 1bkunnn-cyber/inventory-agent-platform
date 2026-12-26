<script setup>
import { useProjectStore } from '@/stores/project/project'
const projectStore = useProjectStore()
import { computed, ref, watch, onMounted, onUnmounted, nextTick } from 'vue'
import {Search} from '@element-plus/icons-vue'
import { useRoute } from 'vue-router'
import { useUserStore } from './stores/user'
import { Grid, Box, Tickets, Download, Upload, DataAnalysis, House, Files, Van, User, Setting, Bell, ChatLineSquare, OfficeBuilding, Menu, SwitchButton, Collection } from '@element-plus/icons-vue'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import { ChatDotRound } from '@element-plus/icons-vue'
import './assets/work.css'
import InventoryInbox from './components/InventoryInbox.vue'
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
const finder=ref(), term=ref(''), searchInput=ref()
const results=computed(()=>groups.flatMap(([, ...links])=>links).filter(([path,label])=>
 visible(path)&&(label+' '+path).toLowerCase().includes(term.value.trim().toLowerCase())))
function search(){
 if(!finder.value)return
 term.value=''
 open.value=false
 finder.value.showModal()
 nextTick(()=>searchInput.value?.focus())
}
function shortcut(e){
 if(e.key==='Escape')open.value=false
 if(finder.value&&(e.ctrlKey||e.metaKey)&&e.key.toLowerCase()==='k'){e.preventDefault();search()}
}
onMounted(()=>window.addEventListener('keydown',shortcut))
onUnmounted(()=>window.removeEventListener('keydown',shortcut))
watch(()=>route.path,()=>{open.value=false;finder.value?.close()})
function logout(){account.logout();location.replace('/login')}
</script>
<template>
<el-config-provider :locale="zhCn">
<div v-if="title && account.user" class="workspace">
  <div v-if="open" class="veil" @click="open=false"></div>
  <aside :class="{open}">
    <strong><svg width="31" height="32" viewBox="0 0 32 32" aria-hidden="true"><path fill="#60e0bc" d="M2 9 16 1l14 8-14 8zM2 14l12 7v10L2 24z"/><path fill="#26a899" d="m18 21 12-7v10l-12 7z"/></svg>{{ projectStore.getProjectName }}</strong>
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
    <button class="launch" aria-label="搜索功能" @click="search"><el-icon><Search/></el-icon><span>搜索功能</span><kbd>Ctrl K</kbd></button>
    <InventoryInbox v-if="account.legacyAccess" :key="account.user.id+':'+role" :user="account.user"/>
    <router-link class="identity" to="/personal-center"><i aria-hidden="true">{{account.user.username?.slice(0,1).toUpperCase()}}</i><span>{{account.user.username}} · {{({ADMIN:'管理员',MANAGER:'审核员',EMPLOYEE:'员工'})[role] || role}}</span></router-link>
    <button aria-label="退出登录" title="退出登录" @click="logout"><el-icon><SwitchButton/></el-icon></button>
  </header>
  <dialog class="finder" aria-label="功能导航" ref="finder" @click.self="finder.close()">
   <div><div class="search-row"><el-icon><Search/></el-icon>
    <input ref="searchInput" v-model="term" aria-label="搜索页面" placeholder="搜索页面名称，例如「协同」" @keydown.enter.prevent="!$event.isComposing&&results.length&&finder.querySelector('a')?.click()">
    <button @click="finder.close()">关闭</button></div>
    <nav><router-link v-for="[path,label,icon] in results" :key="path" :to="'/'+path" @click="finder.close()"><el-icon><component :is="icon"/></el-icon>{{label}}</router-link>
    <p v-if="!results.length">没有匹配的页面，请换个关键词。</p></nav>
   </div>
  </dialog>
  <main><router-view :key="route.query.documentId||route.query.issueDay ? route.fullPath : route.path"/></main>
</div>
<router-view v-else/>
</el-config-provider>
</template>
