'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { failure } = require('./errors');

const TERMUX = '/data/data/com.termux/files';
const ID = /^[A-Za-z0-9_-]{1,48}$/;
const TASK = /^[A-Za-z0-9_-]{1,64}$/;
function validId(value) { return typeof value === 'string' && ID.test(value); }
function validTask(value) { return typeof value === 'string' && TASK.test(value); }
function inside(root, file) { const rel = path.relative(root, file); return rel !== '' && !rel.startsWith('..' + path.sep) && rel !== '..' && !path.isAbsolute(rel); }
function exists(file) {
  try { fs.lstatSync(file); return true; } catch (error) { if (error?.code === 'ENOENT') return false; throw error; }
}
function privateDir(file, { create = false, strict = true } = {}) {
  if (create) { try { fs.mkdirSync(file, { mode: 0o700 }); } catch (e) { if (e?.code !== 'EEXIST') throw e; } }
  const st = fs.lstatSync(file);
  if (!st.isDirectory() || st.isSymbolicLink() || (typeof process.getuid === 'function' && st.uid !== process.getuid()) ||
      (strict ? (st.mode & 0o077) !== 0 : (st.mode & 0o022) !== 0)) throw failure('UNSUPPORTED');
  return fs.realpathSync(file);
}
function checkPrivatePath(root, target, strict = false) {
  if (!inside(root, target)) throw failure('UNSUPPORTED');
  let current = root;
  for (const component of path.relative(root, target).split(path.sep)) {
    current = path.join(current, component);
    privateDir(current, { strict });
  }
  const canonical = fs.realpathSync(target);
  if (canonical !== target) throw failure('UNSUPPORTED');
  return canonical;
}
function secureExecutable(prefix) {
  const entry = path.join(prefix, 'bin/codex');
  let file;
  try { file = fs.realpathSync(entry); } catch (error) {
    if (error?.code === 'ENOENT') throw failure('NOT_INSTALLED');
    throw failure('UNSUPPORTED');
  }
  if (!inside(prefix, file)) throw failure('UNSUPPORTED');
  const st = fs.statSync(file);
  if (!st.isFile() || (st.mode & 0o022) || !(st.mode & 0o111) ||
      (typeof process.getuid === 'function' && st.uid !== process.getuid())) throw failure('UNSUPPORTED');
  // Both the package entry and canonical file must remain in the private Termux prefix.
  for (let dir = path.dirname(file); dir !== prefix; dir = path.dirname(dir)) {
    if (!inside(prefix, dir)) throw failure('UNSUPPORTED');
    const parent = fs.statSync(dir);
    if (!parent.isDirectory() || (parent.mode & 0o022) ||
        (typeof process.getuid === 'function' && parent.uid !== process.getuid())) throw failure('UNSUPPORTED');
  }
  fs.accessSync(file, fs.constants.X_OK);
  return { executable: entry, fingerprint: [file, st.dev, st.ino, st.size, st.mtimeMs].join(':') };
}

const TERMUX_USR = '/data/data/com.termux/files/usr';
const TERMUX_USR_ALIAS = '/data/user/0/com.termux/files/usr';
// 0.8.5: libtermux-exec validada (R2). Prefixo Termux desconhecido falha alto,
// nunca degrada em silencio para o EACCES original; lib ausente/invalida = UNSUPPORTED.
function termuxExecEnv(prefix) {
  if (prefix !== TERMUX_USR && prefix !== TERMUX_USR_ALIAS) {
    if (typeof prefix === 'string' && prefix.includes('com.termux')) throw failure('UNSUPPORTED');
    return {};
  }
  const lib = path.join(TERMUX_USR, 'lib/libtermux-exec.so');
  let st;
  try { st = fs.lstatSync(lib); } catch { throw failure('UNSUPPORTED'); }
  let canonical;
  try { canonical = fs.realpathSync(lib); } catch { throw failure('UNSUPPORTED'); }
  if (canonical !== lib || !st.isFile() || st.isSymbolicLink() ||
      (typeof process.getuid === 'function' && st.uid !== process.getuid()) || (st.mode & 0o022)) throw failure('UNSUPPORTED');
  privateDir(path.dirname(lib), { strict: false });
  return { LD_PRELOAD: lib };
}
function createTermuxRuntime(profile, captured = { HOME: process.env.HOME, CODEX_HOME: process.env.CODEX_HOME }) {
  // Never trust PATH, HOME or an executable selected in the MCP request.
  let home, prefix;
  try {
    home = fs.realpathSync(path.join(TERMUX, 'home'));
    prefix = fs.realpathSync(path.join(TERMUX, 'usr'));
    if (!captured.HOME || fs.realpathSync(captured.HOME) !== home || !inside(prefix, fs.realpathSync(process.execPath))) throw failure('UNSUPPORTED');
  } catch (e) { throw failure(e?.code === 'ENOENT' ? 'NOT_INSTALLED' : 'UNSUPPORTED'); }
  return buildRuntime(home, prefix, profile, captured.CODEX_HOME);
}

