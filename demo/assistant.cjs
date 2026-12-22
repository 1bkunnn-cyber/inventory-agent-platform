// Synthetic local environment only. Creates investigation and draft history, never submits a requisition.
const {chromium}=require('../material-management-system-vue/node_modules/playwright-core')
const assert=require('node:assert/strict')
const root='http://127.0.0.1:15173'
const button=(p,name)=>p.getByRole('button',{name,exact:true})
const errors=[]
const streams=[]
async function login(browser,user,width){
 const page=await browser.newPage({viewport:{width,height:920},deviceScaleFactor:width>900 ? 0.8 : 1})
 page.setDefaultTimeout(60000)
 page.on('pageerror',e=>errors.push(e.message))
 page.on('response',r=>{
  const path=new URL(r.url()).pathname
  if(path.endsWith('/events'))streams.push(r.status())
  if(r.status()>=400)errors.push(path+' '+r.status())
 })
 await page.route('**/*',route=>{
  const r=route.request(),url=new URL(r.url())
  if(url.hostname==='127.0.0.1'&&['15173','19999'].includes(url.port)&&
    (['GET','OPTIONS'].includes(r.method())||r.method()==='POST'&&/^\/api\/(users\/login|ai\/runs(\/[^/]+\/(cancel|resume))?)$/.test(url.pathname)))return route.continue()
  errors.push('Blocked '+url.pathname)
  return route.abort()
 })
 await page.goto(root+'/login')
 await page.getByPlaceholder('请输入用户名').fill(user)
 await page.getByPlaceholder('请输入密码').fill('Demo2026!')
 await button(page,'登录').click()
 await page.getByText('物资种类',{exact:true}).waitFor()
 return page
}
async function shot(p,name){
 assert.ok(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth))
 await p.screenshot({path:'logs/portfolio/assistant-'+name+'.png',animations:'disabled'})
}
;(async()=>{
 const browser=await chromium.launch(process.env.BROWSER_PATH?{executablePath:process.env.BROWSER_PATH}:{channel:process.platform==='win32'?'msedge':'chrome'})
 try{
  const p=await login(browser,'manager',1440)
  await button(p,'调查').first().click()
  const question=await p.locator('textarea').inputValue()
  assert.match(question,/物资 #\d+/)
  await button(p,'发送').click()
  await p.getByText('已完成',{exact:true}).first().waitFor()
  await p.locator('.inspect summary').first().waitFor()
  console.log('Usage:',await p.locator('.inspect dl').innerText())
  await p.locator('.feed summary').last().click()
  await shot(p,'investigation')
  console.log('Investigation passed')
  await button(p,'知识库').click()
  await p.getByPlaceholder('输入制度或流程关键词').fill('领用申请')
  await button(p,'检索').click()
  await p.locator('.inspect article').first().waitFor()
  await shot(p,'knowledge')
  await button(p,'评测').click()
  const evaluation=p.locator('.inspect').getByText(/348\s*\/\s*348 项通过/).first()
  await evaluation.waitFor()
  console.log('Evaluation:',await evaluation.innerText())
  await shot(p,'evaluation')
  await p.reload()
  await p.locator('.list button').filter({hasText:question}).first().click()
  await p.locator('.feed summary').last().waitFor()
  console.log('Knowledge, evaluation and history passed')
  const mobile=await login(browser,'staff',390)
  await button(mobile,'物资助手').click()
  await mobile.locator('textarea').fill('帮我申请 2 个温湿度传感器，用于实验室升级')
  await button(mobile,'发送').click()
  await button(mobile,'确认提交申请').waitFor()
  await shot(mobile,'draft')
  await button(mobile,'取消草稿').click()
  await button(mobile,'恢复任务').click()
  await button(mobile,'取消草稿').click()
  await button(mobile,'恢复任务').waitFor()
  console.log('Draft, cancel, resume passed. SSE responses',streams)
  assert.ok(streams.every(code=>code===200))
  assert.deepEqual(errors,[])
 }catch(e){
  for(const c of browser.contexts())for(const page of c.pages())console.error(page.url(),(await page.locator('main').innerText({timeout:1000}).catch(()=>'' )).slice(-500))
  console.error(errors)
  throw e
 }finally{await browser.close()}
})().catch(error=>{console.error(error);process.exitCode=1})
