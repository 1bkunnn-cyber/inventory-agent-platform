const {chromium} = require('../material-management-system-vue/node_modules/playwright-core')
;(async()=>{
 const browser=await chromium.launch({channel:'msedge',headless:true})
 try{
 const page=await browser.newPage({deviceScaleFactor:0.7,viewport:{width:1440,height:900}})
 page.on('pageerror', e=>console.log('PAGE ERROR',e.message.slice(0,200)))
 page.on('response',r=>{if(r.status()>=400) console.log(r.status(),r.url())})
 const root='http://127.0.0.1:15173'
 await page.goto(root+'/login',{waitUntil:'networkidle'})
 console.log(page.url(),(await page.locator('body').innerText()).slice(0,150))
 await page.locator('input').first().fill(process.argv[2]||'manager')
 await page.locator('input[type=password]').fill('Demo2026!')
 await page.locator('button[type=submit]').click()
 await page.waitForURL('**/dashboard')
 await page.waitForLoadState('networkidle')
 page.setDefaultTimeout(10000)
 await page.getByText('物资种类',{exact:true}).waitFor()
 for (const route of ['',...process.argv.slice(3)]) {
 if(route)await page.goto(root+route,{waitUntil:'networkidle'})
 if(route==='/application-manage' && process.env.MMS_APPROVE_SEED==='1'){
    const row=page.getByRole('row').filter({hasText:'千兆交换机'}).filter({hasText:'待审核'}).first()
    await row.getByRole('button',{name:'审核',exact:true}).click()
    const reply=page.waitForResponse(r=>r.url().endsWith('material-applications/review'))
    await page.getByRole('button',{name:'确认审核'}).click()
    if(!(await reply).ok())throw Error('approval failed')
    await page.waitForLoadState('networkidle')
 }
 if(route==='/material-manage' && process.argv[2]==='manager'){
    await page.getByText('库存流水',{exact:true}).click()
    await page.waitForLoadState('networkidle')
    await page.screenshot({path:'logs/portfolio/ledger.png'})
    await page.getByText('库存对账',{exact:true}).click()
    await page.getByText(/共核对 [1-9][0-9]* 种物资，发现 0 项差异/).waitFor()
    await page.waitForLoadState('networkidle')
 }
 console.log(page.url(),(await page.locator('body').innerText()).slice(0,480))
 await page.waitForLoadState('networkidle')
 await page.screenshot({animations:'disabled',path:'logs/portfolio/'+(route.slice(1)||'home')+'.png'})
 }
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
