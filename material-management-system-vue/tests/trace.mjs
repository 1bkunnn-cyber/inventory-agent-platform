import { chromium } from 'playwright-core'
import { readFileSync } from 'node:fs'
const [base,failed,ok]=process.argv.slice(2)
if(!/^http:\/\/127\.0\.0\.1:\d+$/.test(base))throw Error('Expected local Grafana')
const browser=await chromium.launch({channel:'msedge'})
const page=await browser.newPage({viewport:{width:1540,height:1060}})
page.setDefaultTimeout(16000)
try{
 const [user,password]=JSON.parse(readFileSync(0,'utf8'))
 const login=await page.request.post(base+'/login',{data:{user,password}})
 if(login.status()!==200)throw Error('Viewer login failed')
 for(const [name,id] of [['rollback',failed],['approved',ok]]){
  await page.goto(base+'/d/flow-debug/flowmind?kiosk')
  const link=page.locator('a[href*="var-trace='+id+'"]').first()
  await link.waitFor()
  await page.waitForTimeout(900)
  if(name==='rollback') await page.screenshot({path:'../logs/trace-index.png'})
  await link.click()
  await page.setViewportSize({width:1540,height:1340})
  await page.waitForURL(/\/d\/flow-trace\//)
  await page.getByText('flow-gateway',{exact:false}).first().waitFor()
  await page.getByText('UPDATE flow_stock_count',{exact:false}).first().waitFor()
  await page.waitForFunction(([id,name])=>document.body.innerText.includes(id)&&document.body.innerText.includes(name),[id,name])
  await page.waitForTimeout(700)
  await page.screenshot({path:'../logs/trace-'+name+'.png'})
  await page.setViewportSize({width:1540,height:1060})
  console.log('BROWSER_PASS',name,id)
 }
}catch(e){
 console.log((await page.locator('body').innerText()).slice(0,900))
 await page.screenshot({path:'../logs/trace-debug.png'})
 throw e
}finally{await browser.close()}
