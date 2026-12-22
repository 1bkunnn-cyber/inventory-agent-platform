<script setup>
import { useProjectStore } from '@/stores/project/project'
const projectStore = useProjectStore()
import {ref} from 'vue'
import api from '@/plugins/axios'
import {useRouter} from 'vue-router'
import {useUserStore} from '@/stores/user'
import {Box,User,Lock} from '@element-plus/icons-vue'
const username=ref(''), password=ref(''), busy=ref(false), error=ref('')
const account=useUserStore(), router=useRouter()
async function login(){
 if(busy.value)return
 busy.value=true
 error.value=''
 try{
   const result=await account.login(username.value,password.value)
   if(!result.data?.token) throw Error(result.message || '登录失败')
   const teams=(await api.get('/flow/tenants')).data
   sessionStorage.removeItem('flowTeam')
   await router.replace(teams.some(t=>t.id===1)?'/dashboard':'/flow')
 }catch(e){error.value=e.response?.data?.message || e.message}
 finally{busy.value=false}
}
</script>
<template>
<div class="login">
<section>
 <strong><el-icon><Box/></el-icon> {{ projectStore.getProjectName }}</strong>
 <div><small>INTELLIGENT OPERATIONS</small><h1>智能业务协同平台</h1></div>
 <svg viewBox="0 0 560 335" aria-hidden="true">
  <defs>
   <g id="crate" stroke="#254ea6" stroke-width="1.4" stroke-linejoin="round">
    <path fill="#eaf5ff" d="M0 22 43 0 86 22 43 44Z"/>
    <path fill="#9ecaff" d="M0 22 43 44V92L0 70Z"/>
    <path fill="#488aff" d="M86 22 43 44V92L86 70Z"/>
    <path fill="#ffcd76" stroke="none" d="M17 31 60 9 69 13.5 26 36V51L17 46Z"/>
    <path stroke="white" stroke-width="4" d="M52 71 67 63"/>
   </g>
  </defs>
  <path fill="#376bdf" d="M5 205 292 60 552 192 265 334Z"/>
  <path fill="#639aff" d="M70 180 70 86 214 12 375 95 375 190 230 264Z"/>
  <path fill="#d1e6ff" d="M70 86 214 12 375 95 230 168Z"/>
  <path fill="#2050b7" d="M230 168 375 95V190L230 264Z"/>
  <path fill="#113683" d="M255 252V179L352 129V202Z"/>
  <path stroke="#badaff" stroke-width="5" d="M92 121 202 178M92 138 202 195"/>
  <use href="#crate" x="304" y="160"/><use href="#crate" x="350" y="184"/>
  <use href="#crate" x="259" y="184"/><use href="#crate" x="304" y="207"/>
  <use href="#crate" x="304" y="158"/><use href="#crate" x="103" y="174"/>
  <path fill="none" stroke="white" stroke-dasharray="13 8" stroke-width="3" d="M60 219 265 322 301 304M440 228 510 192 398 136"/>
 </svg>
</section>
<form @submit.prevent="login">
 <h2>登录系统</h2><p>请使用您的工作账号登录</p>
 <label>用户名<el-input v-model.trim="username" autocomplete="username" :prefix-icon="User" size="large" placeholder="请输入用户名"/></label>
 <label>密码<el-input v-model="password" autocomplete="current-password" :prefix-icon="Lock" size="large" placeholder="请输入密码" type="password" show-password/></label>
 <div role="alert">{{error}}</div>
 <el-button type="primary" native-type="submit" :loading="busy" :disabled="!username || !password">登录</el-button>
 <footer><router-link to="/front">信息门户</router-link><router-link to="/register">注册账号</router-link></footer>
</form>
</div>
</template>
<style scoped>
.login{display:grid;grid-template-columns:1fr 1fr;min-height:100vh;background:white;color:#162947}
section{padding:6% 10%;background:linear-gradient(145deg,#0e2550,#144abb 75%,#2968ed);color:white;display:flex;flex-direction:column;justify-content:space-between;gap:30px}
strong{display:flex;align-items:center;gap:12px;font-size:20px}
.el-icon{font-size:29px}
small{color:#abcaff;letter-spacing:3px}
h1{font-size:clamp(29px,3vw,50px);margin:12px 0 0}
svg{max-height:46vh}
form{width:min(78%,365px);margin:auto;font-size:14px}
h2{font-size:30px;margin:0}
p{color:#71819c;margin:10px 0 38px}
label{display:block;margin-top:22px}
.el-input{margin-top:9px;--el-component-size-large:46px}
[role=alert]{color:#c33131;min-height:24px;margin:9px 0}
.el-button{width:100%;height:46px;font-size:16px}
footer{display:flex;justify-content:space-between;margin-top:25px}
a{color:#265ee8;text-decoration:none}
@media(max-width:720px){.login{display:block}section div,svg{display:none}form{padding:12vw 0}}
</style>
