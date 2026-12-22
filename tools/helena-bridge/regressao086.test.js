'use strict'
// 0.8.6-pre · Regressao de robustez Helena<->Codex (ponte Node).
// Executor ficticio com contador persistido em arquivo, barreiras deterministicas,
// HOME temporario e recibos ficticios. Nenhuma chamada real a provedor/Termux.
// Testes marcados ACHADO afirmam o comportamento correto e FALHAM no codigo atual:
// sao a reproducao minima do defeito, nao erro do teste.
const test = require('node:test')
const assert = require('node:assert/strict')
const fs = require('node:fs')
const os = require('node:os')
const path = require('node:path')
const {spawn} = require('node:child_process')
const jobs = require('./jobs')
const codexMode = require('./codex-mode')
const {store} = require('./private')

const sleep = ms => new Promise(r => setTimeout(r, ms))
const KNOWN = new Set(['LOGIN_REQUIRED','NOT_INSTALLED','UNSUPPORTED','LIMIT','TIMEOUT','CANCELLED','PROTOCOL','BUSY','INTERNAL'])
const err = (code, uncertain) => Object.assign(new Error(code), {code, uncertain})

function tmpHome(t) {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'lacreme086-'))
  t.after(() => fs.rmSync(home, {recursive: true, force: true}))
  return home
}
// Executor ficticio: conta execucoes em arquivo (sobrevive a "reinicio" da ponte)
// e pode segurar a execucao numa barreira ate o teste liberar.
function fakeExecutor(home, behavior = {}) {
  const counterFile = path.join(home, 'execucoes-' + Math.random().toString(36).slice(2) + '.log')
  const gates = new Map()
  const run = async (text, signal, id, started) => {
    fs.appendFileSync(counterFile, id + '\n')
    if (behavior.beforeStart) throw behavior.beforeStart
    started()
    if (behavior.gate) await new Promise((resolve, reject) => {
      gates.set(id, resolve)
      if (behavior.respectAbort) signal.addEventListener('abort', () => reject(err('CANCELLED', true)), {once: true})
    })
    if (behavior.afterStart) throw behavior.afterStart
    return 'resposta:' + text
  }
  return {
    run,
    release: id => gates.get(id)?.(),
    count: id => {
      if (!fs.existsSync(counterFile)) return 0
      const lines = fs.readFileSync(counterFile, 'utf8').trim().split('\n').filter(Boolean)
      return id ? lines.filter(l => l === id).length : lines.length
    },
  }
}
function bridge(t, {home, project = 'proj-a', profile = 'default', executor, timeout = 5000, retention = 600000, storeOverride} = {}) {
  const st = storeOverride || store(project, profile, home)
  const mode = {store: st, problem: undefined, known: KNOWN, status: async () => ({})}
  const j = jobs('destino', executor.run, timeout, retention, mode)
  const call = (session, name, args) => j.call(session, name, {destino: 'destino', ...args})
  return {j, call, store: st}
}
async function until(fn, ms = 3000) {
  const end = Date.now() + ms
  while (Date.now() < end) { if (fn()) return true; await sleep(5) }
  return fn()
}

test('duas submissoes simultaneas mesmo ID+texto+sessao: uma execucao', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex})
  const a = call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  const b = call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.equal(a.structuredContent.situacao, 'fila')
  assert.ok(['fila', 'executando'].includes(b.structuredContent.situacao))
  assert.ok(await until(() => ex.count('t1') === 1))
  ex.release('t1')
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  const r = call('s1', 'consultar', {tarefa: 't1'})
  assert.equal(r.content[0].text, 'resposta:ola')
  // Consultar de novo e leitura idempotente: mesma resposta, sem reexecutar.
  assert.equal(call('s1', 'consultar', {tarefa: 't1'}).content[0].text, 'resposta:ola')
  assert.equal(ex.count('t1'), 1)
})

test('dois pedidos intencionais iguais com IDs distintos executam duas vezes', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'mesmo texto'})
  call('s1', 'iniciar', {tarefa: 't2', texto: 'mesmo texto'})
  assert.ok(await until(() => ex.count() === 2))
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't2'}).structuredContent?.pronto))
})

test('perda da resposta apos aceite: mesma sessao recupera, outra sessao recebe CHECK', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'}) // resposta inicial "perdida"
  assert.ok(await until(() => ex.count('t1') === 1))
  ex.release('t1')
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  // Reconexao com sessao nova nao le nem reexecuta: CHECK, contador intacto.
  const other = call('s2', 'consultar', {tarefa: 't1'})
  assert.match(other.content[0].text, /HELENA:CHECK/)
  assert.match(call('s2', 'iniciar', {tarefa: 't1', texto: 'ola'}).content[0].text, /HELENA:CHECK/)
  assert.equal(ex.count('t1'), 1)
})

