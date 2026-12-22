#!/usr/bin/env node
// laCreme 0.7.9 · CLI pareada (Termux ou PC com `adb forward`). Sem dependências: só Node 18+.
//
// O canal é local (127.0.0.1) e só existe enquanto você deixa "CLI pareada" ligada em Workspace → Integrações.
// A CLI lista, propõe e consulta. Não há shell e não há execução direta: toda proposta espera a sua aprovação no app.
//
// Uso:
//   node lacreme-cli.js parear [--nome "meu PC"]      código digitado sem eco (ou lido da entrada padrão)
//   node lacreme-cli.js ajuda | agentes | ferramentas
//   node lacreme-cli.js propor fluxo.ID ["nota"]
//   node lacreme-cli.js status ID                       8+ caracteres da proposta ou execução
//   node lacreme-cli.js esquecer                        apaga o token local
// Opções: --porta N (padrão 47821) · --config ARQUIVO · --json
//
// O token fica em ~/.config/lacreme/cli.json com permissão 600. Ele nunca vai para argumentos nem variáveis de ambiente,
// então não aparece no histórico do shell nem em `ps`.
'use strict';
const http = require('node:http');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');

const DEFAULT_PORT = 47821;
const TIMEOUT_MS = 10_000;

function parseArgs(argv) {
  const opts = { porta: DEFAULT_PORT, config: null, json: false, nome: null };
  const rest = [];
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--porta') opts.porta = Number(argv[++i]);
    else if (a === '--config') opts.config = argv[++i];
    else if (a === '--nome') opts.nome = argv[++i];
    else if (a === '--json') opts.json = true;
    else rest.push(a);
  }
  if (!Number.isInteger(opts.porta) || opts.porta < 1024 || opts.porta > 65535) throw usage('Porta inválida (1024–65535).');
  opts.config = opts.config || path.join(process.env.XDG_CONFIG_HOME || path.join(os.homedir(), '.config'), 'lacreme', 'cli.json');
  return { opts, rest };
}

function usage(msg) { const e = new Error(msg); e.exit = 2; return e; }

function readConfig(file) {
  try { return JSON.parse(fs.readFileSync(file, 'utf8')); } catch { return null; }
}

function writeConfig(file, data) {
  fs.mkdirSync(path.dirname(file), { recursive: true, mode: 0o700 });
  const tmp = file + '.tmp';
  fs.writeFileSync(tmp, JSON.stringify(data, null, 2), { mode: 0o600 });
  fs.chmodSync(tmp, 0o600);
  fs.renameSync(tmp, file);
}

/** Lê o código sem eco no terminal; fora de um terminal, lê a primeira linha da entrada padrão. */
function readCode() {
  return new Promise((resolve, reject) => {
    const stdin = process.stdin;
    if (!stdin.isTTY) {
      let buf = '';
      stdin.setEncoding('utf8');
      stdin.on('data', d => { buf += d; if (buf.length > 200) stdin.destroy(); });
      stdin.on('end', () => resolve(buf.split(/\r?\n/)[0].trim()));
      stdin.on('error', reject);
      return;
    }
    process.stderr.write('Código mostrado no app (não aparece enquanto você digita): ');
    let buf = '';
    stdin.setRawMode(true);
    stdin.resume();
    stdin.setEncoding('utf8');
    const onData = ch => {
      for (const c of ch) {
        if (c === '\r' || c === '\n') { done(); return; }
        if (c === '\u0003') { done(); reject(usage('Cancelado.')); return; }
        if (c === '\u007f' || c === '\b') buf = buf.slice(0, -1);
        else if (buf.length < 20) buf += c;
      }
    };
    const done = () => { stdin.setRawMode(false); stdin.pause(); stdin.off('data', onData); process.stderr.write('\n'); resolve(buf.trim()); };
    stdin.on('data', onData);
  });
}

