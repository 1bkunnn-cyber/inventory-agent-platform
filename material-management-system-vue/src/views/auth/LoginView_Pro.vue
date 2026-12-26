<script setup>
import { useProjectStore } from '@/stores/project/project'
const projectStore = useProjectStore()
import {ref} from 'vue'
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
   const legacy=await account.checkLegacyAccess()
   sessionStorage.removeItem('flowTeam')
   await router.replace(legacy?'/dashboard':'/flow')
 }catch(e){error.value=e.response?.data?.message || e.message}
 finally{busy.value=false}
}
</script>
<template>
<div class="login">
 <section class="intro">
  <strong><el-icon><Box/></el-icon>{{ projectStore.getProjectName }}</strong>
  <div class="headline">
   <small>WORKSPACE　/　智能业务协同平台</small>
   <h1>让每件物资，<br>都有清晰的去向。</h1>
   <p>从申请、审批到发放与盘点，团队共享同一份记录。</p>
  </div>
  <svg class="scene" viewBox="0 0 520 252" aria-hidden="true">
   <defs>
    <linearGradient id="floor" x2="0" y2="1"><stop stop-color="#246363"/><stop offset="1" stop-color="#183d49"/></linearGradient>
    <g id="crate" stroke="#163846" stroke-width="1.3" stroke-linejoin="round">
     <path fill="#f6f2d9" d="M0 16 32 0 64 16 32 32Z"/>
     <path fill="#e4c599" d="M0 16 32 32V68L0 52Z"/>
     <path fill="#b08e66" d="M64 16 32 32V68L64 52Z"/>
     <path fill="#e7ac54" stroke="none" d="M12 22 44 6 52 10 20 26V39L12 35Z"/>
     <path stroke="#fff8e9" stroke-width="6" d="M40 44 53 37.5"/>
    </g>
    <g id="rack">
     <path fill="#478e87" d="M0 18 36 0 136 50 100 68Z"/>
     <path fill="#246064" d="M0 18 100 68V76L0 26Z"/>
     <path fill="#69b9ab" d="M100 68 136 50V58L100 76Z"/>
     <use href="#crate" transform="translate(7 -13) scale(.82)"/>
     <use href="#crate" transform="translate(52 9.5) scale(.82)"/>
    </g>
    <g id="pin"><circle r="16" fill="#79ecc7"/><path d="M-7 0 -2 5 7 -5" fill="none" stroke="#164642" stroke-width="3" stroke-linecap="round"/></g>
   </defs>
   <path fill="url(#floor)" stroke="#43847f" d="M8 130 226 21 510 163 340 248 227 191 179 215Z"/>
   <path d="M57 131 179 192 213 175 260 198 385 136 465 176" stroke="#82f2ca" stroke-width="2" stroke-dasharray="6 5" fill="none"/>
   <g transform="translate(105 49)">
    <use href="#rack" y="51"/><use href="#rack"/>
    <path stroke="#b3f1e3" stroke-width="3" d="M0 0V78M100 48V128M136 30V110"/>
   </g>
   <use href="#crate" x="265" y="99"/>
   <use href="#crate" x="340" y="143"/>
   <path d="M301 86V59H358M410 138V95H456" fill="none" stroke="#85c6bb"/>
   <use href="#pin" x="358" y="59"/><use href="#pin" x="456" y="95"/>
   <path d="M35 131 57 120 79 131 57 142Z" fill="#76e2be"/>
   <path fill="#8af6cd" d="M453 180 473 180 468 168Z"/>
  </svg>
 </section>
 <main>
  <div class="auth-box">
   <slot>
    <form @submit.prevent="login">
     <h2>登录系统</h2><p>请使用您的工作账号登录</p>
     <label>用户名<el-input v-model.trim="username" autocomplete="username" :prefix-icon="User" size="large" placeholder="请输入用户名"/></label>
     <label>密码<el-input v-model="password" autocomplete="current-password" :prefix-icon="Lock" size="large" placeholder="请输入密码" type="password" show-password/></label>
     <div role="alert">{{error}}</div>
     <el-button type="primary" native-type="submit" :loading="busy" :disabled="!username || !password">登录</el-button>
     <footer><router-link to="/front">信息门户</router-link><router-link to="/register">注册账号</router-link></footer>
    </form>
   </slot>
  </div>
 </main>
</div>
</template>
<style scoped>
.login{--el-color-primary:#087f73;--el-color-primary-light-3:#0a9282;--el-color-primary-dark-2:#04625a;--el-color-primary-light-5:#76b8ae;--el-border-color:#cedbd9;display:grid;grid-template-columns:minmax(0,1fr) minmax(420px,1fr);min-height:100vh;min-height:100dvh;background:#f4f8f7;color:#102735;font-size:14px}
.intro{display:flex;flex-direction:column;gap:32px;justify-content:space-between;background:radial-gradient(ellipse at 80% 75%,#195358 0%,transparent 60%),#102735;color:#fff;padding:clamp(32px,6vh,72px) 11%;position:relative;overflow:hidden}
.intro:before{content:'';position:absolute;inset:0;pointer-events:none;background-image:radial-gradient(#d1ffff24 1px,transparent 1px);background-size:25px 25px;mask-image:linear-gradient(140deg,transparent 35%,black)}
strong{display:flex;align-items:center;gap:12px;font:700 23px/1.2 system-ui;letter-spacing:-.6px}
strong .el-icon{background:#92efce;color:#102735;padding:7px;border-radius:11px;font-size:24px}
small{color:#94e5cb;letter-spacing:2px;font-size:12px}
h1{font-size:clamp(32px,3.35vw,60px);line-height:1.32;margin:20px 0}
.headline p{font-size:15px;color:#bed3d8;line-height:1.8;margin:0}
.scene{position:relative;width:100%;max-height:35vh;align-self:center}
main{display:grid;place-items:center;min-width:0;padding:32px}
.auth-box{width:min(100%,440px);box-sizing:border-box;padding:clamp(26px,3vw,48px);border:1px solid #dbe7e3;border-radius:22px;box-shadow:0 18px 50px #1639310a;background:white}
.auth-box :deep(h2){font-size:28px;line-height:1.4;margin:0}
.auth-box :deep(p){color:#60767c;margin:9px 0 28px;line-height:1.7}
label{display:block;margin-top:22px}
label .el-input{margin-top:9px}
.auth-box :deep(.el-input__wrapper){border-radius:10px;min-height:44px;box-sizing:border-box}
[role=alert]{color:#b52f36;min-height:21px;margin:8px 0}
.auth-box :deep(.el-button){width:100%;height:46px;border-radius:10px;font-size:16px;letter-spacing:.12em}
footer{display:flex;justify-content:space-between;margin-top:23px}
a{color:#087f73;text-decoration:none}
a:hover{text-decoration:underline}
@media(max-width:800px){.login{display:block}.intro{padding:24px 7% 70px}.headline{display:none}.scene{position:absolute;width:152px;right:0;top:2px}strong{font-size:20px}main{position:relative;margin-top:-50px;padding:0 5% 26px}.auth-box{padding:28px 22px}.auth-box :deep(h2){font-size:24px}}
@media(max-width:350px){.scene{width:116px}}
</style>