// Internal filesystem seam for fixtures; no caller-selected paths in index.js.
function buildRuntime(home, prefix, profile, inheritedCodexHome, systemConfigDir = '/etc/codex') {
  if (!validId(profile)) throw failure('PROTOCOL');
  const { executable, fingerprint } = secureExecutable(prefix);
  const root = privateDir(path.join(home, '.helena-codex'), { create: true });
  const profiles = privateDir(path.join(root, 'profiles'), { create: true });
  const work = privateDir(path.join(root, 'work'), { create: true });
  let codexHome;
  if (profile === 'default') {
    // Preserve the parent's selected auth store without reading or copying credentials.
    const requested = inheritedCodexHome === undefined ? path.join(home, '.codex') : inheritedCodexHome;
    if (typeof requested !== 'string' || !path.isAbsolute(requested)) throw failure('UNSUPPORTED');
    // Resolve the Android /data/user/0 alias without allowing an arbitrary symlink in the auth path.
    let desired = path.normalize(requested);
    const aliases = [path.join(TERMUX, 'home'), '/data/user/0/com.termux/files/home'];
    for (const alias of aliases) if (inside(alias, desired)) { desired = path.join(home, path.relative(alias, desired)); break; }
    if (!inside(home, desired) || desired === root || inside(root, desired)) throw failure('UNSUPPORTED');
    if (!exists(desired)) throw failure('LOGIN_REQUIRED');
    codexHome = checkPrivatePath(home, desired, false);
  } else {
    const profileDir = path.join(profiles, profile);
    if (!exists(profileDir)) throw failure('LOGIN_REQUIRED');
    privateDir(profileDir);
    const desired = path.join(profileDir, '.codex');
    if (!exists(desired)) throw failure('LOGIN_REQUIRED');
    codexHome = checkPrivatePath(profiles, desired, true);
    // Check link metadata only, never read auth.json. Prevent a manually linked
    // profile credential from aliasing the default or another profile's file.
    const credentialPath = path.join(codexHome, 'auth.json');
    if (exists(credentialPath)) {
      const st = fs.lstatSync(credentialPath);
      if (!st.isFile() || st.isSymbolicLink() || st.nlink !== 1 || (st.mode & 0o077) ||
          (typeof process.getuid === 'function' && st.uid !== process.getuid())) throw failure('UNSUPPORTED');
    }
  }
  // No project or managed/user instruction discovery. Refuse uncertain policy layers;
  // never modify or bypass a policy owned by someone else.
  for (let dir = work; ; dir = path.dirname(dir)) {
    for (const marker of ['.git', 'AGENTS.md', 'AGENTS.override.md']) {
      if (exists(path.join(dir, marker))) throw failure('UNSUPPORTED');
    }
    if (dir === path.dirname(dir)) break;
  }
  for (const file of [
    path.join(codexHome, 'AGENTS.md'), path.join(codexHome, 'AGENTS.override.md'),
    path.join(codexHome, 'requirements.toml'),
    path.join(systemConfigDir, 'config.toml'), path.join(systemConfigDir, 'requirements.toml'),
    path.join(prefix, 'etc/codex/config.toml'), path.join(prefix, 'etc/codex/requirements.toml')
  ]) if (exists(file)) throw failure('UNSUPPORTED');

  const fingerprintKey = [fingerprint, codexHome].join('\0');
  return {
    executable, fingerprintKey,
    hasUserConfig: () => exists(path.join(codexHome, 'config.toml')) || exists(path.join(codexHome, 'hooks.json')),
    workspace() {
      const temp = fs.mkdtempSync(path.join(work, 'session-'));
      fs.chmodSync(temp, 0o700);
      const cwd = privateDir(path.join(temp, 'cwd'), { create: true });
      const isolatedHome = privateDir(path.join(temp, 'home'), { create: true });
      const probeHome = privateDir(path.join(temp, 'probe'), { create: true });
      const tmp = privateDir(path.join(temp, 'tmp'), { create: true });
      const config = privateDir(path.join(isolatedHome, '.config'), { create: true });
      const cache = privateDir(path.join(isolatedHome, '.cache'), { create: true });
      const data = privateDir(path.join(isolatedHome, '.local'), { create: true });
      function envFor(probe = false) {
        // An allowlist, NOT a copy of process.env. No API keys, tokens, proxies,
        // provider endpoints, NODE_OPTIONS, BASH_ENV or DBus/keyring. The single
        // exception is the validated Termux libtermux-exec preload above (R2).
        return {
          ...termuxExecEnv(prefix),
          HOME: isolatedHome, CODEX_HOME: probe ? probeHome : codexHome,
          PREFIX: prefix, PATH: path.join(prefix, 'bin'), SHELL: path.join(prefix, 'bin/sh'),
          TMPDIR: tmp, XDG_CONFIG_HOME: config, XDG_CACHE_HOME: cache, XDG_DATA_HOME: data,
          LANG: 'C.UTF-8', LC_ALL: 'C.UTF-8', TERM: 'dumb', NO_COLOR: '1',
          SSL_CERT_FILE: path.join(prefix, 'etc/tls/cert.pem')
        };
      }
      return { cwd, envFor, cleanup() { fs.rmSync(temp, { recursive: true, force: true }); } };
    }
  };
}

module.exports = { createTermuxRuntime, buildRuntime, validId, validTask, termuxExecEnv };
