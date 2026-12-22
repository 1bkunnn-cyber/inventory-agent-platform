// npm test uses an in-memory production build. All browser requests are intercepted.
import { strict as assert } from 'node:assert'
import { build } from 'vite'
import { chromium } from 'playwright-core'

const {output}=await build({
  logLevel:'warn', define:{'import.meta.env.VITE_API_BASE_URL':JSON.stringify('/api')},
  build:{write:false}
})
const assets=new Map(output.map(entry=>['/'+entry.fileName,entry.code??entry.source]))
const browser=await chromium.launch(process.env.BROWSER_PATH
  ? {executablePath:process.env.BROWSER_PATH}
  : {channel:process.platform==='win32'?'msedge':'chrome'})
const material={id:3, name:'测试手套',materialNumber:'M003',quantity:5,lowStock:true,typeId:1,warehouseId:1,typeName:'防护',warehouseName:'临时仓库'}
const application={id:9,materialId:3,materialName:material.name,quantity:4,status:'待审核',applicantId:2,applicantName:'模拟员工',createTime:'2026-03-08T08:00:00'}
const errors=[]
async function run(role,width){
 const page=await browser.newPage({viewport:{width,height:840},serviceWorkers:'block'})
 page.setDefaultTimeout(4500)
 page.on('pageerror',e=>errors.push(e.message))
 const writes=[]
 const keys=[]
 const run={id:'r1',conversationId:'c1',message:'申请手套',status:'RUNNING',steps:[],mode:'offline',tokens:0}
 let confirms=0, studioConfirms=0, started=false
 const manager=role==='MANAGER'
 const account={id:manager?1:2,role,username:manager?'manager':'staff',token:'fixture'}
 await page.route('**/*',async route=>{
   const req=route.request()
   const {pathname:path,searchParams:params}=new URL(req.url())
   if(!path.startsWith('/api/')){
     const file=assets.get(path.includes('.')?path:'/index.html')
     if(!file)return route.abort()
     return route.fulfill({body:file,contentType:path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':'text/html'})
   }
   if(path.startsWith('/api/flow/')){
     const report={goal:'核查库存',answer:'库存不足',steps:1,mode:'offline',modelCalls:0,status:'needs_review',stopReason:'step_budget',review:'请补充制度',trace:[{agent:'inventory',action:'availability',source:'tenant',observation:'余量为零'}],evidence:[{id:'E1',tool:'availability',content:'零库存'}]}
     if(path.endsWith('/plan'))return route.fulfill({json:report})
     const fixtures={
       tenants:[{id:1,name:'研发团队',role:manager?'ADMIN':'MEMBER',userId:account.id}],
       workflows:[{id:'support',name:'设备报修',version:1,nodes:[{id:'a',tool:'policy',after:[]}]}],
       documents:[{id:3,title:'测试记录',body:'设备管理制度',status:'PENDING',type:'TICKET'}],
       runs:[{id:13,message:"调查",investigation:report,status:"NEEDS_REVIEW"},{id:12,message:'现场报修',steps:[{tool:'policy',result:'已查验'}],status:studioConfirms?'CONFIRMED':'WAITING_CONFIRMATION',orderId:studioConfirms?52:null,draft:{title:'测试草稿'}}]
     }
     if(path.endsWith('/runs')&&req.method()==='POST'){
       const input=req.postDataJSON()
       assert.equal(input.workflowId,'support')
       assert.equal(input.message,'设备故障')
       assert.ok(input.requestKey)
       started=true
       return route.fulfill({json:fixtures.runs[1]})
     }
     if(path.endsWith('/runs/12/confirm')){
       studioConfirms++
       return route.fulfill({json:{id:12,status:'CONFIRMED',orderId:52}})
     }
     if(path.endsWith('/runs')&&!started)return route.fulfill({json:[]})
     return route.fulfill({json:fixtures[path.split('/').at(-1)]||[]})
   }
   const send=data=>route.fulfill({json:{code:200,data}})
   if(path==='/api/users/login')return send(account)
   if(path.startsWith('/api/ai/')){
     const raw=json=>route.fulfill({json})
     if(path.endsWith('/runs'))return raw(req.method()==='POST'?run:[])
     if(path.endsWith('/events')){
       Object.assign(run,{status:'WAITING_CONFIRMATION',draft:{materialId:3,quantity:2,urgency:'普通',applyReason:'测试'},
         steps:[{name:'draft',answer:'已核对库存',evidence:[{type:'material',id:3,name:'测试手套'}]}]})
       return route.fulfill({contentType:'text/event-stream',body:'event: run\ndata: '+JSON.stringify(run)+'\n\n'})
     }
     if(path.endsWith('/confirm')){confirms++;Object.assign(run,{status:'CONFIRMED',applicationId:81})}
     if(path.endsWith('/cancel'))run.status='CANCELLED'
     if(path.endsWith('/resume'))run.status='RUNNING'
     if(path.endsWith('/knowledge'))return raw([{id:1,title:'领用规定',text:'审批通过后扣减',score:1,source:'测试文档'}])
     if(path.endsWith('/evaluation'))return raw({total:4,passed:3,groups:[]})
     return raw(run)
   }
   if(path==='/api/material-applications'&&req.method()==='POST'){
     keys.push(req.headers()['idempotency-key'])
     return route.fulfill({json:{code:500,message:'模拟失败'+keys.length}})
   }
   if(req.method()!=='GET'){
     writes.push({path,body:req.postDataJSON()})
     return send(null)
   }
   if(path==='/api/materials/3')return send(material)
   if(path==='/api/materials/page'){
     const second=params.get('page')==='2'
     const filtered=params.has('keyword')
     return send({records:[second?{...material,name:'第二页物资'}:material],total:filtered?1:21})
   }
   if(path==='/api/material-applications/page')return send({records:[application],total:1})
   if(path==='/api/material-inbounds/page')return send({records:[{id:11,operatorId:account.id,inboundNumber:'IN011',materialName:material.name,materialId:3,status:'待审核',quantity:2}],total:1})
   if(path==='/api/warehouses/alerts')return send([{movementId:52,materialId:3,name:'快照物资',quantity:4,threshold:5,createdAt:application.createTime}])
   if(path==='/api/materials/ledger')return send([{id:52,materialId:3,name:'关联物资',delta:-1,sourceType:'OUTBOUND',sourceId:10}])
   if(path==='/api/material-types'||path==='/api/warehouses')return send([{id:1,name:'测试项'}])
   errors.push(path)
   return send([])
 })
 const button=name=>page.getByRole('button',{name,exact:true})
 async function navigate(name){
  if(width<901)await button('菜单').click()
  await page.locator('aside').getByText(name,{exact:true}).click()
 }
 async function fits(){
  assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),'horizontal overflow '+page.url())
 }
 await page.goto('http://workspace.test/login')
 assert.equal(await page.title(),'FlowMind · 智能业务协同平台')
 await page.locator('.login strong').filter({hasText:'FlowMind'}).waitFor()
 await page.getByPlaceholder('请输入用户名').fill(account.username)
 await page.getByPlaceholder('请输入密码').fill('fixture-only')
 await button('登录').click()
 await page.getByText('库存概览').waitFor()
 assert.equal((await page.locator('aside strong').innerText()).trim(),'FlowMind')
 await page.locator('.cards b').first().getByText('21').waitFor()
 await fits()
 await navigate('领用申请')
 await button(manager?'审核':'编辑').waitFor()
 await fits()
 if(manager){
  assert.equal(await button('编辑').count(),0)
  await button('审核').click()
  await button('确认审核').click()
  await page.getByText('操作成功').waitFor()
  assert.deepEqual(writes,[{path:'/api/material-applications/review',body:{id:9,status:'通过',reviewComments:''}}])
  await navigate('入库管理')
  await button('编辑').waitFor()
  assert.equal(await button('审核').count(),0)
  await navigate('库存台账')
  await page.locator('.el-pagination .btn-next').click()
  await page.getByText('第二页物资').first().waitFor({state:'attached'})
  await page.getByPlaceholder('搜索物资名称或编号').fill('手套')
  await page.getByText('共 1 条').waitFor()
  await fits()
  await button('编辑').click()
  await page.getByRole('dialog').waitFor()
  assert.equal(await page.getByRole('spinbutton').count(),0)
  await button('保存').click()
  await page.getByRole('dialog').waitFor({state:'hidden'})
  assert.ok(!('quantity' in writes.at(-1).body))
  assert.equal(writes.at(-1).path,'/api/materials')
  await page.getByText('历史告警').click()
  await page.getByText('快照物资').waitFor()
  await button('流水').click()
  await page.getByText('关联物资').waitFor()
 }else{
  assert.equal(await button('审核').count(),0)
  await button('编辑').click()
  await page.getByRole('spinbutton').fill('8')
  await button('提交').click()
  await page.getByText('数量超过当前库存，请调整后提交').waitFor()
  assert.equal(writes.length,0)
  await fits()
  await button('取消').click()
  await page.getByRole('dialog').waitFor({state:'hidden'})
  await button('新建申请').click()
  await page.getByRole('dialog').locator('.el-select').click()
  await page.getByRole('option',{name:/测试手套/}).click()
  for(let i=1;i<=3;i++){
   if(i===3)await page.getByRole('spinbutton').fill('2')
   await button('提交').click()
   await page.getByText('模拟失败'+i).waitFor()
  }
  assert.ok(keys[0]&&keys[2])
  assert.equal(keys[0],keys[1])
  assert.notEqual(keys[1],keys[2])
 }
 await page.goto('http://workspace.test/assistant')
 await page.locator('textarea').fill(run.message)
 await button('发送').click()
 await button('取消草稿').click()
 await button('恢复任务').click()
 await button('确认提交申请').click()
 await page.getByText('查看领用申请 #81').waitFor()
 assert.equal(confirms,1)
 if(width<901)await button('历史').click()
 await page.locator('.list button').first().click()
 await page.getByText('步骤回放',{exact:false}).click()
 await page.getByText('已核对库存').waitFor()
 assert.equal(confirms,1)
 await button('查看证据').click()
 await page.getByText('引用来源 · 1').waitFor()
 await button('知识库').click()
 await page.getByPlaceholder('输入制度或流程关键词').fill('申请')
 await button('检索').click()
 await page.getByText('领用规定',{exact:true}).waitFor()
 if(manager){
   await button('评测').click()
   await page.getByText('3 / 4 项通过').waitFor()
 }
 await fits()
 await navigate('协同中心')
 await button('处理与记录').click()
 await page.getByPlaceholder('处理意见').or(page.getByText('发起业务')).last().waitFor()
 await fits()
 await navigate('Agent Studio')
 await page.getByPlaceholder('描述需要处理的问题').fill('设备故障')
 await button('运行工作流').click()
 await button('确认创建单据').click()
 await page.getByText('查看业务单据 #52',{exact:false}).waitFor()
 assert.equal(studioConfirms,1)
 await fits()
 await page.getByLabel('运行记录').selectOption({index:0})
 await page.getByText(/已跳过草稿生成/).waitFor()
 assert.equal(await button('确认创建单据').count(),0)
 await page.getByText(/执行轨迹/).click()
 await page.getByText('余量为零').waitFor()
 await page.locator('.research > summary').click()
 await page.getByLabel('调查目标').fill('核查库存')
 await button('开始调查').click()
 await page.getByTestId('plan-result').getByText(/查看证据/).click()
 await page.getByTestId('plan-result').getByText(/零库存/).waitFor()
 if(manager){
   await button('＋多智能体调查').click()
   assert.ok(await button('＋多智能体调查').isDisabled())
 }
 await fits()
 await navigate('团队知识库')
 await page.getByText('设备管理制度',{exact:true}).waitFor()
 await fits()
 await page.close()
 console.log(role,width,'passed')
}
try{
 await run('MANAGER',1366)
 await run('EMPLOYEE',375)
 await run('MANAGER',375)
 assert.deepEqual(errors,[])
}finally{await browser.close()}