test('interrupcao antes do inicio (pre-envio) permite retomar; depois do inicio, nunca', async t => {
  const home = tmpHome(t)
  let failBefore = true
  const ex = fakeExecutor(home)
  const flaky = async (text, signal, id, started) => {
    if (id === 'pre' && failBefore) { failBefore = false; throw err('LOGIN_REQUIRED', false) }
    return ex.run(text, signal, id, started)
  }
  const {call} = bridge(t, {home, executor: {run: flaky}})
  call('s1', 'iniciar', {tarefa: 'pre', texto: 'ola'})
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 'pre'}).structuredContent?.situacao === 'falhou'))
  call('s1', 'iniciar', {tarefa: 'pre', texto: 'ola'})
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 'pre'}).structuredContent?.pronto))
  assert.equal(ex.count('pre'), 1) // so a retomada executou de verdade

  const ex2 = fakeExecutor(home, {afterStart: err('INTERNAL', true)})
  const b2 = bridge(t, {home, project: 'proj-b', executor: ex2})
  b2.call('s1', 'iniciar', {tarefa: 'pos', texto: 'ola'})
  assert.ok(await until(() => b2.call('s1', 'consultar', {tarefa: 'pos'}).structuredContent?.situacao === 'incerto'))
  const again = b2.call('s1', 'iniciar', {tarefa: 'pos', texto: 'ola'})
  assert.match(again.content[0].text, /HELENA:INTERNAL incerto/)
  await sleep(50)
  assert.equal(ex2.count('pos'), 1)
})

test('cancelar na fila nunca executa; ACHADO: mesmo ID nao pode ser reenviado', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 'longa', texto: 'segura a fila'})
  call('s1', 'iniciar', {tarefa: 'na-fila', texto: 'ola'})
  assert.equal(call('s1', 'cancelar', {tarefa: 'na-fila'}).structuredContent.situacao, 'cancelado')
  assert.ok(await until(() => ex.count('longa') === 1))
  ex.release('longa')
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 'longa'}).structuredContent?.pronto))
  await sleep(50)
  assert.equal(ex.count('na-fila'), 0) // nunca executou: certamente pre-envio
  // Comportamento correto seria retomar como falha pre-envio (AUD-COD-06).
  call('s1', 'iniciar', {tarefa: 'na-fila', texto: 'ola'})
  assert.ok(await until(() => ex.count('na-fila') === 1, 500),
    'ACHADO: cancelamento na fila queima o ID (notSent nao marcado em jobs.js cancel())')
})

test('cancelar executando: retorno tardio descartado, incerto, sem reenvio', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true}) // ignora abort: retorno tardio
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => ex.count('t1') === 1))
  assert.equal(call('s1', 'cancelar', {tarefa: 't1'}).structuredContent.situacao, 'incerto')
  ex.release('t1') // executor conclui depois do cancelamento
  await sleep(50)
  const r = call('s1', 'consultar', {tarefa: 't1'})
  assert.equal(r.structuredContent.situacao, 'incerto')
  assert.notEqual(r.content[0].text, 'resposta:ola')
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  await sleep(50)
  assert.equal(ex.count('t1'), 1)
})

test('ACHADO: timeout com executor que ignora abort trava a fila inteira', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex, timeout: 80})
  call('s1', 'iniciar', {tarefa: 'travada', texto: 'ola'})
  call('s1', 'iniciar', {tarefa: 'seguinte', texto: 'ola'})
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 'travada'}).structuredContent?.situacao === 'incerto'))
  // A vaga ativa so libera quando a promessa do executor settle (finally do pump).
  const avancou = await until(() => ex.count('seguinte') === 1, 600)
  ex.release('travada'); ex.release('seguinte')
  assert.ok(avancou, 'ACHADO: apos timeout, proxima tarefa nao executa enquanto executor nao settle')
})

test('mesma identidade com texto diferente: CONFLICT durante e depois, resposta preservada', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'original'})
  assert.ok(await until(() => ex.count('t1') === 1))
  assert.match(call('s1', 'iniciar', {tarefa: 't1', texto: 'outro'}).content[0].text, /HELENA:CONFLICT/)
  ex.release('t1')
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  assert.match(call('s1', 'iniciar', {tarefa: 't1', texto: 'outro'}).content[0].text, /HELENA:CONFLICT/)
  assert.equal(call('s1', 'consultar', {tarefa: 't1'}).content[0].text, 'resposta:original')
  assert.equal(ex.count('t1'), 1)
})

