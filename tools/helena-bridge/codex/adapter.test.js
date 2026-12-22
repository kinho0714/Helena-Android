'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createCodexAdapter } = require('./index');
const { buildRuntime } = require('./runtime');
const { ExecEvents, JsonLines } = require('./jsonl');
const { quotaOf } = require('./quota');
const { fixture, FINAL, stamp } = require('./fixture');

function code(expected, uncertain) {
  return e => {
    assert.equal(e.code, expected);
    assert.equal(e.uncertain, uncertain);
    assert.doesNotMatch(e.message, /fixture-secret|fixture-private|fixture\/profiles/);
    return true;
  };
}
const run = adapter => adapter.run({ taskId: 'task-1', text: 'Responda somente HELENA_CODEX_OK' });

test('interface CommonJS síncrona exige IDs, não aceita caminhos de tarefa', async () => {
  assert.throws(() => createCodexAdapter({ profile: '../default', project: 'aurora' }), code('PROTOCOL', false));
  assert.throws(() => createCodexAdapter({ profile: 'default', project: '../../repo' }), code('PROTOCOL', false));
  const a = createCodexAdapter({ profile: 'default', project: 'aurora', executable: '/malicious' });
  assert.deepEqual(Object.keys(a).sort(), ['close', 'run', 'status']);
  await a.close();
  await assert.rejects(run(a), code('CANCELLED', false));
});

test('EVENTOS.jsonl: mensagem final e consumo real; texto via stdin, shell false e flags', async () => {
  const f = fixture(), a = f.adapter();
  assert.deepEqual(await run(a), { text: 'HELENA_CODEX_OK', usage: { inputTokens: 13225, outputTokens: 9 } });
  const [c] = f.turns();
  assert.deepEqual(c.args.slice(-6), ['--skip-git-repo-check','--ephemeral','--sandbox','read-only','--json','-']);
  for (const flag of ['--ignore-user-config','features.shell_tool=false','features.hooks=false','mcp_servers={}']) assert.ok(c.args.includes(flag), flag);
  assert.equal(c.input, 'Responda somente HELENA_CODEX_OK');
  assert.ok(!c.args.includes(c.input));
  assert.equal(c.settings.shell, false);
  assert.equal(c.settings.detached, true);
  assert.match(c.settings.cwd, /\/work\/\d+\/cwd$/);
  assert.equal(f.cleaned.length, 1);
  await a.close();
});

test('dois perfis, ambientes distintos e controle negativo; sem inferir identidade', async () => {
  const f = fixture(), a = f.adapter(), b = f.adapter('trabalho', 'beta');
  await run(a); await run(b);
  assert.deepEqual(f.turns().map(c => c.settings.env.CODEX_HOME), ['/fixture/profiles/default', '/fixture/profiles/trabalho']);
  assert.notEqual(f.turns()[0].settings.env.HOME, f.turns()[1].settings.env.HOME);
  const probes = f.calls.filter(c => c.args.includes('login') && c.args.includes('status') && c.settings.env.CODEX_HOME.endsWith('/probe'));
  assert.equal(probes.length, 2);
  assert.equal(f.turns().length, 2);
});

test('isolamento não confirmado: sessão no controle negativo bloqueia turno', async () => {
  const f = fixture({ fallback: true });
  await assert.rejects(run(f.adapter('trabalho')), code('UNSUPPORTED', false));
  assert.equal(f.turns().length, 0);
});

test('perfil adicional sem sessão não recorre ao default', async () => {
  const f = fixture({ notLoggedIn: ['trabalho'] });
  await assert.rejects(run(f.adapter('trabalho')), code('LOGIN_REQUIRED', false));
  assert.equal(f.turns().length, 0);
  assert.ok(!f.calls.some(c => c.settings.env.CODEX_HOME === '/fixture/profiles/default'));
  assert.equal((await f.adapter('trabalho').status()).autenticado, 'nao');
});

test('API key não é login ChatGPT para a ponte', async () => {
  const f = fixture({ apiKey: true });
  await assert.rejects(run(f.adapter()), code('UNSUPPORTED', false));
  assert.equal(f.turns().length, 0);
});

test('flags ausentes ou feature essencial ainda ativa bloqueiam antes de enviar', async () => {
  for (const options of [{ noEphemeral: true }, { unsafeFeature: true }, { unsafeSelected: true }]) {
    const f = fixture(options);
    await assert.rejects(run(f.adapter()), code('UNSUPPORTED', false));
    assert.equal(f.turns().length, 0);
  }
});

