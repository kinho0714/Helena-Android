'use strict'
// 0.8.4.1 · Serviço por perfil: pareamento único, token por projeto, isolamento A/B, desafio do servidor e controle.
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const crypto = require('node:crypto')
const exec = require('node:util').promisify(require('node:child_process').execFile)
const sleep = require('node:timers/promises').setTimeout
const {profileStore, normalizeCode} = require('./private')
const service = require('./service')
const mode = require('./codex-mode')

function home(t) {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'hp-'))
  t.after(() => fs.rmSync(dir, {recursive: true, force: true}))
  return dir
}
async function post(port, route, body, headers = {}) {
  const res = await fetch('http://127.0.0.1:' + port + route, {method: 'POST', redirect: 'error', signal: AbortSignal.timeout(8000),
    headers: {'Content-Type': 'application/json', ...headers}, body: JSON.stringify(body)})
  return {status: res.status, body: res.status === 200 ? await res.json() : null, headers: res.headers}
}
// Mesmo protocolo do app (CodexProfiles.kt): o código nunca trafega; a chave vem cifrada.
async function pairClient(code, profile) {
  const [port, a, b] = code.split('-')
  const secret = Buffer.from(normalizeCode(a + b))
  const cn = crypto.randomBytes(16).toString('hex')
  const one = await post(port, '/parear/1', {perfil: profile, cn})
  assert.equal(one.status, 200)
  const k = crypto.createHmac('sha256', secret).update('helena-parear-v1|' + profile + '|' + one.body.instancia + '|' + cn + '|' + one.body.sn).digest()
  const mac = l => crypto.createHmac('sha256', k).update(l).digest('hex')
  const two = await post(port, '/parear/2', {perfil: profile, cn, sn: one.body.sn, prova: mac('cliente')})
  if (two.status !== 200) return {status: two.status}
  assert.equal(two.body.prova, mac('servidor'))
  const raw = Buffer.from(two.body.ct, 'base64')
  const d = crypto.createDecipheriv('aes-256-gcm', crypto.createHmac('sha256', k).update('chave').digest(), Buffer.from(two.body.iv, 'base64'))
  d.setAAD(Buffer.from('helena-parear-v1|' + profile + '|' + one.body.instancia))
  d.setAuthTag(raw.subarray(raw.length - 16))
  return {status: 200, master: Buffer.concat([d.update(raw.subarray(0, raw.length - 16)), d.final()]).toString('hex'), port: Number(port)}
}
const derive = (master, label, profile, data) => crypto.createHmac('sha256', Buffer.from(master, 'hex')).update(label + '|' + profile + '|' + data).digest('hex')

async function mcp(port, project, token) {
  const url = 'http://127.0.0.1:' + port + '/p/' + project + '/mcp'
  const headers = {'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', Authorization: 'Bearer ' + token}
  let seq = 0
  async function rpc(method, params) {
    const id = method.startsWith('notifications/') ? undefined : ++seq
    const res = await fetch(url, {method: 'POST', headers, body: JSON.stringify({jsonrpc: '2.0', method, params, id}), signal: AbortSignal.timeout(8000)})
    if (res.status === 202) return
    if (res.status !== 200) throw Error('HTTP ' + res.status)
    if (method === 'initialize') headers['MCP-Session-Id'] = res.headers.get('mcp-session-id')
    return (await res.json()).result
  }
  const init = await rpc('initialize', {protocolVersion: '2025-11-25', capabilities: {}, clientInfo: {name: 't', version: '1'}})
  headers['MCP-Protocol-Version'] = init.protocolVersion
  await rpc('notifications/initialized')
  const {tools} = await rpc('tools/list')
  const destino = tools.find(t => t.name === 'iniciar').inputSchema.properties.destino.enum[0]
  const call = (name, args) => rpc('tools/call', {name, arguments: {destino, ...args}})
  return {rpc, tools, destino, call}
}

async function open(t, dir, run) {
  const ps = profileStore('default', dir)
  ps.master(true)
  const m = mode(ps, () => ({run, status: async () => ({perfil: 'default', autenticado: 'sim', cota: 'disponivel', origem: 'app-server', observadoEm: new Date().toISOString()}), close: async () => {}}))
  const app = service(ps, m, {home: dir, timeout: 3000})
  const port = await app.listen(ps.ports())
  t.after(() => app.close())
  return {ps, app, port}
}

test('pareamento único por perfil: código de uso único, chave cifrada, 3 tentativas', async t => {
  const dir = home(t)
  const {ps, app, port} = await open(t, dir, async () => 'ok')
  assert.ok(ps.ports().includes(port), 'porta derivada da chave do perfil')
  assert.equal((await post(port, '/parear/1', {perfil: 'default', cn: 'a'.repeat(32)})).status, 409, 'sem janela aberta')
  const code = app.pair()
  assert.match(code, /^\d{4,5}-[0-9A-Z]{5}-[0-9A-Z]{5}$/)
  assert.equal((await post(port, '/parear/1', {perfil: 'outro', cn: 'a'.repeat(32)})).status, 400, 'outro perfil')
  const r = await pairClient(code, 'default')
  assert.equal(r.status, 200)
})

