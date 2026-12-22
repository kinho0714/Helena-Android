'use strict'
// 0.8.5 (MUSE): casos verify da R4, negativos R2/R3, fila 512 e retomada pre-envio.
const test = require('node:test')
const assert = require('node:assert/strict')
const { ExecEvents } = require('./codex/jsonl')
const { validFlags } = require('./codex/capabilities')
const { termuxExecEnv } = require('./codex/runtime')
const jobs = require('./jobs')

const WARN = "Code Mode is unavailable because code-mode host is disabled. Code mode will fail closed; enable `features.code_mode_host` and install `codex-code-mode-host`."
const thread = { type: 'thread.started', thread_id: 't1' }
const warn = { type: 'item.completed', item: { type: 'error', message: WARN } }
const start = { type: 'turn.started' }
const msg = { type: 'item.completed', item: { id: 'm1', type: 'agent_message', text: 'OK' } }
const end = { type: 'turn.completed' }
function feed(events) {
  const e = new ExecEvents()
  for (const ev of events) e.record(ev)
  return e.result().text
}
test('R4 verify: 2 positivos e 8 negativos do aviso Code Mode', () => {
  assert.equal(feed([thread, warn, start, msg, end]), 'OK')
  assert.equal(feed([thread, start, msg, end]), 'OK')
  const bad = [
    [thread, warn],
    [thread, warn, start, end],
    [thread, warn, start, msg],
    [thread, warn, start, msg, { type: 'turn.failed' }, end],
    [thread, start, warn, msg, end],
    [thread, warn, warn, start, msg, end],
    [thread, { type: 'item.completed', item: { type: 'error', message: WARN + ' extra' } }, start, msg, end],
    [thread, warn, start, { type: 'item.completed', item: { id: 'c1', type: 'command_execution' } }, msg, end],
    // extras: antes da thread, depois de concluido, tipo errado, caixa diferente
    [warn, thread, start, msg, end],
    [thread, start, msg, end, warn],
    [thread, { type: 'item.completed', item: { id: 'x', type: 'agent_message', text: WARN } }, start, msg, end],
    [thread, { type: 'item.completed', item: { type: 'error', message: WARN.toLowerCase() } }, start, msg, end],
  ]
  for (const events of bad) assert.throws(() => feed(events), e => ['UNSUPPORTED', 'PROTOCOL'].includes(e.code))
})

test('validFlags: tolerancias R3 estreitas, resto fail-closed', () => {
  const base = 'shell_tool stable false\nshell_snapshot stable false\ntool_search stable false\n'
  assert.equal(validFlags(['unified_exec'], base + 'unified_exec stable true\n'), true)
  assert.equal(validFlags(['unified_exec'], 'shell_tool stable true\nshell_snapshot stable false\nunified_exec stable true\n'), false)
  assert.equal(validFlags(['unified_exec'], base + 'unified_exec experimental true\n'), false)
  assert.equal(validFlags(['unified_exec'], 'shell_snapshot stable false\nunified_exec stable true\n'), false)
  assert.equal(validFlags(['realtime_conversation'], base + 'realtime_conversation removed true\n'), true)
  assert.equal(validFlags(['realtime_conversation'], base + 'realtime_conversation stable true\n'), false)
  assert.equal(validFlags(['tool_search_always_defer_mcp_tools'], base + 'tool_search_always_defer_mcp_tools removed true\n'), true)
  assert.equal(validFlags(['tool_search_always_defer_mcp_tools'],
    'shell_tool stable false\nshell_snapshot stable false\ntool_search stable true\ntool_search_always_defer_mcp_tools removed true\n'), false)
  assert.equal(validFlags(['unified_exec_zsh_fork'], base + 'unified_exec_zsh_fork stable true\n'), false)
  assert.equal(validFlags(['shell_zsh_fork'], base + 'shell_zsh_fork stable true\n'), false)
  assert.equal(validFlags(['hooks'], base + 'hooks removed false\n'), true)
  assert.equal(validFlags(['hooks'], base + 'hooks removed true\n'), false)
  assert.equal(validFlags(['hooks'], base), false) // ausente recusa
  assert.equal(validFlags(['hooks'], base + 'hooks stable TRUE\n'), false)
})

test('termuxExecEnv: fora do Termux sem preload; prefixo Termux desconhecido falha alto', () => {
  assert.deepEqual(termuxExecEnv('/usr'), {})
  assert.deepEqual(termuxExecEnv(undefined), {})
  assert.throws(() => termuxExecEnv('/data/user/10/com.termux/files/usr'), e => e.code === 'UNSUPPORTED')
  // Neste ambiente a lib nao existe: UNSUPPORTED, nunca erro cru/INTERNAL.
  assert.throws(() => termuxExecEnv('/data/data/com.termux/files/usr'), e => e.code === 'UNSUPPORTED')
})

