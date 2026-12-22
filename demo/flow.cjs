// Explicit, mutating scenario for synthetic demo data only. Two independent sessions.
const {chromium}=require('../material-management-system-vue/node_modules/playwright-core')
const assert=require('node:assert/strict')
const root='http://127.0.0.1:15173'
const button=(page,name)=>page.getByRole('button',{name,exact:true})
const reason='实验室路由器更换 · '+Date.now()
;(async()=>{
 const browser=await chromium.launch({channel:'msedge'})
 const failed=[]
 async function login(name){
   const p=await browser.newPage({viewport:{width:1440,height:920},deviceScaleFactor:.8})
   p.setDefaultTimeout(12000)
   p.on('pageerror',e=>failed.push(e.message))
   p.on('response',r=>{if(r.status()>=400)failed.push([r.url(),r.status()])})
   await p.goto(root+'/login')
   await p.locator('input').first().fill(name)
   await p.locator('input[type=password]').fill('Demo2026!')
   await p.locator('button[type=submit]').click()
   await p.waitForURL('**/dashboard')
   await p.getByText('物资种类',{exact:true}).waitFor()
   return p
 }
 try{
   const staff=await login('staff')
   await button(staff,'新建申请').click()
   const dialog=staff.getByRole('dialog')
   await dialog.locator('.el-select').first().click()
   await staff.getByRole('option',{name:/工业路由器/}).first().click()
   await dialog.locator('textarea').fill(reason)
   const created=staff.waitForResponse(r=>r.request().method()==='POST'&&r.url().endsWith('/material-applications'))
   await button(dialog,'提交').click()
   const result=await created
   assert(result.ok())
   assert(result.request().headers()['idempotency-key'])
   const id=(await result.json()).data.id
   const mgr=await login('manager')
   await mgr.goto(root+'/application-manage',{waitUntil:'networkidle'})
   await mgr.getByPlaceholder('搜索物资、申请人或原因').fill(reason)
   await mgr.waitForResponse(r=>r.url().includes('/material-applications/page?')&&decodeURIComponent(r.url()).includes(reason.split(' · ')[1]))
   await button(mgr.getByRole('row').filter({hasText:'工业路由器'}).first(),'审核').click()
   await mgr.getByRole('dialog').getByText(reason,{exact:false}).waitFor()
   const approved=mgr.waitForResponse(r=>r.url().endsWith('/material-applications/review'))
   await button(mgr,'确认审核').click()
   const approval=await approved
   assert(approval.ok())
   assert.equal((await approval.json()).data.id,id)
   await mgr.goto(root+'/material-manage',{waitUntil:'networkidle'})
   await mgr.getByText('历史告警',{exact:true}).click()
   for(let i=0;i<12;i++){
     if(await mgr.getByRole('row').filter({hasText:'工业路由器'}).count())break
     await mgr.waitForTimeout(1000)
     await button(mgr,'刷新').first().click()
   }
   await mgr.getByRole('row').filter({hasText:'工业路由器'}).first().waitFor()
   await mgr.screenshot({path:'logs/portfolio/alerts.png',animations:'disabled'})
   await mgr.getByText('库存对账',{exact:true}).click()
   await mgr.getByText(/共核对 [1-9][0-9]* 种物资，发现 0 项差异/).waitFor()
   assert.deepEqual(failed,[])
   console.log('Two-session submit, search, review, alert and reconciliation passed:',id)
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