test('UTF-8 fragmentado, reasoning e mensagens intermediárias não são resposta', async () => {
  const events = [...FINAL.slice(0, 2),
    { type: 'item.completed', item: { id: 'r', type: 'reasoning', text: 'fixture-secret reasoning' } },
    { type: 'item.completed', item: { id: 'c', type: 'agent_message', phase: 'commentary', text: 'Pensei...' } },
    { type: 'item.completed', item: { id: 'f', type: 'agent_message', phase: 'final_answer', text: 'Olá, 🧠 ação!' } },
    { type: 'turn.completed' }];
  const f = fixture({ events, fragment: true });
  assert.deepEqual(await run(f.adapter()), { text: 'Olá, 🧠 ação!' });
});

test('JSONL inválido, parcial, commentary sem final e EOF sem turn.completed falham', async () => {
  const commentary = [...FINAL.slice(0, 2), { type: 'item.completed', item: { id: 'c', type: 'agent_message', phase: 'commentary', text: 'não final' } }, FINAL[3]];
  const partial = [...FINAL.slice(0, 2), { type: 'item.updated', item: { id: 'f', type: 'agent_message', text: 'parcial' } }, FINAL[3]];
  for (const options of [{ raw: '{bad json}\n' }, { events: FINAL.slice(0, 3) }, { events: commentary }, { events: partial }]) {
    const f = fixture(options);
    await assert.rejects(run(f.adapter()), code('PROTOCOL', true));
    assert.equal(f.turns().length, 1);
  }
});

test('turn.failed e exit não zero não aceitam mensagem final; erros sanitizados', async () => {
  const fail = [...FINAL.slice(0, 3), { type: 'turn.failed', error: { message: 'fixture-secret' } }];
  for (const options of [{ events: fail }, { exitCode: 1 }, { exitSignal: 'SIGKILL', exitCode: null }]) {
    const f = fixture(options);
    await assert.rejects(run(f.adapter()), code('PROTOCOL', true));
  }
});

test('429, login pós-envio, saída enorme, ferramenta inesperada e credencial em resposta', async () => {
  const tool = [...FINAL.slice(0, 2), { type: 'item.started', item: { id: 't', type: 'command_execution', command: 'echo fixture' } }];
  const leak = [...FINAL.slice(0, 2), { type: 'item.completed', item: { id: 'f', type: 'agent_message', text: 'access_token: fixture-secret-value' } }, FINAL[3]];
  for (const [options, kind] of [[{ stderrLimit: true }, 'LIMIT'], [{ stderrAuth: true }, 'LOGIN_REQUIRED'],
    [{ large: true }, 'PROTOCOL'], [{ events: tool }, 'UNSUPPORTED'], [{ events: leak }, 'PROTOCOL']]) {
    const f = fixture(options);
    await assert.rejects(run(f.adapter()), code(kind, true));
    assert.equal(f.turns().length, 1);
  }
});

test('cancelamento pré-envio não inicia; pós-envio não reenvia', async () => {
  let f = fixture(), a = f.adapter();
  const cancelled = new AbortController(); cancelled.abort();
  await assert.rejects(a.run({ taskId: 't', text: 'abc', signal: cancelled.signal }), code('CANCELLED', false));
  assert.equal(f.calls.length, 0);
  const controller = new AbortController();
  f = fixture({ hang: true, onTurn: () => controller.abort() }); a = f.adapter();
  await assert.rejects(a.run({ taskId: 't', text: 'abc', signal: controller.signal }), code('CANCELLED', true));
  assert.equal(f.turns().length, 1);
  assert.equal(f.killed[0].pid, f.turns()[0].child.pid);
});

test('timeout, SIGKILL e busy; close cancela apenas a própria execução', async () => {
  const f = fixture({ hang: true, modelMs: 25, ignoreTerm: true });
  const a = f.adapter();
  const pending = run(a);
  await assert.rejects(run(a), code('BUSY', false));
  await assert.rejects(pending, code('TIMEOUT', true));
  assert.deepEqual(f.killed.map(k => k.sig), ['SIGTERM', 'SIGKILL']);
  const f2 = fixture({ hang: true }), b = f2.adapter(), p = run(b);
  while (!f2.turns().length) await new Promise(r => setImmediate(r));
  const expect = assert.rejects(p, code('CANCELLED', true));
  await b.close(); await expect;
  assert.equal(f2.killed[0].pid, f2.turns()[0].child.pid);
});

