// Starts one local analysis run. Never confirms a purchase or changes a prompt.
const {chromium}=require('../material-management-system-vue/node_modules/playwright-core')
const assert=require('node:assert/strict')
const root='http://127.0.0.1:15173'
;(async()=>{
 const browser=await chromium.launch({channel:'msedge'})
 try{
  const p=await browser.newPage({viewport:{width:1440,height:960}})
  p.setDefaultTimeout(60000)
  const errors=[]
  p.on('pageerror',e=>errors.push(e.message))
  p.on('response',r=>{if(r.status()>=400) errors.push([new URL(r.url()).pathname,r.status()])})
  const button=name=>p.getByRole('button',{name,exact:true})
  await p.goto(root+'/login')
  await p.locator('input').first().fill('manager')
  await p.locator('input[type=password]').fill('Demo2026!')
  await p.locator('button[type=submit]').click()
  await p.waitForURL('**/dashboard')
  await p.goto(root+'/studio')
  await button('智能体协作').click()
  const [created]=await Promise.all([
   p.waitForResponse(r=>r.request().method()==='POST' && /^\/api\/flow\/studio\/\d+\/teams$/.test(new URL(r.url()).pathname)),
   button('启动协作').click()
  ])
  assert.ok(created.ok(),'team start HTTP '+created.status())
  assert.ok(Number(created.request().postDataJSON().resourceId)>0)
  const run=p.locator('.team-run[data-status]')
  await p.locator('.team-run[data-status]:not([data-status="RUNNING"])').waitFor({timeout:200000})
  const status=await run.getAttribute('data-status')
  assert.ok(['WAITING_CONFIRMATION','NEEDS_REVIEW'].includes(status),status)
  await p.evaluate(()=>window.scrollTo(0,0))
  await p.screenshot({path:'logs/portfolio/team.png',animations:'disabled',fullPage:true})
  for(const scenario of ['DISCOVERY','INVENTORY_AUDIT','TICKET_REVIEW']){
   await p.getByLabel('业务场景').selectOption(scenario)
   const [response]=await Promise.all([
    p.waitForResponse(r=>r.request().method()==='POST'&&r.url().endsWith('/teams')),
    button('启动协作').click()
   ])
   assert.ok(response.ok())
   const item=await response.json()
   assert.equal(item.scenario,scenario)
   await run.getByText(item.goal,{exact:true}).waitFor()
   await p.locator('.team-run:is([data-status="COMPLETED"],[data-status="NEEDS_REVIEW"])').waitFor({timeout:200000})
   assert.equal(await run.getByText(/确认提交/).count(),0)
   console.log('read only passed',scenario)
  }
  await button('只读工具库').click()
  const tool='smoke_'+Date.now()
  const version='custom_'+tool+'@1'
  await p.getByLabel('工具标识').fill(tool)
  await p.getByRole('checkbox',{name:'库存盘点'}).check()
  await p.getByRole('checkbox',{name:'积压分析'}).check()
  await button('发布版本').click()
  const row=p.locator('.registry .version').filter({hasText:version})
  await row.getByText('使用此版本').click()
  const [custom]=await Promise.all([
   p.waitForResponse(r=>r.request().method()==='POST'&&r.url().endsWith('/teams')),
   button('启动协作').click()
  ])
  assert.ok(custom.ok())
  assert.equal((await custom.json()).tool,'custom_'+tool)
  await run.getByText(version,{exact:true}).waitFor()
  await p.locator('.team-run:is([data-status="COMPLETED"],[data-status="NEEDS_REVIEW"])').waitFor()
  await button('只读工具库').click()
  p.once('dialog',dialog=>dialog.accept())
  await row.getByText('停用版本').click()
  await row.getByText('已停用').waitFor()
  console.log('versioned composition passed')
  if(process.env.TEST_CARRIER==='1'){
   await button('外部工具 MCP').click()
   await button('启用连接').click()
   try{
    await button('发现工具').click()
    await button('查询运费').click()
    await p.getByText(/运费 12 元/).waitFor()
    console.log('External carrier UI passed')
   }finally{await button('停用连接').click()}
   await button('模拟仓库').click()
   await button('启用连接').click()
   try{
    await button('发现工具').click()
    await button('查询仓库库存').click()
    await p.getByText(/可用库存 18 件/).waitFor()
    console.log('External warehouse UI passed')
   }finally{await button('停用连接').click()}
  }
  await button('模型与提示词').click()
  await p.locator('.profiles').waitFor()
  assert.equal(await p.locator('.flow [role=alert]:visible').count(),0)
  assert.deepEqual(errors,[])
  console.log('team passed',status)
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
