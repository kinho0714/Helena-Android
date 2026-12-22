#!/usr/bin/env node
// laCreme 0.7.9 · Servidor MCP de demonstração (Streamable HTTP, revisão 2025-11-25). Sem dependências: Node 18+.
//
// Ferramenta: contar_palavras { texto } → { palavras, caracteres }. Fictício, não guarda nada, não chama a rede.
// Escuta SOMENTE em 127.0.0.1 (no celular via Termux, ou no PC com `adb reverse tcp:PORTA tcp:PORTA`).
// O app aceita http:// apenas para 127.0.0.1/localhost; endereços externos continuam exigindo HTTPS com
// validação normal de certificado. Esta demonstração não altera essa regra.
//
// Uso: node mcp-demo-server.js [--porta 47900] [--falha 429|503|erro_ferramenta|malformado] [--sse]
// Endereço para cadastrar no app: http://127.0.0.1:47900/mcp
'use strict';
const http = require('node:http');
const crypto = require('node:crypto');

const VERSIONS = ['2025-11-25', '2025-06-18', '2025-03-26'];
const MAX_BODY = 64 * 1024;

function wordCount(text) { return text.trim().split(/\s+/).filter(Boolean).length; }

const TOOLS = [{
  name: 'contar_palavras', title: 'Contar palavras',
  description: 'Conta palavras e caracteres de um trecho de texto. Demonstração local da laCreme; não guarda nada.',
  inputSchema: { type: 'object', additionalProperties: false, required: ['texto'],
    properties: { texto: { type: 'string', description: 'Trecho a contar', maxLength: 3000 } } },
  outputSchema: { type: 'object', properties: { palavras: { type: 'integer' }, caracteres: { type: 'integer' } } },
  annotations: { readOnlyHint: true, destructiveHint: false, openWorldHint: false }
}];

