'use strict';
const { spawn } = require('node:child_process');
const { failure, sanitize, classify } = require('./errors');

function killOwned(child, signal) {
  // A new POSIX session is created by detached:true. Never target an existing PID,
  // process name, parent group, or another adapter's process.
  if (!Number.isSafeInteger(child.pid) || child.pid <= 1) return;
  try { process.kill(-child.pid, signal); } catch (error) {
    if (error?.code !== 'ESRCH') {
      try { child.kill(signal); } catch { /* close/timeout handles it */ }
    }
  }
}

function runProcess(options, deps = {}) {
  const {
    executable, args, cwd, env, signal, timeoutMs, model = false,
    input, onStart, onData, onEnd, maxStdout = 256 * 1024,
    maxStderr = 64 * 1024
  } = options;
  const spawnChild = deps.spawn ?? spawn;
  const kill = deps.kill ?? killOwned;
  const grace = deps.killGraceMs ?? 750;
  if (signal?.aborted) return Promise.reject(failure('CANCELLED'));
  return new Promise((resolve, reject) => {
    let child, closed = false, settled = false, stopping = false, intentional = false;
    let problem, deadline, escalate, hardStop, endGrace;
    let outSize = 0, errSize = 0;
    const stdout = [], stderr = [];
    function uncertain() { return model && Number.isSafeInteger(child?.pid) && child.pid > 1; }
    function clear() {
      clearTimeout(deadline); clearTimeout(escalate); clearTimeout(hardStop); clearTimeout(endGrace);
      signal?.removeEventListener('abort', abort);
    }
    function complete(error, result) {
      if (settled) return;
      settled = true;
      clear();
      if (error) reject(error); else resolve(result);
    }
    function sendKill(sig) {
      if (closed || settled || !child) return;
      try { kill(child, sig); } catch { /* bounded wait remains */ }
    }
    function stop(reason) {
      if (reason && !problem) problem = sanitize(reason, uncertain());
      if (stopping || closed || settled) return;
      stopping = true;
      try { child.stdin.destroy(); } catch {}
      sendKill('SIGTERM');
      escalate = setTimeout(() => {
        sendKill('SIGKILL');
        hardStop = setTimeout(() => {
          // Do not allow another model call on this adapter if the old child could still exist.
          const err = sanitize(problem ?? failure('TIMEOUT'), uncertain());
          err.stuck = true; // private adapter-only marker
          complete(err);
        }, grace);
      }, grace);
    }
    function abort() { stop(failure('CANCELLED')); }
    const api = {
      send(record) {
        if (stopping || closed || settled || intentional) throw failure('PROTOCOL');
        child.stdin.write(record);
      },
      finish() {
        if (intentional || stopping || closed || settled) return;
        intentional = true;
        child.stdin.end();
        // App server may wait for EOF or leave a transport alive. Stop only our group.
        endGrace = setTimeout(() => stop(), grace);
      }
    };
    try {
      child = spawnChild(executable, args, {
        cwd, env, shell: false, detached: true, stdio: ['pipe', 'pipe', 'pipe'],
        windowsHide: true
      });
    } catch (error) {
      complete(failure(error?.code === 'ENOENT' ? 'NOT_INSTALLED' : 'INTERNAL'));
      return;
    }
    child.on('error', error => {
      const code = error?.code === 'ENOENT' ? 'NOT_INSTALLED' : 'INTERNAL';
      if (!child.pid) complete(failure(code));
      else stop(failure(code));
    });
    // EPIPE can precede a useful nonzero exit diagnostic; let close classify it.
    child.stdin.on('error', () => {});
    child.stdout.on('error', () => stop(failure('PROTOCOL')));
    child.stderr.on('error', () => stop(failure('PROTOCOL')));
    child.stdout.on('data', chunk => {
      if (settled || stopping) return;
      const data = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
      outSize += data.length;
      if (outSize > maxStdout) { stop(failure('PROTOCOL')); return; }
      try {
        if (onData) onData(data, api); else stdout.push(data);
      } catch (e) { stop(sanitize(e)); }
    });
    child.stderr.on('data', chunk => {
      if (settled) return;
      const data = Buffer.isBuffer(chunk) ? chunk : Buffer.from(chunk);
      if (errSize + data.length > maxStderr) {
        const keep = maxStderr - errSize;
        if (keep > 0) stderr.push(data.subarray(0, keep));
        errSize = maxStderr;
        stop(failure('PROTOCOL'));
        return;
      }
      errSize += data.length;
      stderr.push(data);
    });
    child.once('close', (code, exitSignal) => {
      closed = true;
      if (settled) return;
      const diagnostic = Buffer.concat(stderr).toString('utf8');
      if (problem) {
        const kind = problem.code === 'PROTOCOL' ? classify(diagnostic, 'PROTOCOL') : problem.code;
        complete(failure(kind, problem.uncertain || uncertain()));
        return;
      }
      try { if (onEnd && (!stopping || intentional)) onEnd(); }
      catch (e) { complete(failure(classify(diagnostic, sanitize(e).code), uncertain())); return; }
      complete(null, { code, signal: exitSignal, stdout: Buffer.concat(stdout).toString('utf8'),
        stderr: diagnostic, intentional });
    });
    signal?.addEventListener('abort', abort, { once: true });
    deadline = setTimeout(() => stop(failure('TIMEOUT')), timeoutMs);
    if (signal?.aborted) { abort(); return; }
    try {
      if (onStart) onStart(api);
      else child.stdin.end(input ?? '');
    } catch (error) { stop(sanitize(error)); }
  });
}

module.exports = { runProcess };