test('status handshake/config/account/rateLimits; cache por perfil e sem prompt', async () => {
  const f = fixture(), a = f.adapter();
  const first = await a.status();
  assert.equal(first.autenticado, 'sim');
  assert.equal(first.cota, 'disponivel');
  assert.equal(first.usadoPercentual, 71);
  assert.equal(first.reinicioEm, new Date((stamp + 10000) * 1000).toISOString());
  assert.equal(first.origem, 'app-server');
  assert.equal(first.restrito, true);
  assert.deepEqual(Object.keys(first).sort(), ['autenticado','cota','observadoEm','origem','perfil','reinicioEm','restrito','usadoPercentual'].sort());
  const count = f.calls.length;
  assert.deepEqual(await a.status(), first);
  assert.equal(f.calls.length, count);
  await f.adapter('trabalho').status();
  assert.ok(f.calls.length > count);
  const rpc = f.calls.find(c => c.rpc.length);
  assert.deepEqual(rpc.rpc.map(r => r.method), ['initialize','initialized','config/read','account/read','account/rateLimits/read']);
  assert.deepEqual(rpc.rpc[3].params, { refreshToken: false });
  f.advance(16000);
  const before = f.calls.length;
  await a.status();
  assert.ok(f.calls.length > before);
  assert.equal(f.turns().length, 0);
  assert.ok(!JSON.stringify(first).includes('fixture-private'));
});

test('app-server ausente, método ausente, config insegura ou handshake inválido: cota desconhecida', async () => {
  for (const options of [{ noAppServer: true }, { rateMissing: true }, { unsafeRpc: true }, { missingHandshake: true }, { userConfig: true }]) {
    const f = fixture(options);
    const s = await f.adapter().status();
    assert.equal(s.autenticado, 'sim');
    assert.equal(s.cota, 'desconhecida');
    assert.equal(s.usadoPercentual, undefined);
    assert.equal(s.reinicioEm, undefined);
    assert.equal(f.turns().length, 0);
    if (!options.rateMissing) assert.ok(!f.calls.some(c => c.rpc.some(r => r.method === 'account/rateLimits/read')));
  }
});

test('app-server vivo após resposta: encerra próprio grupo mantendo apenas campos primitivos', async () => {
  const f = fixture({ rpcKeepAlive: true });
  assert.equal((await f.adapter().status()).origem, 'app-server');
  assert.equal(f.killed.length, 1);
  assert.equal(f.killed[0].pid, f.calls.find(c => c.rpc.length).child.pid);
});

test('janelas, reset ambíguo, bucket adicional, dados inválidos e créditos', () => {
  const w = (usedPercent, resetsAt = stamp) => ({ usedPercent, resetsAt, windowDurationMins: 300 });
  const read = bucket => quotaOf({ rateLimits: bucket });
  assert.deepEqual(read({ primary: w(100) }), { cota: 'limite', usadoPercentual: 100, reinicioEm: new Date(stamp * 1000).toISOString() });
  assert.deepEqual(read({ primary: w(10), secondary: w(10, stamp + 1) }), { cota: 'disponivel', usadoPercentual: 10 });
  assert.deepEqual(read({ primary: w(101) }), { cota: 'desconhecida' });
  assert.deepEqual(read({ primary: w(40), secondary: { usedPercent: '3%' } }), { cota: 'desconhecida' });
  assert.deepEqual(read({ rateLimitReachedType: 'workspace_limit', primary: w(5) }), { cota: 'limite' });
  assert.deepEqual(read({ primary: w(100), credits: { hasCredits: true, unlimited: false } }), { cota: 'desconhecida' });
  assert.deepEqual(quotaOf({ rateLimitsByLimitId: { codex: { primary: w(10) }, other: { primary: w(99) } } }), { cota: 'desconhecida' });
  assert.deepEqual(quotaOf({ rateLimits: { primary: w(100) }, rateLimitsByLimitId: { codex: { primary: w(10) } } }), { cota: 'desconhecida' });
  assert.deepEqual(quotaOf({ rateLimits: { primary: w(10) }, rateLimitsByLimitId: { codex: { primary: w(10) } } }), read({ primary: w(10) }));
  assert.deepEqual(quotaOf({ usage: { input_tokens: 50 } }), { cota: 'desconhecida' });
});

