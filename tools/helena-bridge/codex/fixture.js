'use strict';
// Deterministic fake child processes; production never imports this file.
const assert = require('node:assert/strict');
const { EventEmitter } = require('node:events');
const { PassThrough, Writable } = require('node:stream');
const { createAdapter } = require('./adapter');

const ROOT_HELP = 'Usage: codex [OPTIONS] [COMMAND]\n  features\n  login\n  exec\n  app-server\n  -c, --config <key=value>\n';
const EXEC_HELP = 'Usage: codex exec [OPTIONS] [PROMPT]\nUse - to read from stdin\n--skip-git-repo-check\n--ephemeral\n--sandbox <read-only>\n--json\n--ignore-user-config\n';
const FEATURES = ['shell_tool','shell_snapshot','apps','plugins','multi_agent','hooks','view_image','fast_mode'];
const stamp = 1797732000;
// EVENTOS.jsonl supplied with the kit, using only its anonymized fields.
const FINAL = [
  { type: 'thread.started', thread_id: 'exemplo-anonimizado' },
  { type: 'turn.started' },
  { type: 'item.completed', item: { id: 'item_0', type: 'agent_message', text: 'HELENA_CODEX_OK' } },
  { type: 'turn.completed', usage: { input_tokens: 13225, cached_input_tokens: 0, cache_write_input_tokens: 0, output_tokens: 9, reasoning_output_tokens: 0 } }
];

