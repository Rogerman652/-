// Exercise the built module under jsdom, with a one-use local account and no mocked responses.
import { JSDOM } from 'jsdom'
import { randomUUID } from 'node:crypto'
import { readFile, readdir } from 'node:fs/promises'
import { setTimeout as delay } from 'node:timers/promises'
import assert from 'node:assert/strict'

const origin = 'http://127.0.0.1:18082'
const html = await readFile(new URL('../dist/index.html',import.meta.url),'utf8')
const dom = new JSDOM(html,{url:origin+'/',pretendToBeVisual:true})
const {window} = dom
const {document} = window
for (const name of ['window','document','location','history','navigator','Element','Node','SVGElement','HTMLElement','MutationObserver','HTMLInputElement','HTMLFormElement','Event','CustomEvent']) {
  Object.defineProperty(globalThis,name,{value:window[name],configurable:true})
}
const dialog = window.HTMLDialogElement.prototype
dialog.showModal ??= function () { this.setAttribute('open','') }
dialog.close ??= function () { this.removeAttribute('open') }

// Supply browser-origin and HttpOnly cookie behavior to the Node fetch adapter.
const NativeRequest = globalThis.Request, send = globalThis.fetch
let cookie=''
globalThis.Request = class extends NativeRequest {
  constructor(resource, opts) {
    super(typeof resource==='string'?new URL(resource,origin):resource,opts)
  }
}
globalThis.fetch = async (resource, opts) => {
  const req = new Request(resource,opts)
  assert.equal(new URL(req.url).origin,origin)
  if (req.method === 'POST') req.headers.set('Origin',origin)
  if (cookie) req.headers.set('Cookie',cookie)
  const res = await send(req,{redirect:'error'})
  const next = res.headers.get('set-cookie')
  if (next) cookie=next.split(';')[0]
  return res
}
window.fetch=globalThis.fetch
window.Request=globalThis.Request

const by = selector=>document.querySelector(selector)
async function wait(check,label) {
  const end=Date.now()+7000
  while(Date.now()<end) {
    const item=check()
    if(item) return item
    await delay(30)
  }
  throw new Error('Missing '+label+' at '+location.pathname+' '+(by('[role=alert]')?.textContent??''))
}
async function choose(label,scope='button') {
  const el=await wait(()=>[...document.querySelectorAll(scope)].find(t=>t.textContent.trim()===label&&!t.disabled),label)
  el.click()
  await delay(10)
}
async function form(fields) {
  for (const [key,val] of Object.entries(fields)) {
    const input=await wait(()=>by('form input[name="'+key+'"]:enabled'),key)
    input.value=val
    input.dispatchEvent(new Event('input',{bubbles:true}))
  }
  const submit=by('form button[type=submit]')
  assert.ok(submit && !submit.disabled,'No submit action')
  submit.click()
}
const text=(scope,phrase)=>wait(()=>by(scope)?.textContent.includes(phrase),phrase)
const nav=label=>choose(label,'nav a')