function request(port, method, route, token, body) {
  return new Promise((resolve, reject) => {
    const payload = body === undefined ? null : Buffer.from(JSON.stringify(body), 'utf8');
    const headers = { Accept: 'application/json', Host: `127.0.0.1:${port}`, 'User-Agent': 'lacreme-cli/0.7.9' };
    if (payload) { headers['Content-Type'] = 'application/json'; headers['Content-Length'] = payload.length; }
    if (token) headers.Authorization = `Bearer ${token}`;
    const req = http.request({ host: '127.0.0.1', port, method, path: route, headers, timeout: TIMEOUT_MS }, res => {
      const chunks = [];
      let size = 0;
      res.on('data', c => { size += c.length; if (size > 1024 * 1024) req.destroy(new Error('Resposta grande demais.')); else chunks.push(c); });
      res.on('end', () => {
        const text = Buffer.concat(chunks).toString('utf8');
        let json = null;
        try { json = JSON.parse(text); } catch { /* resposta não JSON */ }
        resolve({ status: res.statusCode, json, text });
      });
    });
    req.on('timeout', () => req.destroy(new Error('O app não respondeu em 10 s.')));
    req.on('error', e => {
      if (e.code === 'ECONNREFUSED') reject(Object.assign(new Error(
        `Nada escutando em 127.0.0.1:${port}. Ligue "CLI pareada" em Workspace → Integrações (ela desliga sozinha após 15 min sem uso).`), { exit: 4 }));
      else reject(Object.assign(e, { exit: 4 }));
    });
    if (payload) req.write(payload);
    req.end();
  });
}

function fail(res) {
  const msg = res.json && res.json.erro ? res.json.erro : `HTTP ${res.status}`;
  const e = new Error(msg);
  e.exit = res.status === 401 || res.status === 403 || res.status === 410 ? 3 : 1;
  return e;
}

function print(opts, data, human) {
  if (opts.json) process.stdout.write(JSON.stringify(data, null, 2) + '\n');
  else process.stdout.write(human(data).trimEnd() + '\n');
}

const formatters = {
  ajuda: d => `Projeto: ${d.projeto}\n` + d.comandos.map(c => `  ${c}`).join('\n') + `\n${d.limites}`,
  agentes: d => `Executores de ${d.projeto} (pronto = verificado no app):\n` + d.agentes.map(a =>
    `• ${a.nome} · ${a.tipo} · ${a.pronto ? 'pronto' : 'não verificado'}${a.ativo_no_projeto ? ' · ativo aqui' : ' · inativo aqui'}\n` +
    `  destino: ${a.destino}\n  dados: ${a.dados}`).join('\n'),
  ferramentas: d => {
    const tools = d.ferramentas.length ? d.ferramentas.map(t => `• ${t.nome} (${t.servidor} → ${t.destino})` +
      (t.suportada ? ` · ${t.parametros.join(', ') || 'sem entradas'}` : ` · bloqueada: ${t.motivo}`)).join('\n')
      : '  Nenhum servidor MCP ativo neste projeto.';
    const flows = d.fluxos.length ? d.fluxos.map(f => `• ${f.id} · ${f.nome} · ${f.etapas} etapa(s)${f.ativo ? '' : ' · desativado'}`).join('\n')
      : '  Nenhum fluxo salvo.';
    return `Ferramentas MCP em ${d.projeto}:\n${tools}\nFluxos (use: propor ID):\n${flows}`;
  },
  propor: d => `Proposta ${d.id.slice(0, 8)} · ${d.estado}\n${d.mensagem}\nConsulte: status ${d.id.slice(0, 8)}`,
  status: d => {
    const run = d.proposta ? d.execucao : d;
    let out = d.proposta ? `Proposta ${d.proposta.slice(0, 8)} · ${d.estado} · ${d.fluxo}${d.mensagem ? `\n${d.mensagem}` : ''}\n` : '';
    if (run) {
      out += `Execução ${run.execucao.slice(0, 8)} · ${run.nome} · ${run.estado} · ${run.progresso}\n`;
      for (const s of run.etapas) {
        const outs = Object.entries(s.saidas).map(([k, v]) => `${k}=${v}`).join(', ');
        out += `  ${s.n}. ${s.id} · ${s.estado}${outs ? ` · ${outs}` : ''}\n`;
      }
      if (run.aviso) out += `Aviso: ${run.aviso}\n`;
    }
    return out;
  }
};