function createServer({ fault = null, sse = false } = {}) {
  const sessions = new Set();
  const stats = { calls: 0, received: [], cancelled: [] };
  let boundPort = 0;

  const send = (res, status, body, headers = {}) => {
    const data = body == null ? '' : JSON.stringify(body);
    res.writeHead(status, { ...(body == null ? {} : { 'Content-Type': 'application/json' }), 'Content-Length': Buffer.byteLength(data), ...headers });
    res.end(data);
  };
  const rpcError = (id, code, message) => ({ jsonrpc: '2.0', id: id ?? null, error: { code, message } });
  const reply = (res, id, result, headers = {}) => {
    const message = { jsonrpc: '2.0', id, result };
    if (!sse) return send(res, 200, message, headers);
    res.writeHead(200, { 'Content-Type': 'text/event-stream', 'Cache-Control': 'no-cache', ...headers });
    const ev = crypto.randomUUID();
    res.write(`id: ${ev}-0\ndata:\n\n`);
    res.end(`id: ${ev}-1\nevent: message\ndata: ${JSON.stringify(message)}\n\n`);
  };

  const server = http.createServer((req, res) => {
    if (!['127.0.0.1', '::ffff:127.0.0.1'].includes(req.socket.remoteAddress)) return send(res, 403, null);
    const origin = req.headers.origin;
    if (origin && origin !== `http://127.0.0.1:${boundPort}`) return send(res, 403, rpcError(null, -32600, 'Origin recusada'));
    if (req.url.split('?')[0] !== '/mcp') return send(res, 404, { erro: 'Use /mcp' });
    const session = req.headers['mcp-session-id'];
    if (req.method === 'GET') return send(res, 405, null, { Allow: 'POST, DELETE' });
    if (req.method === 'DELETE') { if (session) sessions.delete(session); return send(res, 200, null); }
    if (req.method !== 'POST') return send(res, 405, null);
    const accept = req.headers.accept || '';
    if (!accept.includes('application/json') || !accept.includes('text/event-stream'))
      return send(res, 400, rpcError(null, -32600, 'Accept precisa listar application/json e text/event-stream'));
    const chunks = []; let size = 0;
    req.on('data', c => { size += c.length; if (size > MAX_BODY) req.destroy(); else chunks.push(c); });
    req.on('end', () => {
      if (fault === '429') return send(res, 429, rpcError(null, -32000, 'Limite'), { 'Retry-After': '30' });
      if (fault === '503') return send(res, 503, rpcError(null, -32000, 'Indisponível'), { 'Retry-After': '60' });
      let msg;
      try { msg = JSON.parse(Buffer.concat(chunks).toString('utf8')); } catch { return send(res, 400, rpcError(null, -32700, 'JSON inválido')); }
      const { method } = msg; const id = 'id' in msg ? msg.id : null;
      if (method === 'initialize') {
        const asked = msg.params && msg.params.protocolVersion;
        const sid = crypto.randomUUID();
        sessions.add(sid);
        return reply(res, id, { protocolVersion: VERSIONS.includes(asked) ? asked : VERSIONS[0], capabilities: { tools: {} },
          serverInfo: { name: 'lacreme-demo-contador', title: 'Contador de demonstração', version: '0.7.9' },
          instructions: 'Servidor fictício para a demonstração da laCreme.' }, { 'MCP-Session-Id': sid });
      }
      if (!session) return send(res, 400, rpcError(id, -32600, 'Sessão ausente'));
      if (!sessions.has(session)) return send(res, 404, rpcError(id, -32600, 'Sessão encerrada'));
      if (!VERSIONS.includes(req.headers['mcp-protocol-version'])) return send(res, 400, rpcError(id, -32600, 'MCP-Protocol-Version inválido'));
      if (id === null) {
        if (method === 'notifications/cancelled' && msg.params) stats.cancelled.push(String(msg.params.requestId));
        return send(res, 202, null);
      }
      if (method === 'ping') return reply(res, id, {});
      if (method === 'tools/list') return reply(res, id, { tools: TOOLS });
      if (method === 'tools/call') {
        const p = msg.params || {}; const args = p.arguments || {};
        stats.calls++;
        stats.received.push(JSON.stringify(args));
        if (fault === 'malformado') { res.writeHead(200, { 'Content-Type': 'application/json' }); return res.end('{"jsonrpc":"2.0","id":'); }
        if (p.name !== 'contar_palavras') return send(res, 200, rpcError(id, -32602, 'Ferramenta desconhecida'));
        const texto = typeof args.texto === 'string' ? args.texto : '';
        if (fault === 'erro_ferramenta' || !texto.trim())
          return reply(res, id, { isError: true, content: [{ type: 'text', text: 'Texto vazio: nada a contar.' }] });
        const palavras = wordCount(texto); const caracteres = [...texto].length;
        return reply(res, id, { isError: false, content: [{ type: 'text', text: `Palavras: ${palavras}\nCaracteres: ${caracteres}` }],
          structuredContent: { palavras, caracteres } });
      }
      return send(res, 200, rpcError(id, -32601, 'Método não suportado'));
    });
  });
  return {
    stats,
    listen(port = 47900) {
      return new Promise((resolve, reject) => {
        server.once('error', reject);
        server.listen(port, '127.0.0.1', () => { boundPort = server.address().port; resolve(boundPort); });
      });
    },
    close() { return new Promise(r => server.close(() => r())); }
  };
}

if (require.main === module) {
  const argv = process.argv.slice(2);
  const opt = k => { const i = argv.indexOf(k); return i >= 0 ? argv[i + 1] : undefined; };
  const s = createServer({ fault: opt('--falha') || null, sse: argv.includes('--sse') });
  s.listen(Number(opt('--porta') || 47900)).then(port => {
    process.stdout.write(`Servidor MCP de demonstração em http://127.0.0.1:${port}/mcp (Ctrl+C para parar)\n`);
  }, e => { process.stderr.write(`Erro: ${e.message}\n`); process.exitCode = 1; });
}

module.exports = { createServer, wordCount };