test('troca de projeto/perfil: mesmo ID isolado por recibo, sem mistura', async t => {
  const home = tmpHome(t)
  const exA = fakeExecutor(home)
  const exB = fakeExecutor(home)
  const exBiz = fakeExecutor(home)
  const a = bridge(t, {home, project: 'proj-a', profile: 'default', executor: exA})
  const b = bridge(t, {home, project: 'proj-b', profile: 'default', executor: exB})
  const biz = bridge(t, {home, project: 'proj-a', profile: 'business1', executor: exBiz})
  for (const x of [a, b, biz]) x.call('s1', 'iniciar', {tarefa: 'mesmo-id', texto: 'ola'})
  for (const x of [a, b, biz])
    assert.ok(await until(() => x.call('s1', 'consultar', {tarefa: 'mesmo-id'}).structuredContent?.pronto))
  // Cada par projeto/perfil executou a sua: isolamento, nao duplicidade.
  assert.equal(exA.count('mesmo-id') + exB.count('mesmo-id') + exBiz.count('mesmo-id'), 3)
})

test('reinicio da ponte: recibo impede reexecucao, mas resposta concluida se perde (CHECK)', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const first = bridge(t, {home, executor: ex})
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  // "Reinicio": instancia nova de jobs, mesmo HOME/recibos, executor que nao pode rodar.
  const exAfter = fakeExecutor(home)
  const second = bridge(t, {home, executor: exAfter})
  assert.match(second.call('s1', 'consultar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  assert.match(second.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'}).content[0].text, /HELENA:CHECK/)
  await sleep(50)
  assert.equal(exAfter.count(), 0)
})

test('drop de sessao apos conclusao apaga a resposta e nao reexecuta', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const {j, call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.pronto))
  j.drop('s1') // expiracao de sessao/DELETE/shutdown no server.js
  assert.match(call('s2', 'consultar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  assert.match(call('s1', 'consultar', {tarefa: 't1'}).content[0].text, /HELENA:CHECK/)
  assert.equal(ex.count('t1'), 1)
})

test('fila cheia: BUSY nao queima o ID e a retomada executa uma vez', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {gate: true})
  const {call} = bridge(t, {home, executor: ex})
  call('s1', 'iniciar', {tarefa: 'ativa', texto: 'x'})
  for (let i = 0; i < 8; i++) call('s1', 'iniciar', {tarefa: 'fila-' + i, texto: 'x'})
  assert.match(call('s1', 'iniciar', {tarefa: 'excedente', texto: 'x'}).content[0].text, /HELENA:BUSY/)
  assert.ok(await until(() => ex.count('ativa') === 1))
  ex.release('ativa')
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 'ativa'}).structuredContent?.pronto))
  for (let i = 0; i < 8; i++) { assert.ok(await until(() => ex.count('fila-' + i) === 1)); ex.release('fila-' + i) }
  call('s1', 'iniciar', {tarefa: 'excedente', texto: 'x'})
  assert.ok(await until(() => ex.count('excedente') === 1))
  ex.release('excedente')
})

test('falha ao gravar recibo final: concluido vira incerto e resposta se perde', async t => {
  const home = tmpHome(t)
  const real = store('proj-a', 'default', home)
  const broken = {...real, finish: () => { throw new Error('disco') }}
  const ex = fakeExecutor(home)
  const {call} = bridge(t, {home, executor: ex, storeOverride: broken})
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'incerto'))
  assert.equal(ex.count('t1'), 1)
  call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  await sleep(50)
  assert.equal(ex.count('t1'), 1) // fail-closed: nao reexecuta
})

test('ACHADO: BUSY por lock global ocupado queima o ID sem enviar', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  const release = st.lock('global') // outra operacao Codex em andamento
  assert.ok(release)
  let adapterRuns = 0
  const factory = () => ({
    status: async () => ({}),
    run: async () => { adapterRuns++; return {text: 'ok'} },
    close: async () => {},
  })
  const mode = codexMode(st, factory, {lockWait: 150})
  const j = jobs('destino', mode.run, 5000, 600000, mode)
  const call = (name, args) => j.call('s1', name, {destino: 'destino', ...args})
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => call('consultar', {tarefa: 't1'}).structuredContent?.situacao === 'indisponivel'))
  assert.equal(adapterRuns, 0) // certamente nao enviou
  release()
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => adapterRuns === 1, 800),
    'ACHADO: BUSY pre-envio sem uncertain=false nao retoma (codex-mode.js fail(BUSY))')
})

