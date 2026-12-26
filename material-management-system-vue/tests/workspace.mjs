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
  : {channel:process.platform==='win32'?'msedge':'chrome',args:process.env.FLOW_SCREENSHOTS==='1'?['--disable-gpu']:[]})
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
 const stock={id:8,title:'分批领用',type:'STOCK',ownerId:2,resourceId:3,quantity:6,fulfilled:2,status:'APPROVED',version:3}
 const commands=[]
 const counts=[{id:21,resourceId:3,counterId:2,status:'PENDING',counted:4,bookTotal:5,bookReserved:0,note:'复盘核验'}]
 let failPage=true,releaseSlow
 const slow=new Promise(resolve=>releaseSlow=resolve)
 let releaseTeam
 const delayedTeam=new Promise(resolve=>releaseTeam=resolve)
 let revoked=false,removed=false,removalAttempts=0
 const prompts=[]
 page.on('dialog',dialog=>{
   if(dialog.message().includes('移除')){
     prompts.push(dialog.message())
     if(prompts.length===1)return dialog.dismiss()
   }
   return dialog.accept()
 })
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
     if(path==='/api/flow/1/members/2'&&req.method()==='DELETE'){
       assert.equal(params.get('revision'),'7')
       if(++removalAttempts===1)return route.fulfill({status:409,json:{message:'请先处理未结申请'}})
       removed=true
       return route.fulfill({json:{removed:true}})
     }
     if(revoked&&path==='/api/flow/1/members')return route.fulfill({status:403,json:{}})
     const report={goal:'核查库存',answer:'库存不足',steps:1,mode:'offline',modelCalls:0,status:'needs_review',stopReason:'step_budget',review:'请补充制度',trace:[{agent:'inventory',action:'availability',source:'tenant',observation:'余量为零'}],evidence:[{id:'E1',tool:'availability',content:'零库存'}]}
     if(path.endsWith('/plan'))return route.fulfill({json:report})
     if(path==='/api/flow/1/commands/receipt'){
       assert.deepEqual(req.postDataJSON(),commands[0])
       return route.fulfill({json:width===375?{status:'UNKNOWN'}:{status:'COMMITTED',auditId:42,documentId:8,action:'COMPLETE',version:4}})
     }
     if(path==='/api/flow/1/documents/8/actions'){
       const body=req.postDataJSON()
       commands.push(body)
       if(body.action==='COMPLETE'&&commands.length===1){
         Object.assign(stock,{fulfilled:4,version:4})
         return route.abort('failed')
       }
       if(body.action==='CANCEL')stock.status='CANCELLED'
       return route.fulfill({json:stock})
     }
     if(path==='/api/flow/1/resources/3/ledger'){
       const adjusted=counts.some(c=>c.status==='APPROVED')
       return route.fulfill({json:{balance:{id:3,opening:9,total:adjusted?4:5,expected:adjusted?4:5,reserved:0,expectedReserved:0},entries:[{id:11,documentId:8,delta:-2,version:4}],adjustments:adjusted?[{id:9,countId:21,delta:-1,postedAt:'2026-12-25'}]:[]}})
     }
     if(path==='/api/flow/1/counts')return route.fulfill({json:counts})
     if(path==='/api/flow/1/resources/3/counts'){
       assert.ok(req.postDataJSON().requestId)
       counts.unshift({id:22,resourceId:3,counterId:1,status:'OPEN'})
       return route.fulfill({json:counts[0]})
     }
     if(path==='/api/flow/1/counts/22'){
       assert.deepEqual(req.postDataJSON(),{action:'SUBMIT',counted:0,note:'货架已空'})
       Object.assign(counts[0],{counted:0,note:'货架已空',status:'PENDING',bookTotal:5,bookReserved:0})
       return route.fulfill({json:counts[0]})
     }
     if(path==='/api/flow/1/counts/21'){
       assert.deepEqual(req.postDataJSON(),{action:'APPROVE'})
       Object.assign(counts[1],{status:'APPROVED',reviewerId:1})
       return route.fulfill({json:counts[1]})
     }
     const fixtures={
       resources:[{id:3,kind:'STOCK',name:'演示手套',total:9-stock.fulfilled,reserved:stock.status==='CANCELLED'?0:6-stock.fulfilled}],
       tenants:[{id:1,name:'研发团队',role:manager?'ADMIN':'MEMBER',userId:account.id},{id:2,name:'运营团队',role:'MANAGER',userId:account.id}],
       members:path.startsWith('/api/flow/2/')?[{userId:3,role:'MEMBER',org:'运营',revision:1}]:
        [{userId:1,role:'ADMIN',org:'总部',revision:1},...(removed?[]:[{userId:2,role:'MEMBER',org:'研发',revision:7}])],
       workflows:[{id:'support',name:'设备报修',version:1,nodes:[{id:'a',tool:'policy',after:[]}]}],
       documents:[{id:3,title:'测试记录',body:'设备管理制度',status:'PENDING',type:'TICKET'}],
       runs:[{id:13,message:"调查",investigation:report,status:"NEEDS_REVIEW"},{id:12,message:'现场报修',steps:[{tool:'policy',result:'已查验'}],status:studioConfirms?'CONFIRMED':'WAITING_CONFIRMATION',orderId:studioConfirms?52:null,draft:{title:'测试草稿'}}]
     }
     if(/^\/api\/flow\/\d+\/documents$/.test(path)&&req.method()==='GET')errors.push('unexpected unbounded documents read')
     if(path.endsWith('/documents/page')){
       assert.equal(params.get('limit'),'20')
       const queue=params.get('queue'), query=params.get('q'), before=params.get('before')
       if(query==='慢查询')await slow
       if(query==='旧租户'){
         await delayedTeam
         return route.fulfill({status:403,json:{message:'旧租户权限失效'}})
       }
       if(query==='翻页'&&before&&failPage){
         failPage=false
         return route.fulfill({status:503,json:{message:'暂时不可用'}})
       }
       const all=query==='翻页'?Array.from({length:21},(_,i)=>({id:21-i,type:'TICKET',title:'翻页记录 '+(21-i),status:'COMPLETED'})):
         query==='慢查询'?[{id:91,title:'过时响应'}]:
         [...fixtures.documents,...(path.startsWith('/api/flow/1/')?[stock]:[])].filter(x=>x.title.includes(query))
       const groups={all,mine:all.filter(x=>x.ownerId===account.id),review:all.filter(x=>manager&&x.status==='PENDING'),
         work:all.filter(x=>manager&&x.status==='APPROVED'),done:all.filter(x=>x.status==='COMPLETED')}
       const counts=Object.fromEntries(Object.entries(groups).map(([k,v])=>[k,v.length]))
       const matching=groups[queue].filter(x=>!before||x.id<Number(before))
       return route.fulfill({json:{counts,items:matching.slice(0,20),nextBefore:matching.length>20?matching[19].id:null}})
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
   if(path==='/api/material-applications/inbox'){
     const items=manager&&!writes.length?[{kind:'application',id:9,status:'待审核',title:'领用申请 #9',materialName:material.name,quantity:4,time:application.createTime}]:[]
     return send({items,total:items.length})
   }
   if(path==='/api/materials/analysis'){
     const rows=[{...material,total:30,group:2},{...material,id:4,name:'防护面罩',materialNumber:'M004',warehouseId:2,warehouseName:'二号仓',total:0,group:5}]
       .filter(m=>(!params.has('warehouseId')||m.warehouseId===Number(params.get('warehouseId')))&&m.materialNumber.includes(params.get('keyword')||''))
     const risk=Number(params.get('risk'))
     const counts=[rows.length,0,0,0,0,0]
     for(const row of rows)counts[row.group]++
     const trend=Array.from({length:31},(_,i)=>({date:'2026-03-'+String(i+1).padStart(2,'0'),quantity:counts[2]?(i===30?1:[0,1,0,3,1,0,2][i%7]):0}))
     return send({counts,trend,asOf:'2026-03-31T17:20:00',records:rows.filter(m=>!risk||m.group===risk)})
   }
   if(path==='/api/material-outbounds/page'){
     if(params.get('issueDay')!=='2026-03-25'||params.get('asOf')!=='2026-03-31T17:20:00')errors.push('missing report interval')
     return send({records:[{id:24,materialId:3,materialName:'当日测试手套',quantity:3,outboundNumber:'OUT024',status:'通过',operatorId:2}],total:1})
   }
   if(path==='/api/materials/page'){
     const second=params.get('page')==='2'
     const filtered=params.has('keyword')
     return send({records:[second?{...material,name:'第二页物资'}:material],total:filtered?1:21})
   }
   if(path==='/api/material-applications/page')return send({records:[application],total:1})
   if(path==='/api/material-inbounds/page')return send({records:[{id:11,operatorId:account.id,inboundNumber:'IN011',materialName:material.name,materialId:3,status:'待审核',quantity:2}],total:1})
   if(path==='/api/warehouses/alerts')return send([{movementId:52,materialId:3,name:'快照物资',quantity:4,threshold:5,createdAt:application.createTime}])
   if(path==='/api/materials/ledger')return send([{id:52,materialId:3,name:'关联物资',delta:-1,sourceType:'OUTBOUND',sourceId:10}])
   if(path==='/api/material-types'||path==='/api/warehouses')return send([{id:1,name:'测试项'},{id:2,name:'二号仓'}])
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
 async function capture(scene){
  if(process.env.FLOW_SCREENSHOTS==='1'&&manager){
   await page.waitForTimeout(400)
   await page.locator('.el-message').first().waitFor({state:'hidden'})
   await page.screenshot({path:'../logs/'+scene+'-'+width+'.png',timeout:15000,fullPage:true})
  }
 }
 await capture('login')
 await page.getByPlaceholder('请输入用户名').fill(account.username)
 await page.getByPlaceholder('请输入密码').fill('fixture-only')
 await button('登录').click()
 await page.getByText('库存概览').waitFor()
 assert.equal((await page.locator('aside strong').innerText()).trim(),'FlowMind')
 await page.locator('.cards b').first().getByText('21').waitFor()
 await fits()
 await capture('dashboard')
 await page.keyboard.press('Control+k')
 await page.getByLabel('搜索页面').fill('协同')
 assert.equal(await page.locator('.finder nav a').count(),1)
 await page.keyboard.press('Escape')
 if(manager){
   await navigate('库存分析')
   const list=page.locator('.analysis article')
   await list.first().getByText('预警 5 天').waitFor()
   assert.equal(await list.count(),2)
   await fits()
   await capture('analysis')
   await button('近 7 天').click()
   const bars=page.locator('.trend-bars button')
   assert.equal(await bars.count(),7)
   await bars.first().click()
   assert.match(await page.locator('.day-readout').innerText(),/2026-03-25/)
   await button('完整区间').click()
   assert.equal(await bars.count(),31)
   await page.getByText('查看当日出库单 →').click()
   await page.locator('.doc-results b:visible').filter({hasText:'当日测试手套'}).first().waitFor()
   await navigate('库存分析')
   await list.first().getByText('预警 5 天').waitFor()
   await page.getByLabel('查找物资').fill('M003')
   await page.getByText('补货清单 · 1 项',{exact:true}).waitFor()
   assert.equal(await list.count(),1)
   await page.getByLabel('查找物资').fill('')
   await page.getByText('补货清单 · 2 项',{exact:true}).waitFor()
   await page.getByLabel('目标覆盖天数').selectOption('14')
   await page.locator('.buckets button').filter({hasText:'预警'}).click()
   await page.locator('.analysis[aria-busy="false"]').waitFor()
   await page.getByText('补货清单 · 1 项',{exact:true}).waitFor()
   assert.equal(await list.count(),1)
   assert.equal(await list.locator(':scope > b').textContent(),'建议补货9')
   await page.getByLabel('分析仓库').selectOption('2')
   await page.getByText('没有匹配的物资').waitFor()
   await button('重置筛选').click()
   await list.filter({hasText:'缺少记录'}).waitFor()
   await list.first().getByText('查看台账').click()
   await page.getByText('共 1 条').waitFor()
   assert.equal(await page.getByPlaceholder('搜索物资名称或编号').inputValue(),'M003')
 }
 await button('消息中心').click()
 const inbox=page.locator('.inbox')
 if(manager){
   await inbox.getByText('本页未读 1').waitFor()
   await capture('inbox')
   const linked=page.waitForRequest(r=>r.url().includes('/material-applications/page?')&&new URL(r.url()).searchParams.get('documentId')==='9')
   await inbox.getByText('领用申请 #9').click()
   await linked
   await button('查看全部单据').click()
   await button('消息中心').click()
   await inbox.getByText('本页未读 0').waitFor()
   await page.keyboard.press('Escape')
   await inbox.waitFor({state:'hidden'})
 }else{
   await inbox.getByText('暂无审批结果').waitFor()
   await page.keyboard.press('Escape')
   await navigate('领用申请')
 }
 await button(manager?'审核':'编辑').waitFor()
 await capture('review')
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
  await button('编辑').waitFor()
  await capture('inventory')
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
 await capture('flow')
 const searchDocs=page.getByLabel('搜索单据')
 await searchDocs.fill('翻页')
 await button('全部 21').waitFor()
 await button('下一页').click()
 await button('重试查询').waitFor()
 assert.equal(await page.locator('.flow article').count(),0)
 await button('重试查询').click()
 await page.getByText('第 2 页 · 共 21 条').waitFor()
 await page.getByText('翻页记录 1',{exact:true}).waitFor()
 await fits()
 await button('上一页').click()
 await page.getByText('第 1 页 · 共 21 条').waitFor()
 const startedSlow=page.waitForRequest(r=>new URL(r.url()).searchParams.get('q')==='慢查询')
 await searchDocs.fill('慢查询')
 await startedSlow
 await searchDocs.fill('领用')
 await button('全部 1').waitFor()
 releaseSlow()
 await page.getByText('分批领用',{exact:true}).waitFor()
 assert.equal(await page.getByText('过时响应').count(),0)
 await searchDocs.fill('')
 await button('全部 2').waitFor()
 await button('＋ 发起申请').click()
 assert.ok(await page.getByPlaceholder('单据标题').evaluate(el=>el===document.activeElement))
 if(manager)await button('待我审批 1').click()
 else{
   await button('待我完成 0').click()
   await page.getByText('当前没有待处理的单据').waitFor()
   await button('全部 2').click()
 }
 await button('处理与记录').first().click()
 await page.getByPlaceholder('处理意见').or(page.getByText('发起业务')).last().waitFor()
 await fits()
 await button('全部 2').click()
 const item=page.locator('article').filter({hasText:'分批领用'})
 await item.getByText('处理与记录').click()
 await button('取消余量').waitFor()
 if(manager){
   const amount=page.getByLabel('本次发放')
   for(const invalid of ['0','1.5','5']){
     await amount.fill(invalid)
     assert.ok(await button('确认发放').isDisabled())
   }
   await amount.fill('2')
   await button('确认发放').click()
   await button('重试原请求').waitFor()
   await page.reload()
   await button('只查回执').click()
   if(width===375){
     await page.getByText(/暂未查到提交记录/).waitFor()
     await button('重试原请求').click()
   }else await page.getByText(/审计 #42/).waitFor()
   await button('重试原请求').waitFor({state:'hidden'})
   assert.equal(commands.length,width===375?2:1)
   assert.ok(commands[0].requestId)
   if(width===375)assert.deepEqual(commands[0],commands[1])
   assert.equal(commands[0].quantity,2)
   assert.equal(commands[0].version,3)
   await item.getByText('已发放 4 / 6').waitFor()
   await item.getByText('处理与记录').click()
 }else assert.equal(await button('确认发放').count(),0)
 await button('取消余量').click()
 await item.getByText(manager?'已释放 2':'已释放 4').waitFor()
 assert.equal(commands.at(-1).action,'CANCEL')
 assert.ok(!('quantity' in commands.at(-1)))
 await button('资源台账').click()
 if(manager){
   await button('库存对账').click()
   await page.getByText(/系统账与流水一致/).waitFor()
   await page.getByText(/流水 #11/).waitFor()
   await button('实物盘点').click()
   await page.getByLabel('盘点物资').selectOption('3')
   await button('开始盘点').click()
   await page.getByLabel('实盘数量').waitFor()
   assert.doesNotMatch(await page.locator('section[aria-label="实物盘点"]').innerText(),/账面|预留 \d|复盘核验/)
   await page.getByLabel('实盘数量').fill('0')
   assert.equal(await button('提交复核').isDisabled(),true)
   await page.getByLabel('盘点说明').fill('货架已空')
   await button('提交复核').click()
   await page.getByText('差异 -5').waitFor()
   assert.equal(await button('通过并核账').count(),1)
   await fits()
   await button('通过并核账').click()
   await page.getByText(/复核人 #1/).waitFor()
   await button('资源台账').click()
   await button('库存对账').click()
   await page.getByText(/调账 #9 · 盘点 #21 · -1/).waitFor()
 }else {
   assert.equal(await button('库存对账').count(),0)
   assert.equal(await button('实物盘点').count(),0)
 }
 if(manager){
   await button('团队成员').click()
   await page.getByText('全租户 · 共 2 人').waitFor()
   assert.equal(await button('移除成员 #1').count(),0)
   const remove=button('移除成员 #2')
   await remove.click()
   assert.match(prompts[0],/研发团队.*#2.*研发 · 成员/)
   assert.equal(removalAttempts,0)
   await remove.click()
   await page.locator('.flow [role=alert]').filter({hasText:'请先处理未结申请'}).waitFor()
   await remove.click()
   await page.getByText('全租户 · 共 1 人').waitFor()
   assert.equal(await remove.count(),0)
   assert.equal(removalAttempts,2)
   const teams=page.locator('.flow > .bar select')
   await button('业务单据').click()
   const oldRequest=page.waitForRequest(r=>new URL(r.url()).searchParams.get('q')==='旧租户')
   await searchDocs.fill('旧租户')
   await oldRequest
   await teams.selectOption('2')
   await button('全部 1').waitFor()
   releaseTeam()
   assert.equal(await searchDocs.inputValue(),'')
   assert.equal(await item.count(),0)
   await button('团队成员').click()
   await page.getByText('运营 · 成员').waitFor()
   assert.equal(await button('移除成员 #3').count(),0)
   assert.equal(await button('保存成员').count(),0)
   await teams.selectOption('1')
   await button('团队成员').click()
   await page.getByText('总部 · 管理员').waitFor()
   revoked=true
   await page.locator('.flow').getByRole('button',{name:'刷新',exact:true}).click()
   await page.getByText(/已清空工作区/).first().waitFor()
   assert.equal(await page.locator('.flow fieldset').count(),0)
   assert.equal(await teams.locator('option').count(),0)
   revoked=false
   await page.locator('.flow').getByRole('button',{name:'刷新',exact:true}).click()
   await button('团队成员').waitFor()
 }else assert.equal(await button('团队成员').count(),0)
 await fits()
 await navigate('Agent Studio')
 await page.locator('.vue-flow__node').first().waitFor()
 await capture('studio')
 if(manager){
  await button('＋业务查询').click()
  const edge=page.locator('.vue-flow__edge-path').first()
  await edge.waitFor({state:'attached'})
  assert.ok(await edge.evaluate(path=>path.getTotalLength()>20))
  await edge.evaluate(path=>path.dispatchEvent(new MouseEvent('dblclick',{bubbles:true})))
  await page.getByText('2 个节点 · 0 条依赖').waitFor()
  await page.locator('.vue-flow__handle.source').first().dragTo(page.locator('.vue-flow__handle.target').last())
  await page.getByText('2 个节点 · 1 条依赖').waitFor()
  await page.locator('.vue-flow__handle.source').last().dragTo(page.locator('.vue-flow__handle.target').first())
  await page.getByText('连接会形成循环，已取消').waitFor()
  await page.getByText('节点与依赖列表').click()
  await button('移除').last().click()
  await page.getByText('节点与依赖列表').click()
 }else assert.equal(await button('＋业务查询').count(),0)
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
async function registration(){
 const page=await browser.newPage({viewport:{width:375,height:800}})
 page.setDefaultTimeout(8000)
 let attempts=0
 await page.route('**/*',async route=>{
   const req=route.request(), path=new URL(req.url()).pathname
   if(path==='/api/users/register'){
     const body=req.postDataJSON()
     assert.equal(body.inviteCode,'a'.repeat(64))
     assert.ok(!('role' in body))
     if(++attempts===1)return route.fulfill({status:400,json:{message:'邀请码已失效'}})
     return route.fulfill({json:{code:200,data:{id:17,username:body.username}}})
   }
   if(path.startsWith('/api/'))return route.fulfill({json:{code:200,data:[]}})
   const file=assets.get(path.includes('.')?path:'/index.html')
   if(!file)return route.abort()
   return route.fulfill({body:file,contentType:path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':'text/html'})
 })
 await page.goto('http://localhost/register')
 for(const [label,value] of [['请输入用户名','new-user'],['请输入密码','test-password'],['请输入岗位名称','采购'],['试用邀请码','a'.repeat(64)]])
   await page.getByPlaceholder(label).fill(value)
 const submit=page.getByRole('button',{name:'注册'})
 await submit.click()
 await page.getByText('邀请码已失效').waitFor()
 await submit.click()
 await page.waitForURL('**/login')
 assert.equal(attempts,2)
 assert.equal(await page.evaluate(()=>localStorage.getItem('user')),null)
 await page.close()
 console.log('registration passed')
}
try{
 await registration()
 await run('MANAGER',1366)
 await run('EMPLOYEE',375)
 await run('MANAGER',375)
 assert.deepEqual(errors,[])
}finally{await browser.close()}