function fakeMode() {
  const receipts = new Map()
  return {
    known: new Set(['LOGIN_REQUIRED', 'NOT_INSTALLED', 'UNSUPPORTED', 'LIMIT', 'TIMEOUT', 'CANCELLED', 'PROTOCOL', 'BUSY', 'INTERNAL']),
    problem: undefined,
    status: async () => ({ perfil: 'default', autenticado: 'sim', cota: 'disponivel', restrito: true, observadoEm: new Date().toISOString(), origem: 'app-server' }),
    store: {
      profile: 'default',
      exists: id => receipts.has(id),
      reserve: id => receipts.has(id) ? false : (receipts.set(id, 'incerto'), true),
      finish: (id, status) => receipts.set(id, status),
      paused: () => null,
    },
    receipts,
  }
}
async function waitDone(j, id) {
  for (let i = 0; i < 200; i++) {
    const r = await j.call('s1', 'consultar', { destino: 'alvo', tarefa: id })
    if (r.structuredContent?.pronto) return r
    if (r.isError) return r
    await new Promise(r2 => setImmediate(r2))
  }
  throw new Error('nao concluiu ' + id)
}

test('AUD-COD-04: tarefa 513 aceita; retencao expira a mais antiga sem reexecutar', async () => {
  let runs = 0
  const mode = fakeMode()
  const j = jobs('alvo', async (text, signal, id, started) => { started(); runs++; return 'resp ' + text }, 5000, 600000, mode)
  for (let i = 0; i < 513; i++) {
    const id = 't' + i
    await j.call('s1', 'iniciar', { destino: 'alvo', tarefa: id, texto: 'x' + i })
    const r = await waitDone(j, id)
    assert.equal(r.structuredContent.pronto, true, id)
  }
  assert.equal(runs, 513)
  // A mais antiga expirou por retencao: consultar nao entrega resposta e re-iniciar nao reexecuta.
  const old = await j.call('s1', 'consultar', { destino: 'alvo', tarefa: 't0' })
  assert.equal(old.isError, true)
  const again = await j.call('s1', 'iniciar', { destino: 'alvo', tarefa: 't0', texto: 'x0' })
  assert.equal(again.isError, true)
  assert.equal(runs, 513)
  const last = await j.call('s1', 'consultar', { destino: 'alvo', tarefa: 't512' })
  assert.equal(last.content[0].text, 'resp x512')
})

test('AUD-COD-06: falha pre-envio retoma mesmo ID+texto; incerto nunca reexecuta', async () => {
  let attempts = 0
  const mode = fakeMode()
  const j = jobs('alvo', async (text, signal, id, started) => {
    started(); attempts++
    if (attempts === 1) { const e = new Error('login'); e.code = 'LOGIN_REQUIRED'; e.uncertain = false; throw e }
    return 'ok'
  }, 5000, 600000, mode)
  await j.call('s1', 'iniciar', { destino: 'alvo', tarefa: 'a', texto: 'oi' })
  const failed = await waitDone(j, 'a')
  assert.equal(failed.isError, true)
  // Texto diferente com mesmo ID: conflito, sem executar.
  const conflict = await j.call('s1', 'iniciar', { destino: 'alvo', tarefa: 'a', texto: 'outro' })
  assert.match(conflict.content[0].text, /CONFLICT/)
  assert.equal(attempts, 1)
  // Mesmo ID+texto apos corrigir login: executa uma vez e conclui.
  await j.call('s1', 'iniciar', { destino: 'alvo', tarefa: 'a', texto: 'oi' })
  const done = await waitDone(j, 'a')
  assert.equal(done.content[0].text, 'ok')
  assert.equal(attempts, 2)

  let uncertainRuns = 0
  const j2 = jobs('alvo', async (text, signal, id, started) => {
    started(); uncertainRuns++
    const e = new Error('incerto'); e.code = 'TIMEOUT'; e.uncertain = true; throw e
  }, 5000, 600000, fakeMode())
  await j2.call('s1', 'iniciar', { destino: 'alvo', tarefa: 'b', texto: 'oi' })
  await waitDone(j2, 'b')
  const retry = await j2.call('s1', 'iniciar', { destino: 'alvo', tarefa: 'b', texto: 'oi' })
  assert.equal(retry.isError, true)
  assert.equal(uncertainRuns, 1)
})

test('estado_codex expoe restrito booleano no schema', async () => {
  const j = jobs('alvo', async () => 'ok', 5000, 600000, fakeMode())
  const tool = j.tools.find(t => t.name === 'estado_codex')
  assert.equal(tool.outputSchema.properties.restrito.type, 'boolean')
  const r = await j.call('s1', 'estado_codex', { destino: 'alvo' })
  assert.equal(r.structuredContent.restrito, true)
})