function fixture(options = {}) {
  const calls = [], killed = [], cleaned = [];
  let seq = 0, clock = 1797731000000;
  const cache = new Map();
  function runtimeFactory(profile) {
    return {
      executable: '/fixture/termux/usr/bin/codex',
      fingerprintKey: 'fixture-profile:' + profile,
      hasUserConfig: () => Boolean(options.userConfig),
      workspace() {
        const id = ++seq;
        return {
          cwd: '/fixture/work/' + id + '/cwd',
          envFor: probe => ({ HOME: '/fixture/work/' + id + '/home',
            CODEX_HOME: probe ? '/fixture/work/' + id + '/probe' : '/fixture/profiles/' + profile,
            PATH: '/fixture/termux/usr/bin', LANG: 'C.UTF-8' }),
          cleanup: () => cleaned.push(id)
        };
      }
    };
  }
  function fakeSpawn(exe, args, settings) {
    const child = new EventEmitter();
    child.pid = 1000 + calls.length;
    child.stdout = new PassThrough();
    child.stderr = new PassThrough();
    const call = { exe, args: args.slice(), settings, input: '', rpc: [], child };
    calls.push(call);
    let open = true, rpcBuffer = '';
    const rpcMode = args.includes('app-server') && !args.includes('--help');
    const isTurn = args.includes('exec') && args.includes('--json') && !args.includes('--help');
    function output(value, code = 0, stderr = '', signal = null) {
      if (!open) return;
      if (value) child.stdout.write(value);
      if (stderr) child.stderr.write(stderr);
      open = false;
      child.stdout.end(); child.stderr.end();
      setImmediate(() => child.emit('close', code, signal));
    }
    function respond(id, result, error) {
      setImmediate(() => {
        if (!open) return;
        child.stdout.write(JSON.stringify(error ? { id, error } : { id, result }) + '\n');
      });
    }
    function receive(request) {
      call.rpc.push(request);
      if (request.method === 'initialize') {
        respond(1, options.missingHandshake ? {} : { userAgent: 'fixture-codex' });
      } else if (request.method === 'initialized') {
        // Notification: no reply.
      } else if (request.method === 'config/read') {
        const enabled = Object.fromEntries(FEATURES.map(name => [name, false]));
        respond(request.id, { config: {
          cli_auth_credentials_store: 'file', model_provider: 'openai',
          approval_policy: 'never', sandbox_mode: 'read-only', web_search: 'disabled',
          mcp_servers: options.unsafeRpc ? { external: {} } : {}, plugins: {}, features: enabled
        } });
      } else if (request.method === 'account/read') {
        respond(request.id, { account: { type: options.badAccount ? 'apiKey' : 'chatgpt', email: 'fixture-private@example.invalid', planType: 'fixture' } });
      } else if (request.method === 'account/rateLimits/read') {
        if (options.rateMissing) respond(request.id, null, { code: -32601, message: 'Method not found' });
        else if (!options.rateHang) respond(request.id, options.quota ?? {
          rateLimits: { limitId: 'codex', primary: { usedPercent: 18, windowDurationMins: 300, resetsAt: stamp },
            secondary: { usedPercent: 71, windowDurationMins: 10080, resetsAt: stamp + 10000 } }
        });
      } else assert.fail('RPC inesperado: ' + request.method);
    }
    child.stdin = new Writable({
      write(chunk, _encoding, done) {
        const str = chunk.toString('utf8');
        call.input += str;
        if (rpcMode) {
          rpcBuffer += str;
          let pos;
          while ((pos = rpcBuffer.indexOf('\n')) >= 0) {
            const msg = JSON.parse(rpcBuffer.slice(0, pos));
            rpcBuffer = rpcBuffer.slice(pos + 1);
            receive(msg);
          }
        }
        done();
      }
    });
    child.stdin.on('finish', () => {
      setImmediate(() => {
        if (!open) return;
        if (rpcMode) { if (!options.rpcKeepAlive) output(''); return; }
        if (args.length === 1 && args[0] === '--help') return output(ROOT_HELP);
        if (args.includes('exec') && args.includes('--help')) return output(options.noEphemeral ? EXEC_HELP.replace('--ephemeral\n', '') : EXEC_HELP);
        if (args.includes('login') && args.includes('--help')) return output('Usage: codex login\n  status\n');
        if (args.includes('app-server') && args.includes('--help')) return output(options.noAppServer ? 'Usage: app-server' : 'Usage: app-server --listen stdio://');
        if (args.includes('features') && args.includes('list')) {
          const configured = args.some(a => a === 'features.shell_tool=false');
          const selected = !settings.env.CODEX_HOME.endsWith('/probe');
          return output(FEATURES.map(name => name + ' stable ' +
            ((options.unsafeSelected && selected && name === 'shell_tool') || (options.unsafeFeature && configured && name === 'shell_tool') || !configured)).join('\n'));
        }
        if (args.includes('login') && args.includes('status')) {
          const probe = settings.env.CODEX_HOME.endsWith('/probe');
          const selectedProfile = settings.env.CODEX_HOME.split('/').at(-1);
          if ((probe && !options.fallback) || options.notLoggedIn?.includes(selectedProfile)) return output('', 1, 'Not logged in');
          return output('', 0, options.apiKey ? 'Logged in using an API key' : 'Logged in using ChatGPT');
        }
        if (isTurn) {
          if (options.hang) { options.onTurn?.(call); return; }
          options.onTurn?.(call);
          if (options.stderrLimit) return output('', 1, 'You have hit your usage limit');
          if (options.stderrAuth) return output('', 1, '401 Unauthorized fixture-secret');
          if (options.large) { child.stdout.write(Buffer.alloc(5 * 1024 * 1024, 65)); return; }
          const records = options.events ?? FINAL;
          const bytes = Buffer.from(options.raw ?? records.map(x => JSON.stringify(x)).join('\n') + '\n');
          if (options.fragment) {
            for (const byte of bytes) { if (!open) break; child.stdout.write(Buffer.from([byte])); }
            return output('', options.exitCode ?? 0, options.stderr ?? '', options.exitSignal ?? null);
          }
          return output(bytes, options.exitCode ?? 0, options.stderr ?? '', options.exitSignal ?? null);
        }
        assert.fail('processo inesperado: ' + args.join(' '));
      });
    });
    child.kill = sig => {
      killed.push({ pid: child.pid, sig });
      if (options.ignoreTerm && sig === 'SIGTERM') return true;
      setImmediate(() => output('', null, '', sig));
      return true;
    };
    return child;
  }
  const deps = { runtimeFactory, cache, now: () => clock,
    time: { probe: options.probeMs ?? 500, model: options.modelMs ?? 500, status: 3000, run: 3000 },
    processDeps: { spawn: fakeSpawn, kill: (child, sig) => child.kill(sig), killGraceMs: 15 }
  };
  return { calls, killed, cleaned, advance: ms => { clock += ms; },
    adapter: (profile = 'default', project = 'aurora') => createAdapter({ profile, project }, deps),
    turns: () => calls.filter(c => c.args.includes('exec') && c.args.includes('--json') && !c.args.includes('--help')) };
}

module.exports = { fixture, FINAL, stamp };
