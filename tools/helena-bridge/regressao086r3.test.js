'use strict'
// 0.8.6 R3 · Persistencia e recuperacao de respostas da ponte.
// Executor ficticio, HOME temporario, sem provedor. Testes anteriores intactos:
// consultar/iniciar mantem CHECK apos reinicio/drop; recuperar e o caminho novo.
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const crypto = require('node:crypto')
const jobs = require('./jobs')
const {store} = require('./private')

const sleep = ms => new Promise(r => setTimeout(r, ms))
const KNOWN = new Set(['LOGIN_REQUIRED','NOT_INSTALLED','UNSUPPORTED','LIMIT','TIMEOUT','CANCELLED','PROTOCOL','BUSY','INTERNAL'])

function tmpHome(t) {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'lacreme086r3-'))
  t.after(() => fs.rmSync(home, {recursive: true, force: true}))
  return home
}
function fakeExecutor(home, behavior = {}) {
  const counterFile = path.join(home, 'exec-' + Math.random().toString(36).slice(2) + '.log')
  const gates = new Map()
  const run = async (text, signal, id, started) => {
    fs.appendFileSync(counterFile, id + '\n')
    started()
    if (behavior.gate) await new Promise(resolve => gates.set(id, resolve))
    return behavior.answer ?? ('resposta:' + text)
  }
  return {run, release: id => gates.get(id)?.(),
    count: id => fs.existsSync(counterFile)
      ? fs.readFileSync(counterFile, 'utf8').trim().split('\n').filter(l => l === id).length : 0}
}
function bridge(home, executor, {project = 'proj-a', profile = 'default', timeout = 5000, storeOverride} = {}) {
  const st = storeOverride || store(project, profile, home)
  const mode = {store: st, problem: undefined, known: KNOWN, status: async () => ({})}
  const j = jobs('destino', executor.run, timeout, 600000, mode)
  return {j, store: st, call: (s, name, args) => j.call(s, name, {destino: 'destino', ...args})}
}
async function until(fn, ms = 3000) {
  const end = Date.now() + ms
  while (Date.now() < end) { if (fn()) return true; await sleep(5) }
  return fn()
}

test('recuperar apos reinicio devolve concluido sem reexecutar; consultar segue CHECK', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const first = bridge(home, ex)
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  const exAfter = fakeExecutor(home)
  const second = bridge(home, exAfter)
  assert.match(second.call('s2', 'consultar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  const r = second.call('s2', 'recuperar', {tarefa: 't1'})
  assert.equal(r.structuredContent.situacao, 'concluido')
  assert.equal(r.structuredContent.pronto, true)
  assert.equal(r.content[0].text, 'resposta:ola')
  assert.equal(exAfter.count('t1'), 0)
})

test('recuperar apos drop de sessao; isolamento entre projeto e perfil', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const a = bridge(home, ex)
  a.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => a.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  a.j.drop('s1')
  assert.equal(a.call('s2', 'recuperar', {tarefa: 't1'}).content[0].text, 'resposta:ola')
  const b = bridge(home, fakeExecutor(home), {project: 'proj-b'})
  const biz = bridge(home, fakeExecutor(home), {profile: 'business1'})
  assert.match(b.call('s1', 'recuperar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  assert.match(biz.call('s1', 'recuperar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
})

test('resposta tardia apos timeout fica recuperavel como incerto, sem entregar sozinha', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const b = bridge(home, ex, {timeout: 80})
  b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => b.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'incerto'))
  ex.release('t1')
  assert.ok(await until(() => b.call('s2', 'recuperar', {tarefa: 't1'}).content[0].text === 'resposta:ola'))
  const r = b.call('s2', 'recuperar', {tarefa: 't1'})
  assert.equal(r.structuredContent.situacao, 'incerto')
  assert.equal(r.structuredContent.pronto, false)
  assert.equal(ex.count('t1'), 1)
})

test('resposta longa de 6000 caracteres persiste e recupera integral', async t => {
  const home = tmpHome(t)
  const answer = 'x'.repeat(6000)
  const ex = fakeExecutor(home, {answer})
  const first = bridge(home, ex)
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  const second = bridge(home, fakeExecutor(home))
  assert.equal(second.call('s2', 'recuperar', {tarefa: 't1'}).content[0].text, answer)
})

test('sidecar adulterado ou hash divergente nao recupera', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const b = bridge(home, ex)
  b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => b.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  const file = path.join(b.store.dir,
    'r-' + crypto.createHash('sha256').update('t1').digest('hex') + '.resposta')
  const saved = JSON.parse(fs.readFileSync(file, 'utf8'))
  saved.hash = '0'.repeat(64)
  fs.writeFileSync(file, JSON.stringify(saved), {mode: 0o600})
  const second = bridge(home, fakeExecutor(home))
  assert.match(second.call('s2', 'recuperar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  fs.writeFileSync(file, '{quebrado', {mode: 0o600})
  assert.match(second.call('s2', 'recuperar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
})

test('falha ao persistir resposta vira incerto, sem prometer recuperacao', async t => {
  const home = tmpHome(t)
  const real = store('proj-a', 'default', home)
  const broken = {...real, saveAnswer: () => { throw new Error('disco') }}
  const ex = fakeExecutor(home)
  const b = bridge(home, ex, {storeOverride: broken})
  b.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => b.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'incerto'))
  assert.equal(ex.count('t1'), 1)
})

test('poda: respostas por idade/quantidade; recibo so com idade E quantidade; incerto nunca', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  const hash = 'a'.repeat(64)
  const old = Date.now() - 40 * 86400000
  for (const id of ['velha-1', 'velha-2', 'velha-3']) {
    st.reserve(id, hash)
    st.saveAnswer(id, hash, 'resposta ' + id, old)
    st.finish(id, 'concluido', {hash, notSent: false})
  }
  st.reserve('incerta', hash) // nunca podada
  st.reserve('retomavel', hash)
  st.finish('retomavel', 'falhou', {hash, notSent: true}) // nunca podada
  for (const name of fs.readdirSync(st.dir)) {
    const file = path.join(st.dir, name)
    fs.utimesSync(file, new Date(old), new Date(old))
  }
  // Idade sozinha nao apaga recibo (dupla condicao), mas expira respostas.
  let r = st.prune({answerRetentionMs: 86400000, maxAnswers: 512,
    receiptRetentionMs: 2592000000, maxReceipts: 2000})
  assert.equal(r.answersRemoved, 3)
  assert.equal(r.receiptsRemoved, 0)
  assert.ok(st.exists('velha-1'))
  // Idade + quantidade: apaga terminais antigos, preserva incerto/retomavel.
  r = st.prune({answerRetentionMs: 86400000, maxAnswers: 512,
    receiptRetentionMs: 2592000000, maxReceipts: 1})
  assert.equal(r.receiptsRemoved, 2)
  assert.ok(st.exists('incerta'))
  assert.ok(st.exists('retomavel'))
})

test('ferramenta recuperar so em mode, leitura local, schema de consultar', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const withMode = bridge(home, ex)
  const tool = withMode.j.tools.find(x => x.name === 'recuperar')
  assert.ok(tool)
  assert.equal(tool.annotations.readOnlyHint, true)
  assert.equal(tool.annotations.openWorldHint, false)
  assert.deepEqual(Object.keys(tool.outputSchema.properties).sort(), ['pronto', 'situacao', 'tarefa'])
  const noMode = jobs('destino', ex.run, 5000, 600000)
  assert.equal(noMode.tools.some(x => x.name === 'recuperar'), false)
})
