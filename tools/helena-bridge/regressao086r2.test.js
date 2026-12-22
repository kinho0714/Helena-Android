'use strict'
// 0.8.6 R2 · Testes adicionais das correcoes F1-F4 (separados dos do PRE,
// que permanecem integrais). Executor ficticio, HOME temporario, sem provedor.
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const crypto = require('node:crypto')
const {spawn} = require('node:child_process')
const jobs = require('./jobs')
const {store} = require('./private')

const sleep = ms => new Promise(r => setTimeout(r, ms))
const KNOWN = new Set(['LOGIN_REQUIRED','NOT_INSTALLED','UNSUPPORTED','LIMIT','TIMEOUT','CANCELLED','PROTOCOL','BUSY','INTERNAL'])
const err = (code, uncertain) => Object.assign(new Error(code), {code, uncertain})
const hashOf = texto => crypto.createHash('sha256').update(JSON.stringify(texto)).digest('hex')

function tmpHome(t) {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'lacreme086r2-'))
  t.after(() => fs.rmSync(home, {recursive: true, force: true}))
  return home
}
function fakeExecutor(home, behavior = {}) {
  const counterFile = path.join(home, 'exec-' + Math.random().toString(36).slice(2) + '.log')
  const gates = new Map()
  const run = async (text, signal, id, started) => {
    fs.appendFileSync(counterFile, id + '\n')
    if (behavior.beforeStart) throw behavior.beforeStart
    started()
    if (behavior.gate) await new Promise(resolve => gates.set(id, resolve))
    if (behavior.afterStart) throw behavior.afterStart
    return 'resposta:' + text
  }
  return {run, release: id => gates.get(id)?.(),
    count: id => fs.existsSync(counterFile)
      ? fs.readFileSync(counterFile, 'utf8').trim().split('\n').filter(l => l === id).length : 0}
}
function bridge(home, executor, {project = 'proj-a', profile = 'default', timeout = 5000} = {}) {
  const st = store(project, profile, home)
  const mode = {store: st, problem: undefined, known: KNOWN, status: async () => ({})}
  const j = jobs('destino', executor.run, timeout, 600000, mode)
  return {j, store: st, call: (s, name, args) => j.call(s, name, {destino: 'destino', ...args})}
}
async function until(fn, ms = 3000) {
  const end = Date.now() + ms
  while (Date.now() < end) { if (fn()) return true; await sleep(5) }
  return fn()
}

test('F1: dois servicos do mesmo par, mesmo ID simultaneo: uma execucao', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const a = bridge(home, ex)
  const b = bridge(home, ex) // segunda instancia, mesmo store/recibos
  a.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  const second = b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.match(second.content[0].text, /HELENA:CHECK/)
  assert.ok(await until(() => ex.count('t1') === 1))
  ex.release('t1')
  assert.ok(await until(() => a.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  assert.equal(ex.count('t1'), 1)
})

test('F1: recibo parcial ou sem sidecar e conservador (CHECK, sem reexecutar)', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  // Crash apos criar recibo e antes do sidecar: status puro, sem hash.
  assert.equal(st.reserve('sem-meta'), true)
  assert.equal(st.receipt('sem-meta').legacy, true)
  const ex = fakeExecutor(home)
  const b = bridge(home, ex)
  assert.match(b.call('s1', 'iniciar', {tarefa: 'sem-meta', texto: 'ola'}).content[0].text, /HELENA:CHECK/)
  // Recibo legado de versao anterior (status puro 'falhou'): nunca retomavel.
  const legacyDir = st.dir
  const legacyFile = path.join(legacyDir, 'r-' + crypto.createHash('sha256').update('legada').digest('hex'))
  fs.writeFileSync(legacyFile, 'falhou', {mode: 0o600})
  assert.match(b.call('s1', 'iniciar', {tarefa: 'legada', texto: 'ola'}).content[0].text, /HELENA:CHECK/)
  await sleep(50)
  assert.equal(ex.count('sem-meta') + ex.count('legada'), 0)
})