test('ACHADO: limite pausado entre aceite e execucao queima o ID', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  let adapterRuns = 0
  const factory = () => ({
    status: async () => ({}),
    run: async () => { adapterRuns++; return {text: 'ok'} },
    close: async () => {},
  })
  const mode = codexMode(st, factory, {lockWait: 150})
  // Pausa entra depois da checagem de admissao do jobs: simula chamando run direto
  // via jobs com store.paused() alternando na primeira leitura pos-reserva.
  let reads = 0
  const st2 = {...st, paused: () => (++reads === 1 ? null : st.paused())}
  st.pause(new Date(Date.now() + 60000).toISOString())
  const mode2 = {...mode, store: st2}
  const j = jobs('destino', mode.run, 5000, 600000, mode2)
  const call = (name, args) => j.call('s1', name, {destino: 'destino', ...args})
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => call('consultar', {tarefa: 't1'}).structuredContent?.situacao === 'limite'))
  assert.equal(adapterRuns, 0)
  st.resume()
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => adapterRuns === 1, 800),
    'ACHADO: LIMIT pre-envio sem uncertain=false nao retoma apos resume')
})

test('ACHADO: reserva concorrente entre dois processos pode ter dois vencedores', async t => {
  const home = tmpHome(t)
  const fixture = path.join(__dirname, '..', 'test-fixtures086', 'reserva-concorrente.js')
  let doubleWins = 0
  const rounds = 30
  for (let r = 0; r < rounds; r++) {
    const go = path.join(home, 'go-' + r)
    const child = () => new Promise((resolve, reject) => {
      const p = spawn(process.execPath, [fixture, home, 'proj-a', 'default', 'tarefa-' + r, go],
        {env: {...process.env, HOME: home}})
      let out = ''
      p.stdout.on('data', d => out += d)
      p.on('error', reject)
      p.on('close', () => resolve(out.trim()))
    })
    const both = Promise.all([child(), child()])
    await sleep(120) // os dois filhos armados na barreira
    fs.writeFileSync(go, 'vai')
    const results = await both
    if (results.filter(x => x === 'true').length > 1) doubleWins++
  }
  t.diagnostic(`rodadas com dois vencedores: ${doubleWins}/${rounds}`)
  assert.equal(doubleWins, 0,
    'ACHADO: reserve() le-depois-renomeia sem exclusao; dois servicos do mesmo par executariam duplicado')
})

test('ACHADO: retomada pre-envio nao sobrevive a reinicio da ponte', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home, {beforeStart: err('LOGIN_REQUIRED', false)})
  const first = bridge(t, {home, executor: ex})
  first.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {tarefa: 't1'}).structuredContent?.situacao === 'falhou'))
  // Reinicio: recibo 'falhou' existe, mas notSent era so memoria.
  const exAfter = fakeExecutor(home)
  const second = bridge(t, {home, executor: exAfter})
  second.call('s1', 'iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => exAfter.count('t1') === 1, 600),
    'ACHADO: apos reinicio, falha pre-envio vira CHECK e nao retoma (AUD-COD-06 so em memoria)')
})

test('ACHADO: timeout durante espera de lock vira incerto sem nunca enviar', async t => {
  const home = tmpHome(t)
  const st = store('proj-a', 'default', home)
  const release = st.lock('global')
  let adapterRuns = 0
  const factory = () => ({
    status: async () => ({}),
    run: async () => { adapterRuns++; return {text: 'ok'} },
    close: async () => {},
  })
  const mode = codexMode(st, factory, {lockWait: 5000})
  const j = jobs('destino', mode.run, 120, 600000, mode) // timeout jobs < lockWait
  const call = (name, args) => j.call('s1', name, {destino: 'destino', ...args})
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => call('consultar', {tarefa: 't1'}).structuredContent?.situacao === 'incerto'))
  assert.equal(adapterRuns, 0) // nunca enviou, mas virou incerto (AUD-COD-05)
  release()
  call('iniciar', {tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => adapterRuns === 1, 800),
    'ACHADO: timeout pre-envio queima o ID como incerto, sem retomada')
})

test('sem mode (executor local), reinicio reexecuta mesmo ID: garantia e so com recibo', async t => {
  const home = tmpHome(t)
  const ex = fakeExecutor(home)
  const first = jobs('destino', ex.run, 5000, 600000) // sem mode, sem recibos
  first.call('s1', 'iniciar', {destino: 'destino', tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => first.call('s1', 'consultar', {destino: 'destino', tarefa: 't1'}).structuredContent?.pronto))
  const second = jobs('destino', ex.run, 5000, 600000)
  second.call('s1', 'iniciar', {destino: 'destino', tarefa: 't1', texto: 'ola'})
  assert.ok(await until(() => ex.count('t1') === 2))
  t.diagnostic('sem recibo persistente nao ha idempotencia entre reinicios')
})
