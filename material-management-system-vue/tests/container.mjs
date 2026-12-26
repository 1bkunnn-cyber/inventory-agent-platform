import assert from 'node:assert/strict'
import { chromium } from 'playwright-core'

// Only authenticate against the isolated Compose gateway, never a configurable external URL.
const origin = 'http://127.0.0.1:25173'
const browser = await chromium.launch(process.env.BROWSER_PATH
  ? { executablePath: process.env.BROWSER_PATH }
  : { channel: process.platform === 'win32' ? 'msedge' : 'chrome' })

async function check(username, width) {
  const page = await browser.newPage({ viewport: { width, height: 840 }, serviceWorkers: 'block' })
  const errors = []
  page.setDefaultTimeout(20000)
  page.on('pageerror', error => errors.push(error.message))
  page.on('response', response => {
    if (response.status() >= 400) errors.push(response.status() + ' ' + new URL(response.url()).pathname)
  })
  await page.route('**/*', route => {
    const request = route.request()
    const url = new URL(request.url())
    const login = request.method() === 'POST' && url.pathname === '/api/users/login'
    if (url.origin === origin && (login || request.method() === 'GET')) return route.continue()
    errors.push('Blocked ' + request.method() + ' ' + url.pathname)
    return route.abort()
  })

  async function read(path, action) {
    const [response] = await Promise.all([
      page.waitForResponse(r => new URL(r.url()).pathname === '/api/' + path),
      action()
    ])
    assert.equal(response.status(), 200, path)
    const result = await response.json()
    assert.equal(result.code, 200, path)
    return result.data
  }

  try {
    await page.goto(origin + '/login')
    await page.getByPlaceholder('请输入用户名').fill(username)
    await page.getByPlaceholder('请输入密码').fill('Demo2026!')
    await page.getByRole('button', { name: '登录', exact: true }).click()
    const cards = page.locator('.cards b')
    await cards.first().waitFor()
    assert.equal(await cards.count(), 4)
    assert.ok(Number(await cards.first().innerText()) >= 12)
    const inbox = await read('material-applications/inbox', () => page.getByRole('button',{name:'消息中心'}).click())
    assert.equal(inbox.items.length, Math.min(inbox.total,20))
    assert.ok(inbox.items.every(item => ['application','inbound','outbound'].includes(item.kind)
      && (username==='manager')===['待审核','PENDING'].includes(item.status)))
    await page.locator('.inbox .summary strong').waitFor()
    await page.keyboard.press('Escape')
    await page.locator('.inbox').waitFor({state:'hidden'})
    if (username === 'manager') {
      await read('materials/page', () => page.locator('aside').getByText('库存台账').click())
      // A direct refresh exercises the nginx SPA fallback and session restoration.
      await page.waitForURL(origin + '/material-manage')
      const stock = await read('materials/page', () => page.reload())
      assert.ok(stock.records.length > 0)
      await page.locator('.desktop-list').getByText(stock.records[0].materialNumber, {exact:true}).first().waitFor()
      const balances = await read('materials/reconciliation', () => page.getByText('库存对账').click())
      assert.ok(balances.length && balances.every(row => row.actual === row.expected))
      await page.getByText(/发现 0 项差异/).waitFor()
      const alerts = await read('warehouses/alerts', () => page.getByText('历史告警').click())
      assert.ok(Array.isArray(alerts))
      await page.getByText(/告警处理时的快照/).waitFor()
      const report = await read('materials/analysis', () => page.locator('aside').getByText('库存分析').click())
      assert.equal(report.counts[0],stock.total)
      assert.equal(report.counts.slice(1).reduce((a,b)=>a+b,0),stock.total)
      assert.equal(report.records.length,Math.min(stock.total,20))
      assert.equal(report.trend.length,31)
      await page.getByText('补货清单 · ' + stock.total + ' 项', {exact:true}).waitFor()
      const code=report.records[0].materialNumber
      const result=await read('materials/analysis',()=>page.getByLabel('查找物资').fill(code))
      assert.ok(result.records.some(row=>row.materialNumber===code))
      await page.locator('.analysis[aria-busy="false"]').waitFor()
      await page.getByLabel('目标覆盖天数').selectOption('14')
      const linked=await read('materials/page',()=>page.locator('.analysis article').filter({hasText:code}).first().getByText('查看台账').click())
      assert.ok(linked.records.some(row=>row.materialNumber===code))
    } else {
      await page.getByRole('button', { name:'菜单' }).click()
      assert.equal(await page.locator('aside').getByText('库存台账').count(), 0)
      const applications = await read('material-applications/page', () => page.locator('aside').getByText('领用申请').click())
      await page.getByText('我的申请列表 · ' + applications.total, {exact:true}).waitFor()
      assert.equal(await page.getByRole('button', { name:'审核', exact:true }).count(), 0)
    }
    assert.ok(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth))
    assert.deepEqual(errors, [])
    console.log('Compose UI passed', username, width)
  } finally {
    if (errors.length) console.error(errors)
    await page.close()
  }
}

try {
  await check('manager', 1366)
  await check('staff', 375)
} finally {
  await browser.close()
}