test('F3: retomada pos-reinicio com conteudo diferente e CONFLICT', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {beforeStart: err('LOGIN_REQUIRED', false)})
  const first = bridge(home, ex)
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'original'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'falhou'))
  const exAfter = fakeExecutor(home)
  const second = bridge(home, exAfter)
  assert.match(second.call('s1', 'iniciar', {tarefa: 't1', texto: 'outro'}).content[0].text, /HELENA:CONFLICT/)
  // E a retomada correta continua possivel depois do conflito.
  second.call('s1', 'iniciar', {tarefa: 't1', texto: 'original'})
  assert.ok(await until(() => exAfter.count('t1') === 1))
})

test('F3: duas retomadas simultaneas pos-reinicio: uma execucao', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {beforeStart: err('LOGIN_REQUIRED', false)})
  const first = bridge(home, ex)
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'falhou'))
  const exAfter = fakeExecutor(home, {gate: true})
  const a = bridge(home, exAfter)
  const b = bridge(home, exAfter)
  a.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  const second = b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.match(second.content[0].text, /HELENA:CHECK/)
  assert.ok(await until(() => exAfter.count('t1') === 1))
  exAfter.release('t1')
  await sleep(50)
  assert.equal(exAfter.count('t1'), 1)
})

test('F3: claim concorrente entre processos tem um unico vencedor', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  const hash = hashOf('ola')
  assert.equal(st.reserve('t1', hash), true)
  st.finish('t1', 'falhou', {hash, notSent: true})
  const fixture = path.join(__dirname, '..', 'test-fixtures086', 'retomada-concorrente.js')
  let doubleWins = 0
  for (let r = 0; r < 20; r++) {
    const id = 'claim-' + r
    st.reserve(id, hash)
    st.finish(id, 'falhou', {hash, notSent: true})
    const go = path.join(home, 'go-' + r)
    const child = () => new Promise((resolve, reject) => {
      const p = spawn(process.execPath, [fixture, home, 'proj-a', 'default', id, hash, go],
        {env: {...process.env, HOME: home}})
      let out = ''
      p.stdout.on('data', d => out += d)
      p.on('error', reject)
      p.on('close', () => resolve(out.trim()))
    })
    const both = Promise.all([child(), child()])
    await sleep(100)
    fs.writeFileSync(go, 'vai')
    const results = await both
    if (results.filter(x => x === 'true').length > 1) doubleWins++
    assert.equal(results.filter(x => x === 'true').length, 1)
  }
  assert.equal(doubleWins, 0)
})

test('F2: timeout depois do inicio continua incerto e nao retoma', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const b = bridge(home, ex, {timeout: 80})
  b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => b.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'incerto'))
  b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  await sleep(300)
  assert.equal(ex.count('t1'), 1)
  ex.release('t1')
})

test('F4: cancelar executando travado libera a fila; retorno tardio descartado', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const b = bridge(home, ex)
  b.call('s1', 'iniciar', {tarefa: 'travada', texto: 'x'})
  b.call('s1', 'iniciar', {tarefa: 'seguinte', texto: 'x'})
  assert.ok(await until(() => ex.count('travada') === 1))
  assert.equal(b.call('s1', 'cancelar', {tarefa: 'travada'}).structuredContent.situacao, 'incerto')
  assert.ok(await until(() => ex.count('seguinte') === 1, 1500))
  ex.release('travada') // retorno tardio
  ex.release('seguinte')
  assert.ok(await until(() => b.call('s1', 'consultar', {tarefa: 'seguinte'}).structuredContent?.pronto))
  assert.equal(b.call('s1', 'consultar', {tarefa: 'travada'}).structuredContent.situacao, 'incerto')
})

test('F4: quarentena limitada a 1; segunda travada segura a fila ate settle', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const b = bridge(home, ex, {timeout: 80})
  b.call('s1', 'iniciar', {tarefa: 'a', texto: 'x'})
  b.call('s1', 'iniciar', {tarefa: 'b', texto: 'x'})
  b.call('s1', 'iniciar', {tarefa: 'c', texto: 'x'})
  assert.ok(await until(() => ex.count('b') === 1, 1500)) // a em quarentena, b executa
  await sleep(400) // b tambem estoura timeout, mas quarentena ja ocupada
  assert.equal(ex.count('c'), 0)
  ex.release('a') // settle da quarentenada libera o avanco
  assert.ok(await until(() => ex.count('c') === 1, 1500))
  ex.release('b'); ex.release('c')
})