test('entradas inválidas e credenciais reconhecíveis não disparam processos', async () => {
  const f = fixture(), a = f.adapter();
  for (const input of [{ taskId: '../t', text: 'ok' }, { taskId: 't', text: 'x'.repeat(3001) },
    { taskId: 't', text: ' ' }, { taskId: 't', text: 'x' + String.fromCharCode(0) + 'y' }, { taskId: 't', text: String.fromCharCode(0xd800) },
    { taskId: 't', text: 'access_token: fixture-secret-value' }, null]) {
    await assert.rejects(a.run(input), code('PROTOCOL', false));
  }
  assert.equal(f.calls.length, 0);
});

test('filesystem: dois CODEX_HOME privados, cwd vazio, symlinks bloqueados', t => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'bridge-codex-test-'));
  t.after(() => fs.rmSync(dir, { recursive: true, force: true }));
  const home = path.join(dir, 'home'), prefix = path.join(dir, 'usr');
  const mkdir = name => fs.mkdirSync(name, { mode: 0o700 });
  mkdir(home); mkdir(prefix); mkdir(path.join(prefix, 'bin'));
  fs.writeFileSync(path.join(prefix, 'bin/codex'), '#!/fixture/not-executed\n', { mode: 0o700 });
  mkdir(path.join(home, '.codex'));
  const systemConfig = path.join(dir, 'system-config');
  mkdir(systemConfig);
  const runtime = (profile, inherited) => buildRuntime(home, prefix, profile, inherited, systemConfig);
  const a = runtime('default');
  const profiles = path.join(home, '.helena-codex/profiles');
  mkdir(path.join(profiles, 'work')); mkdir(path.join(profiles, 'work/.codex'));
  const b = runtime('work');
  const wa = a.workspace(), wb = b.workspace();
  assert.equal(wa.envFor().CODEX_HOME, path.join(home, '.codex'));
  assert.equal(wb.envFor().CODEX_HOME, path.join(profiles, 'work/.codex'));
  assert.notEqual(wa.cwd, wb.cwd);
  assert.equal(fs.readdirSync(wa.cwd).length, 0);
  assert.equal(fs.statSync(wa.cwd).mode & 0o777, 0o700);
  assert.ok(!Object.hasOwn(wa.envFor(), 'OPENAI_API_KEY'));
  assert.ok(!Object.hasOwn(wb.envFor(), 'DBUS_SESSION_BUS_ADDRESS'));
  wa.cleanup(); wb.cleanup();
  mkdir(path.join(profiles, 'bad'));
  fs.symlinkSync(path.join(home, '.codex'), path.join(profiles, 'bad/.codex'));
  assert.throws(() => runtime('bad'), code('UNSUPPORTED', false));
  fs.symlinkSync(path.join(home, '.codex/auth.json'), path.join(profiles, 'work/.codex/auth.json'));
  assert.throws(() => runtime('work'), code('UNSUPPORTED', false));
  assert.throws(() => runtime('default', path.join(profiles, 'work/.codex')), code('UNSUPPORTED', false));
  fs.writeFileSync(path.join(systemConfig, 'requirements.toml'), '# fixture policy');
  assert.throws(() => runtime('default'), code('UNSUPPORTED', false));
});

test('JSONL UTF-8 inválido e limite de linha; uso inválido não inventado', () => {
  const p = new JsonLines(() => {}, { maxLine: 12 });
  assert.throws(() => p.write(Buffer.from('x'.repeat(13))), code('PROTOCOL', false));
  const invalid = new JsonLines(() => {});
  assert.throws(() => invalid.write(Buffer.from([0xc3, 0x28])), code('PROTOCOL', false));
  const parser = new ExecEvents();
  for (const e of FINAL.slice(0, 3)) parser.push(Buffer.from(JSON.stringify(e) + '\n'));
  parser.push(Buffer.from(JSON.stringify({ type: 'turn.completed', usage: { input_tokens: -1, output_tokens: 4 } })));
  parser.finish();
  assert.deepEqual(parser.result(), { text: 'HELENA_CODEX_OK' });
});
