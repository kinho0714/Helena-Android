'use strict';
const { failure, sanitize, classify } = require('./errors');
const { createTermuxRuntime, validId, validTask } = require('./runtime');
const { ExecEvents, credentialLike } = require('./jsonl');
const { runProcess } = require('./process');
const { inspect, verifySelectedFeatures, appServerArgs, loginState } = require('./capabilities');
const { AccountRpc } = require('./quota');

const statusCache = new Map();
const STATUS_TTL = 15000;
const MAX_CACHE = 32;

function validSignal(signal) {
  return signal === undefined || signal instanceof AbortSignal;
}
function statusValue(profile, now, auth = 'desconhecido', quota = { cota: 'desconhecida' }, origin = 'desconhecida', restrito = false) {
  // restrito=true somente quando inspect() confirmou sandbox read-only, features
  // efetivas e parser estrito nesta verificacao. Sem isso, o app recusa envio direto.
  return Object.freeze({ perfil: profile, autenticado: auth, ...quota,
    observadoEm: new Date(now()).toISOString(), origem: origin, restrito: restrito === true });
}
function cacheGet(cache, key, now) {
  const item = cache.get(key);
  if (!item) return undefined;
  const age = now() - item.at;
  if (age < 0 || age >= STATUS_TTL) { cache.delete(key); return undefined; }
  return { ...item.value };
}
function cacheSet(cache, key, value, now) {
  cache.delete(key);
  cache.set(key, { value, at: now() });
  while (cache.size > MAX_CACHE) cache.delete(cache.keys().next().value);
}