test('pareamento devolve a chave do perfil e fecha a janela', async t => {
  const dir = home(t)
  const {ps, app} = await open(t, dir, async () => 'ok')
  const code = app.pair()
  const r = await pairClient(code, 'default')
  assert.equal(r.status, 200)
  assert.equal(r.master, ps.master())
  const again = await post(r.port, '/parear/1', {perfil: 'default', cn: 'b'.repeat(32)})
  assert.equal(again.status, 409, 'código de uso único')
  // Código errado: três tentativas e a janela fecha.
  const code2 = app.pair()
  const [p, a] = code2.split('-')
  const wrong = p + '-' + (a[0] === 'A' ? 'B' : 'A') + a.slice(1) + '-' + code2.split('-')[2]
  for (let i = 0; i < 3; i++) assert.equal((await pairClient(wrong, 'default')).status, 401)
  assert.equal((await post(r.port, '/parear/1', {perfil: 'default', cn: 'c'.repeat(32)})).status, 409)
})

test('desafio do servidor, token por projeto e isolamento A/B no mesmo perfil', async t => {
  const dir = home(t)
  let release
  const gate = new Promise(r => { release = r })
  const {ps, app, port} = await open(t, dir, async ({text}) => { if (text === 'A lento') await gate; return {text: text.replace(' lento', '') + '_OK'} })
  const master = ps.master()
  const c = crypto.randomBytes(16).toString('hex')
  const hello = await post(port, '/ola', {perfil: 'default', projeto: 'projA', c})
  assert.equal(hello.body.mac, derive(master, 'helena-ola-v1', 'default', 'projA|' + c + '|' + app.instance))
  assert.equal(hello.body.destino, 'projA-' + app.instance)
  const tokA = derive(master, 'helena-projeto-v1', 'default', 'projA')
  const tokB = derive(master, 'helena-projeto-v1', 'default', 'projB')
  // Token de A não abre B; sem token nada é criado.
  await assert.rejects(mcp(port, 'projB', tokA), /401/)
  await assert.rejects(mcp(port, 'projA', 'x'.repeat(64)), /401/)
  assert.deepEqual(app.projects(), [])
  const A = await mcp(port, 'projA', tokA)
  const B = await mcp(port, 'projB', tokB)
  assert.notEqual(A.destino, B.destino)
  // Destino de A recusado em B.
  const cross = await B.rpc('tools/call', {name: 'consultar', arguments: {destino: A.destino, tarefa: 'hx-a'}})
  assert.equal(cross.isError, true)
  await A.call('iniciar', {tarefa: 'hx-a', texto: 'A lento'})
  await B.call('iniciar', {tarefa: 'hx-b', texto: 'B'})
  // B não vê a tarefa de A, nem pelo mesmo ID.
  const peek = await B.call('consultar', {tarefa: 'hx-a'})
  assert.equal(peek.structuredContent?.situacao, 'incerto')
  release()
  async function final(c, id) {
    for (let i = 0; i < 100; i++) {
      const r = await c.call('consultar', {tarefa: id})
      if (!['fila', 'executando'].includes(r.structuredContent?.situacao)) return r
      await sleep(30)
    }
  }
  assert.equal((await final(B, 'hx-b')).content[0].text, 'B_OK')
  assert.equal((await final(A, 'hx-a')).content[0].text, 'A_OK')
  // Recibos em pastas separadas por projeto.
  assert.ok(fs.readdirSync(path.join(dir, '.helena-083/projA/default')).some(f => f.startsWith('r-')))
  assert.ok(fs.readdirSync(path.join(dir, '.helena-083/projB/default')).some(f => f.startsWith('r-')))
  // Chave e diretórios privados.
  assert.equal(fs.statSync(path.join(dir, '.helena-083/.perfis/default/chave')).mode & 511, 0o600)
})

test('control.js perfil: start, status, parear (JSON sem segredo) e stop; par 0.8.4 continua', async t => {
  const dir = home(t)
  const root = __dirname
  async function ctl(...args) {
    let out
    try { out = await exec(process.execPath, [root + '/control.js', ...args], {env: {HOME: dir, PATH: dir}, timeout: 9500}) } catch (e) { out = e }
    assert.equal(out.stdout.trim().split('\n').length, 1)
    return JSON.parse(out.stdout)
  }
  assert.equal((await ctl('perfil', 'status', 'default')).state, 'stopped')
  assert.equal((await ctl('perfil', 'start', '../x')).code, 'INVALID')
  const a = await ctl('perfil', 'start', 'default')
  try {
    assert.equal(a.state, 'ready')
    assert.equal(a.escopo, 'perfil')
    assert.match(a.url, /^http:\/\/127\.0\.0\.1:\d+\/$/)
    const b = await ctl('perfil', 'status', 'default')
    assert.deepEqual(b, a, 'status reconhece o serviço existente')
    const p = await ctl('perfil', 'parear', 'default')
    assert.match(p.codigo, /^\d{4,5}-[0-9A-Z]{5}-[0-9A-Z]{5}$/)
    assert.ok(!JSON.stringify(p).includes(fs.readFileSync(path.join(dir, '.helena-083/.perfis/default/chave'), 'utf8')))
    const r = await pairClient(p.codigo, 'default')
    assert.equal(r.status, 200)
    assert.equal(r.master, fs.readFileSync(path.join(dir, '.helena-083/.perfis/default/chave'), 'utf8'))
    // O modo por par (0.8.4) segue funcionando ao lado.
    const legacy = await ctl('start', 'demo', 'default')
    assert.equal(legacy.state, 'ready')
    assert.equal((await ctl('stop', 'demo', 'default')).state, 'stopped')
  } finally {
    assert.equal((await ctl('perfil', 'stop', 'default')).state, 'stopped')
  }
})
