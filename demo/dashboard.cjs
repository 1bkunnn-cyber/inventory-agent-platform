const { chromium } = require('../material-management-system-vue/node_modules/playwright-core')
;(async()=>{
 const browser=await chromium.launch({channel:'msedge'})
 try {
  const page=await browser.newPage({viewport:{width:1440,height:1480},deviceScaleFactor:.8})
  await page.goto('http://127.0.0.1:13000/d/mms-ops/overview?orgId=1&from=now-30m&to=now&kiosk')
  await page.getByText('库存消息 · 次数',{exact:true}).first().waitFor({timeout:20000})
  await page.waitForTimeout(3000)
  const body=await page.locator('body').innerText()
  if(body.includes('Panel plugin not found') || body.includes('Dashboard not found')) throw Error(body.slice(0,300))
  console.log(body.slice(0,260))
  await page.screenshot({path:'docs/evidence/grafana.png'})
 } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