// Factory for trusted internal dependency injection. index.js exposes no dependency
// injection to callers; no path, env, model or command comes from request objects.
function createAdapter(options, deps = {}) {
  const { profile, project } = options ?? {};
  if (!validId(profile) || !validId(project)) throw failure('PROTOCOL');
  const now = deps.now ?? Date.now;
  const cache = deps.cache ?? statusCache;
  const inherited = { HOME: process.env.HOME, CODEX_HOME: process.env.CODEX_HOME };
  const runtimeFactory = deps.runtimeFactory ?? (p => createTermuxRuntime(p, inherited));
  const processRunner = deps.processRunner ?? runProcess;
  const time = { probe: 8000, status: 35000, model: 180000, run: 240000, ...deps.time };
  let active = null, closed = false, quarantined = false, lastKey;

  function start(signal, callback) {
    const cancel = new AbortController();
    const combined = signal ? AbortSignal.any([signal, cancel.signal]) : cancel.signal;
    const op = { cancel, promise: null };
    active = op;
    op.promise = Promise.resolve().then(() => callback(combined)).finally(() => {
      if (active === op) active = null;
    });
    return op.promise;
  }

  async function withWorkspace(signal, limit, operation) {
    if (signal.aborted) throw failure('CANCELLED');
    const runtime = runtimeFactory(profile);
    lastKey = runtime.fingerprintKey + '\0' + profile;
    const workspace = runtime.workspace();
    const startTime = performance.now();
    let stuck = false;
    let modelStarted = false;
    const call = async (args, probe = false, extra = {}) => {
      if (signal.aborted) throw failure('CANCELLED', modelStarted);
      const remaining = Math.ceil(limit - (performance.now() - startTime));
      if (remaining <= 0) throw failure('TIMEOUT', modelStarted);
      try {
        const result = await processRunner({
          executable: runtime.executable, cwd: workspace.cwd, env: workspace.envFor(probe),
          args, signal, ...extra,
          timeoutMs: Math.max(1, Math.min(remaining, extra.model ? time.model : time.probe))
        }, deps.processDeps);
        if (extra.model) modelStarted = true;
        return result;
      } catch (error) {
        if (error?.stuck) { stuck = true; quarantined = true; }
        throw sanitize(error, modelStarted);
      }
    };
    try {
      return await operation(runtime, call);
    } finally {
      if (!stuck) {
        // Never remove profile auth. Only the temporary work area belongs to us.
        try { workspace.cleanup(); } catch { /* private orphan area; documented manual cleanup */ }
      }
    }
  }

  async function status(options = {}) {
    const { signal } = options ?? {};
    if (!validSignal(signal) || closed || quarantined || signal?.aborted) return statusValue(profile, now, 'desconhecido', undefined, 'erro');
    // A concurrent status request must not launch another process or interrupt run.
    if (active) return (lastKey && cacheGet(cache, lastKey, now)) || statusValue(profile, now);
    return start(signal, async combined => {
      let auth = 'desconhecido';
      let result;
      try {
        result = await withWorkspace(combined, time.status, async (runtime, call) => {
          const cached = cacheGet(cache, lastKey, now);
          if (cached) return cached;
          const caps = await inspect(call);
          auth = loginState(await call([...caps.args, 'login', 'status']));
          if (auth !== 'sim') return statusValue(profile, now, auth, undefined, 'desconhecida', true);
          const args = await appServerArgs(call, caps, runtime);
          if (!args) return statusValue(profile, now, auth, undefined, 'desconhecida', true);
          const rpc = new AccountRpc(caps.disables);
          const outcome = await call(args, false, {
            onStart: api => rpc.begin(api), onData: data => rpc.push(data), onEnd: () => rpc.finish(),
            maxStdout: 1024 * 1024
          });
          if (!rpc.done || (outcome.code !== 0 && !(outcome.intentional && ['SIGTERM', 'SIGKILL'].includes(outcome.signal)))) throw failure('PROTOCOL');
          return statusValue(profile, now, auth, rpc.value, 'app-server', true);
        });
      } catch (error) {
        if (error?.code === 'LOGIN_REQUIRED') auth = 'nao';
        // Unknown support is not a rate limit. No optional fields fabricated.
        result = statusValue(profile, now, auth, undefined,
          error?.code === 'UNSUPPORTED' ? 'desconhecida' : 'erro');
      }
      if (lastKey && !combined.aborted && !quarantined) cacheSet(cache, lastKey, result, now);
      return { ...result };
    });
  }

  async function run(options = {}) {
    const { taskId, text, signal } = options ?? {};
    if (!validTask(taskId) || typeof text !== 'string' || !text.trim() || text.length > 3000 ||
        text.includes('\0') || !text.isWellFormed() || credentialLike(text) || !validSignal(signal)) throw failure('PROTOCOL');
    if (closed || signal?.aborted) throw failure('CANCELLED');
    if (active || quarantined) throw failure('BUSY');
    return start(signal, async combined => {
      try {
        return await withWorkspace(combined, time.run, async (_runtime, call) => {
          // Never use cached auth or quota as permission to execute a model turn.
          const caps = await inspect(call);
          if (loginState(await call([...caps.args, 'login', 'status'])) !== 'sim') throw failure('LOGIN_REQUIRED');
          await verifySelectedFeatures(call, caps);
          const events = new ExecEvents();
          const result = await call([
            ...caps.execPrefix, '--skip-git-repo-check', '--ephemeral',
            '--sandbox', 'read-only', '--json', '-'
          ], false, {
            model: true, input: text, maxStdout: 4 * 1024 * 1024,
            onData: data => events.push(data), onEnd: () => events.finish()
          });
          if (result.code !== 0 || result.signal) throw failure(classify(result.stderr), true);
          try { return events.result(); } catch (error) { throw sanitize(error, true); }
        });
      } catch (error) { throw sanitize(error); }
      finally { if (lastKey) cache.delete(lastKey); }
    });
  }

  async function close() {
    closed = true;
    const op = active;
    if (op) {
      op.cancel.abort();
      try { await op.promise; } catch { /* error belongs to original operation */ }
    }
  }
  return Object.freeze({ status, run, close });
}

module.exports = { createAdapter };
