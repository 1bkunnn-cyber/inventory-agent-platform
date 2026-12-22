// Mutates only the local demo. Saves a knowledge article and cancels the generated draft.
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
  const snap=async name=>{
    await button('刷新').waitFor()
    await p.evaluate(()=>window.scrollTo(0,0))
    assert.equal(await p.locator('.flow [role=alert]').count(),0)
    await p.screenshot({path:'logs/portfolio/'+name+'.png',animations:'disabled',fullPage:true})
    console.log(name,'passed')
  }
  async function request(path,method,action){
    const [res]=await Promise.all([p.waitForResponse(r=>new URL(r.url()).pathname==='/api/flow/'+path&&r.request().method()===method),action()])
    assert.ok(res.ok(),path+' '+res.status()+' '+(res.ok()?'':await res.text()))
    return res.json()
  }
  await p.goto(root+'/login')
  await p.locator('input').first().fill('manager')
  await p.locator('input[type=password]').fill('Demo2026!')
  await p.locator('button[type=submit]').click()
  await p.waitForURL('**/dashboard')
  await request('1/documents','GET',()=>p.goto(root+'/flow'))
  await button('资源台账').click()
  await p.getByText(/办公耗材/).waitFor()
  await snap('flow')
  const title='会议室投影故障报修指引'
  const docs=await request('studio/1/documents','GET',()=>p.goto(root+'/knowledge'))
  if(!docs.some(d=>d.title===title)){
    await p.getByPlaceholder('标题',{exact:true}).fill(title)
    await p.getByPlaceholder('输入正文').fill('会议室投影故障时，请先检查信号源并记录设备编号。若仍无法使用，请提交服务工单，写明会议室和故障现象。')
    await request('studio/1/documents','POST',()=>button('保存版本').click())
  }
  await p.getByText(title,{exact:true}).first().waitFor()
  await snap('knowledge')
  await request('studio/1/workflows','GET',()=>p.goto(root+'/studio'))
  await p.getByLabel('工作流',{exact:true}).selectOption('support')
  await p.getByPlaceholder('描述需要处理的问题').fill('会议室 A 投影故障，检查信号源后仍无画面，请协助报修。')
  const run=await request('studio/1/runs','POST',()=>button('运行工作流').click())
  assert.ok(['QUEUED','RUNNING','WAITING_CONFIRMATION'].includes(run.status))
  try{
    await button('确认创建单据').waitFor()
    await snap('studio')
  }finally{
    const result=await request('studio/1/runs/'+run.id+'/cancel','POST',()=>button('取消').click())
    assert.equal(result.status,'CANCELLED')
  }
  await p.locator('.research > summary').click()
  await p.locator('.research textarea').fill('结合库存、在途采购和领用制度，评估是否需要补货')
  const plan=await request('studio/1/plan','POST',()=>button('开始调查').click())
  assert.ok(plan.trace.length && plan.review)
  await p.getByTestId('plan-result').waitFor()
  await snap('planning')
  assert.deepEqual(errors,[])
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