async function main(argv) {
  const { opts, rest } = parseArgs(argv);
  const [cmd, ...args] = rest;
  if (!cmd || cmd === 'help' || cmd === '--help') {
    process.stdout.write('lacreme parear | ajuda | agentes | ferramentas | propor FLUXO ["nota"] | status ID | esquecer\n' +
      'Opções: --porta N · --config ARQUIVO · --json · --nome "rótulo" (parear)\n');
    return 0;
  }
  if (cmd === 'esquecer') {
    fs.rmSync(opts.config, { force: true });
    process.stdout.write('Token local apagado. Revogue também no app: Integrações → CLI pareada.\n');
    return 0;
  }
  if (cmd === 'parear') {
    if (args.length) throw usage('O código não vai na linha de comando (ficaria no histórico). Rode só: parear');
    const code = await readCode();
    if (!/^[A-Za-z0-9-]{8,9}$/.test(code)) throw usage('Código inválido: use os 8 caracteres mostrados no app (ex.: ABCD-EFGH).');
    const res = await request(opts.porta, 'POST', '/v1/parear', null, { codigo: code, nome: opts.nome || `CLI ${os.hostname()}`.slice(0, 40) });
    if (res.status !== 200) throw fail(res);
    writeConfig(opts.config, { porta: opts.porta, token: res.json.token, pareamento: res.json.pareamento, projeto: res.json.projeto, expira: res.json.expira });
    print(opts, { pareamento: res.json.pareamento, projeto: res.json.projeto, expira: res.json.expira },
      d => `Pareado com o projeto ${d.projeto.titulo}. Válido até ${new Date(d.expira).toLocaleString()}.\nToken guardado em ${opts.config} (permissão 600).`);
    return 0;
  }
  const cfg = readConfig(opts.config);
  if (!cfg || !cfg.token) throw Object.assign(new Error('Pareie primeiro: lacreme parear.'), { exit: 3 });
  const port = argv.includes('--porta') ? opts.porta : (cfg.porta || opts.porta);
  let res;
  switch (cmd) {
    case 'ajuda': case 'agentes': case 'ferramentas':
      if (args.length) throw usage(`Use apenas: ${cmd}`);
      res = await request(port, 'GET', `/v1/${cmd}`, cfg.token);
      break;
    case 'propor': {
      const [alvo, nota] = args;
      if (!alvo || args.length > 2) throw usage('Use: propor fluxo.ID ["nota"]');
      res = await request(port, 'POST', '/v1/propostas', cfg.token, { tipo: 'fluxo', alvo, nota: nota || '' });
      break;
    }
    case 'status': {
      const [id] = args;
      if (!id || args.length > 1 || !/^[0-9a-fA-F-]{8,36}$/.test(id)) throw usage('Use: status ID (8 ou mais caracteres).');
      res = await request(port, 'GET', `/v1/status/${encodeURIComponent(id.toLowerCase())}`, cfg.token);
      break;
    }
    default:
      throw usage(`Comando desconhecido: ${String(cmd).slice(0, 20)}. Use: ajuda`);
  }
  if (res.status !== 200 && res.status !== 202) throw fail(res);
  print(opts, res.json, formatters[cmd]);
  return 0;
}

if (require.main === module) {
  main(process.argv.slice(2)).then(code => { process.exitCode = code; }, e => {
    process.stderr.write(`Erro: ${e.message}\n`);
    process.exitCode = e.exit || 1;
  });
}

module.exports = { main, parseArgs };