// jsdom does not fetch CSS backgrounds or decode images. Check the active bundle
// against the source artwork, ignoring leftover files from older offline builds.
async function verifyArtwork() {
  const sources = new URL('../src/assets/ink/',import.meta.url)
  const artwork = (await readdir(sources,{recursive:true})).filter(file=>/\.(png|webp)$/.test(file))
  const files = [...html.matchAll(/(?:src|href)="(\/assets\/[^"]+)"/g)]
  const bundles = await Promise.all(files.map(match=>send(origin+match[1]).then(res=>res.text())))
  const urls = new Set(bundles.join('\n').match(/\/assets\/[\w-]+\.(?:png|webp|svg)/g))
  const images = new Map()
  for (const url of urls) {
    const response = await send(origin+url)
    assert.equal(response.status,200,url)
    assert.match(response.headers.get('content-type') ?? '',/^image\//,url)
    images.set(url,Buffer.from(await response.arrayBuffer()))
  }
  for (const file of artwork) {
    const original = await readFile(new URL(file.replaceAll('\\','/'),sources))
    assert.ok([...images.values()].some(bytes=>bytes.equals(original)),file)
  }
  console.log(`Verified ${artwork.length} ink assets across ${images.size} served images`)
}
try {
  await verifyArtwork()
  const boot=by('script[type="module"]').getAttribute('src')
  assert.match(boot,/^\/assets\/[a-zA-Z0-9_-]+\.js$/)
  await import(new URL('../dist'+boot,import.meta.url))
  const creds={account:'ui_'+randomUUID().slice(0,8),password:randomUUID()}
  await choose('注册')
  await form(creds)
  await wait(()=>by('textarea[readonly]')?.value.length>30,'recovery')
  await choose('我已保存，去登录')
  await form(creds)
  await form({name:'云岚'})
  await text('header','云岚')
  await text('main','人物属性')
  assert.equal(document.querySelectorAll('nav img').length,8)
  assert.equal(document.querySelectorAll('.talents img').length,5)
  await nav('修炼')
  await text('main','开拓经脉')
  await text('main','药力利用率')
  await choose('开始修炼')
  await text('header .task','修炼')
  await choose('预览突破')
  await text('main','修为不足')
  await nav('制造')
  await text('main','还缺')
  assert.ok(by('.options img'))
  await text('header .task','修炼')
  await nav('采集')
  await choose('切换到采集 · 凝血草')
  await text('header .task','凝血草')
  await nav('背包与装备')
  await text('main .slot','已装备')
  const slot=by('main .slot')
  assert.equal(document.querySelectorAll('main .slot img').length,5)
  slot.focus()
  slot.click()
  const detail=await wait(()=>by('dialog .item-detail img'),'item artwork')
  assert.equal(detail.src,slot.querySelector('img').src)
  await choose('关闭','dialog button')
  assert.equal(document.activeElement,slot)
  await text('header .task','凝血草')
  await choose('停止挂机')
  await text('header .task','空闲')
  await nav('功法与斗技')
  await text('main','参悟占用')
  await text('main','已学功法 1 / 13')
  await choose('我的斗技')
  await text('main','常驻狩猎倍率 150%')
  await choose('功法阁')
  await wait(()=>document.querySelectorAll('main .manual').length===13,'all methods')
  await choose('未解锁')
  assert.equal(document.querySelectorAll('main .manual').length,12)
  await choose('可解锁')
  await text('main','暂无符合条件的功法')
  await choose('全部','main .filters button')
  await choose('铁锭 ↗','main .manual a')
  await wait(()=>new URLSearchParams(location.search).get('target')==='铁锭','材料来源')
  await text('header .task','空闲')
  await nav('狩猎')
  await text('main','缺药停战')
  await text('main','6.65 点')
  await text('main','一阶魔核')
  assert.ok(!by('main .log'))
  await text('header .task','空闲')
  await nav('采集')
  await choose('开始采集')
  await text('header .task','凝血草')
  await delay(91000)
  await choose('停止挂机')
  await text('header .task','空闲')
  await nav('制造')
  await choose('开始制作')
  await text('header .task','回血丹')
  // 一轮完成后可能自动切回修炼，等普通轮询追平后再停当前活动。
  await delay(76000)
  await choose('停止挂机')
  await text('header .task','空闲')
  await nav('狩猎')
  await choose('开始狩猎')
  await text('main','本轮狩猎')
  await delay(20500)
  await text('main','93.35')
  await text('main','本次战果')
  await choose('停止挂机')
  await text('header .task','空闲')
  await nav('挂机记录')
  await choose('今日汇总','main a')
  await text('main','灰狼')
  await choose('账号')
  await choose('退出登录')
  await wait(()=>by('input[name=account]'),'login')
  console.log('Vue bundle + live Spring API: account, character, 8 pages, activities, supply checks, crafting, first hunt and logout passed')
} finally {
  window.close()
}
