'use strict';
const { failure, classify } = require('./errors');

// Values are fixed by the adapter, not by the request. TOML overrides are separate argv.
const CONFIG = [
  'cli_auth_credentials_store="file"',
  'model_provider="openai"',
  'approval_policy="never"',
  'sandbox_mode="read-only"',
  'web_search="disabled"',
  'mcp_servers={}',
  'plugins={}',
  'project_doc_max_bytes=0',
  'project_root_markers=[]',
  'skills.bundled.enabled=false',
  'skills.include_instructions=false',
  'feedback.enabled=false',
  'history.persistence="none"',
  'analytics.enabled=false',
  'check_for_update_on_startup=false'
];
const CORE = ['shell_tool', 'shell_snapshot', 'apps', 'plugins', 'multi_agent'];
// Other model tools and features that, if present, are disabled too.
const OPTIONAL = [
  'hooks', 'codex_hooks', 'plugin_hooks', 'browser_use', 'browser_use_external', 'in_app_browser',
  'computer_use', 'code_mode', 'code_mode_host', 'view_image', 'image_generation',
  'skill_mcp_dependency_install', 'memories', 'goals', 'tool_search', 'tool_suggest',
  'apply_patch_freeform', 'unified_exec', 'unified_exec_zsh_fork', 'shell_zsh_fork', 'workspace_dependencies', 'remote_control', 'realtime_conversation',
  'tool_call_mcp_elicitation', 'collaboration_modes', 'fast_mode', 'ultrafast_mode', 'parallel', 'collab'
];
function configArgs(disables = []) {
  return [...CONFIG, ...disables.map(name => 'features.' + name + '=false')]
    .flatMap(entry => ['-c', entry]);
}
function flag(help, name) {
  return new RegExp('(?:^|[\\s,])' + name + '(?=[\\s,=<\\[]|$)', 'm').test(help);
}
function features(text) {
  const found = new Map();
  for (const line of text.split(/\r?\n/)) {
    const hit = /^\s*([a-z][a-z0-9_]*)\s+[^\r\n]*?\s+(true|false)\s*$/.exec(line); // 0.8.5: TRUE maiusculo nao vira false
    if (!hit) continue;
    if (found.has(hit[1])) throw failure('UNSUPPORTED');
    found.set(hit[1], hit[2] === 'true');
  }
  return found;
}
function ok(result, fallback = 'UNSUPPORTED') {
  if (result.code !== 0 || result.signal) throw failure(classify(result.stderr + '\n' + result.stdout, fallback));
  return result.stdout;
}
function loginState(result) {
  if (result.signal) throw failure('UNSUPPORTED');
  const text = result.stdout + '\n' + result.stderr;
  // Never log or return the status string (versions may include identifying data).
  if (result.code === 0 && /\blogged in (?:using|with) ChatGPT\b/i.test(text) &&
      !/not logged in|using (?:an? )?API key/i.test(text)) return 'sim';
  if (result.code === 1 && /\bnot logged in\b/i.test(text) && !/logged in using ChatGPT/i.test(text)) return 'nao';
  throw failure(classify(text, 'UNSUPPORTED'));
}

function validFlags(names,text) {
  const values=features(text);
  const stage=(key,kind)=>text.split(/\r?\n/).some(line=>line.trim().split(/\s+/).join(' ')===key+' '+kind+' true');
  return names.every(k=>{
    if(values.get(k)===false)return true;
    if(values.get(k)!==true)return false;
    if(k==='unified_exec')return stage(k,'stable') && values.get('shell_tool')===false && values.get('shell_snapshot')===false;
    if(k==='tool_search_always_defer_mcp_tools')return stage(k,'removed') && values.get('tool_search')===false;
    return k==='realtime_conversation' && stage(k,'removed');
  });
}
async function inspect(call) {
  const root = ok(await call(['--help'], true));
  const exec = ok(await call(['exec', '--help'], true));
  const login = ok(await call(['login', '--help'], true));
  if (!flag(root, '--config') || !/\bfeatures\b/.test(root) ||
      !/\bstatus\b/.test(login) ||
      !['--skip-git-repo-check','--ephemeral','--sandbox','--json','--ignore-user-config'].every(f => flag(exec, f) || flag(root, f)) ||
      !/read-only/.test(exec) || !/\bstdin\b/i.test(exec)) throw failure('UNSUPPORTED');

  const listing = ok(await call(['features', 'list'], true));
  const available = features(listing);
  if (!CORE.every(name => available.has(name)) || !['hooks', 'codex_hooks'].some(name => available.has(name))) throw failure('UNSUPPORTED');
  const extra = [...available.keys()].filter(name =>
    /(?:^|_)(?:shell|hook|mcp|plugins?|browser|computer|image|skills?|agents?|memories|goals?|exec_command|apply_patch|tool_search|tool_suggest)(?:_|$)/.test(name));
  const disables = [...new Set([...CORE, ...OPTIONAL.filter(name => available.has(name)), ...extra])];
  // R3: don't pass obsolete switches. Continue verifying effective values.
  const retired = new Set(listing.split(/\r?\n/).map(line =>
    /^\s*([a-z0-9_]+)\s+removed\s+(?:false|true)\s*$/.exec(line)?.[1]).filter(Boolean));
  const args = configArgs(disables.filter(k => (!retired.has(k) || available.get(k) === true) &&
    k !== 'shell_zsh_fork' && k !== 'unified_exec_zsh_fork'));
  const effective = (ok(await call([...args, 'features', 'list'], true)));
  if (!validFlags(disables,effective)) throw failure('UNSUPPORTED');

  const skipAtRoot = flag(root, '--ignore-user-config');
  const execPrefix = skipAtRoot ? [...args, '--ignore-user-config', 'exec'] : [...args, 'exec', '--ignore-user-config'];
  // Negative control: isolated HOME + a completely empty CODEX_HOME; anything
  // except a confirmed logged-out response is a possible implicit fallback.
  if (loginState(await call([...args, 'login', 'status'], true)) !== 'nao') throw failure('UNSUPPORTED');
  return { args, disables, execPrefix, root, skipAtRoot };
}

async function verifySelectedFeatures(call, caps) {
  // features list does not launch a turn. Verify the selected store's effective
  // feature overrides too, so a managed requirement cannot silently re-enable a tool.
  const args = [...caps.args];
  if (caps.skipAtRoot) args.push('--ignore-user-config');
  const effective = (ok(await call([...args, 'features', 'list'])));
  if (!validFlags(caps.disables,effective)) throw failure('UNSUPPORTED');
}

async function appServerArgs(call, caps, runtime) {
  if (!/\bapp-server\b/.test(caps.root)) return null;
  const helpResult = await call(['app-server', '--help'], true);
  if (helpResult.code !== 0 || helpResult.signal) return null;
  const help = helpResult.stdout;
  if (!flag(help, '--listen') || !/stdio/.test(help)) return null;
  let prefix = [...caps.args];
  if (caps.skipAtRoot) prefix.push('--ignore-user-config');
  prefix.push('app-server');
  if (!caps.skipAtRoot && flag(help, '--ignore-user-config')) prefix.push('--ignore-user-config');
  else if (!caps.skipAtRoot && runtime.hasUserConfig()) {
    // The read-only RPC service must not load arbitrary user MCP/hook config at startup.
    return null;
  }
  return [...prefix, '--listen', 'stdio://'];
}

module.exports = { inspect, verifySelectedFeatures, appServerArgs, loginState, configArgs, CORE, validFlags };
