// laCreme 0.7.9 · Teste de protocolo do servidor MCP de demonstração (Node) e da CLI sem app. Rode: node tools/test-mcp-demo.js
'use strict';
const assert = require('node:assert/strict');
const http = require('node:http');
const { createServer, wordCount } = require('./mcp-demo-server.js');
const { parseArgs, main } = require('./lacreme-cli.js');

function post(port, body, headers = {}) {
  return new Promise((resolve, reject) => {
    const data = Buffer.from(JSON.stringify(body));
    const req = http.request({ host: '127.0.0.1', port, path: '/mcp', method: 'POST', headers: {
      'Content-Type': 'application/json', Accept: 'application/json, text/event-stream', 'Content-Length': data.length, ...headers } }, res => {
      const chunks = []; res.on('data', c => chunks.push(c));
      res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, text: Buffer.concat(chunks).toString() }));
    });
    req.on('error', reject); req.end(data);
  });
}

(async () => {
  assert.equal(wordCount('A paleta Nebulosa guia a Aurora'), 6);
  assert.equal(wordCount('  '), 0);
  for (const sse of [false, true]) {
    const s = createServer({ sse });
    const port = await s.listen(0);
    const init = await post(port, { jsonrpc: '2.0', id: 1, method: 'initialize', params: { protocolVersion: '2025-11-25', capabilities: {}, clientInfo: { name: 't', version: '1' } } });
    assert.equal(init.status, 200);
    const sid = init.headers['mcp-session-id'];
    assert.ok(sid);
    const h = { 'MCP-Session-Id': sid, 'MCP-Protocol-Version': '2025-11-25' };
    assert.equal((await post(port, { jsonrpc: '2.0', method: 'notifications/initialized' }, h)).status, 202);
    assert.equal((await post(port, { jsonrpc: '2.0', id: 2, method: 'tools/list' })).status, 400, 'sem sessão');
    assert.equal((await post(port, { jsonrpc: '2.0', id: 2, method: 'tools/list' }, { ...h, 'MCP-Session-Id': 'x' })).status, 404, 'sessão desconhecida');
    assert.equal((await post(port, { jsonrpc: '2.0', id: 2, method: 'tools/list' }, { ...h, Origin: 'https://exemplo.invalid' })).status, 403, 'Origin');
    assert.equal((await post(port, { jsonrpc: '2.0', id: 2, method: 'tools/list' }, { ...h, 'MCP-Protocol-Version': '1999-01-01' })).status, 400);
    const list = await post(port, { jsonrpc: '2.0', id: 3, method: 'tools/list' }, h);
    const parse = r => sse ? JSON.parse(r.text.split('\n').filter(l => l.startsWith('data: ')).pop().slice(6)) : JSON.parse(r.text);
    assert.equal(parse(list).result.tools[0].name, 'contar_palavras');
    const call = parse(await post(port, { jsonrpc: '2.0', id: 4, method: 'tools/call', params: { name: 'contar_palavras', arguments: { texto: 'A paleta Nebulosa guia a Aurora' } } }, h));
    assert.equal(call.result.structuredContent.palavras, 6);
    assert.equal(call.result.isError, false);
    const empty = parse(await post(port, { jsonrpc: '2.0', id: 5, method: 'tools/call', params: { name: 'contar_palavras', arguments: { texto: ' ' } } }, h));
    assert.equal(empty.result.isError, true);
    assert.equal(s.stats.calls, 2);
    await s.close();
  }
  // CLI: argumentos, porta inválida, sem pareamento, app desligado.
  assert.equal(parseArgs(['--porta', '47821', 'agentes']).rest[0], 'agentes');
  assert.throws(() => parseArgs(['--porta', '80']), /Porta inválida/);
  const os = require('node:os'); const path = require('node:path'); const fs = require('node:fs');
  const cfg = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'lacreme-')), 'cli.json');
  await assert.rejects(main(['--config', cfg, 'agentes']), e => e.exit === 3);
  await assert.rejects(main(['--config', cfg, 'parear', 'ABCD-EFGH']), e => e.exit === 2);
  fs.writeFileSync(cfg, JSON.stringify({ token: 'lcp_x', porta: 1 }));
  await assert.rejects(main(['--config', cfg, '--porta', '47999', 'agentes']), e => e.exit === 4 && /Nada escutando/.test(e.message));
  fs.rmSync(path.dirname(cfg), { recursive: true, force: true });
  console.log('mcp-demo-server e lacreme-cli: OK (JSON e SSE)');
})().catch(e => { console.error(e); process.exit(1); });
