'use strict'
// 0.8.4.1 · Serviço local por perfil do Codex. Um processo por perfil atende vários projetos, cada um no próprio endereço
// /p/<projeto>/mcp, com token derivado só daquele projeto, fila, sessões, recibos e destino próprios (projeto-instância).
// Nada passa de um projeto a outro: o token de A não abre B, a tarefa de A não é consultável em B, e cada projeto tem
// uma pasta privada de recibos. O perfil (conta do Codex) é um só por processo: não há troca de conta aqui.
// Rotas fora do MCP:
//  - POST /ola       → o serviço prova que conhece a chave do perfil (HMAC do desafio do app) antes do app enviar qualquer token.
//  - POST /parear/1,2 → só com janela aberta pelo dono no Termux (control.js perfil parear): código de uso único, 5 minutos,
//    3 tentativas. Entrega a chave do perfil cifrada (AES-256-GCM) com chave derivada do código; o código nunca trafega.
const http = require('node:http')
const crypto = require('node:crypto')
const bridge = require('./server')
const {store, valid, pairingCode, normalizeCode} = require('./private')
const host = '127.0.0.1'
const MaxProjects = 64
const PairWindow = 5 * 60000

function service(ps, mode, options={}) {
  const instance = options.instance ?? crypto.randomBytes(12).toString('hex')
  const home = options.home
  const projects = new Map()
  let port = 0
  let pairing = null

  function project(id) {
    let p = projects.get(id)
    if (p) return p
    if (projects.size >= MaxProjects) return null
    const receipts = store(id, ps.profile, home)
    // Recibos, reservas e consulta por projeto; cota e vagas de execução continuam do perfil.
    const scoped = mode ? {...mode, store: receipts} : undefined
    p = bridge(id, mode ? mode.run : null, options.timeout ?? 90000, options.retention ?? 600000,
      {mode: scoped, instance, token: ps.projectToken(id), path: '/p/' + id + '/mcp'})
    projects.set(id, p)
    return p
  }
  function send(res, status, data) {
    const body = data ? JSON.stringify(data) : ''
    res.writeHead(status, {'Content-Type': 'application/json', 'Cache-Control': 'no-store', 'Content-Length': Buffer.byteLength(body)})
    res.end(body)
  }
  function body(req, res, then) {
    let size = 0
    const chunks = []
    req.on('error', () => res.destroy())
    req.on('data', c => { if ((size += c.length) <= 2048) chunks.push(c); else if (!res.writableEnded) send(res, 413) })
    req.on('end', () => {
      if (res.writableEnded || res.destroyed) return
      let msg
      try { msg = JSON.parse(new TextDecoder('utf8', {fatal: true}).decode(Buffer.concat(chunks))) } catch { return send(res, 400) }
      if (!msg || typeof msg !== 'object' || Array.isArray(msg)) return send(res, 400)
      then(msg)
    })
  }
  const hex = (s, n) => typeof s === 'string' && new RegExp('^[a-f0-9]{' + n + '}$').test(s)
  function pairKey(cn, sn) {
    return crypto.createHmac('sha256', pairing.code).update('helena-parear-v1|' + ps.profile + '|' + instance + '|' + cn + '|' + sn).digest()
  }
  const mac = (key, label) => crypto.createHmac('sha256', key).update(label).digest('hex')
  function equal(a, b) {
    const x = Buffer.from(String(a)), y = Buffer.from(String(b))
    return x.length === y.length && crypto.timingSafeEqual(x, y)
  }

  function handle(req, res) {
    const h = req.headers
    const authority = host + ':' + req.socket.localPort
    if (req.socket.remoteAddress !== host || h.host !== authority ||
        ['host', 'authorization', 'origin'].some(k => req.headersDistinct[k]?.length > 1) ||
        (h.origin !== undefined && h.origin !== 'http://' + authority)) return send(res, 403)
    const m = /^\/p\/([\w-]{1,48})\/mcp$/.exec(req.url)
    if (m) {
      // Autentica antes de criar qualquer contexto: porta aberta não cria projeto.
      const expected = Buffer.from('Bearer ' + ps.projectToken(m[1]))
      const auth = Buffer.from(h.authorization || '')
      if (auth.length !== expected.length || !crypto.timingSafeEqual(auth, expected)) return send(res, 401)
      const p = project(m[1])
      if (!p) return send(res, 429)
      return p.handle(req, res)
    }
    if (req.method !== 'POST') return send(res, 404)
    if (!/^application\/json(;|$)/i.test(h['content-type'] || '')) return send(res, 415)
    if (req.url === '/ola') return body(req, res, msg => {
      if (msg.perfil !== ps.profile || !valid(msg.projeto) || !hex(msg.c, 32)) return send(res, 400)
      send(res, 200, {v: 1, perfil: ps.profile, projeto: msg.projeto, instancia: instance, destino: msg.projeto + '-' + instance,
        mac: ps.hello(msg.projeto, msg.c, instance)})
    })
    if (req.url === '/parear/1') return body(req, res, msg => {
      if (!pairing || pairing.until <= Date.now()) { pairing = null; return send(res, 409) }
      if (msg.perfil !== ps.profile || !hex(msg.cn, 32)) return send(res, 400)
      if (pairing.offers.size >= 4) return send(res, 429)
      const sn = crypto.randomBytes(16).toString('hex')
      pairing.offers.set(msg.cn, sn)
      send(res, 200, {v: 1, perfil: ps.profile, instancia: instance, sn})
    })
    if (req.url === '/parear/2') return body(req, res, msg => {
      if (!pairing || pairing.until <= Date.now()) { pairing = null; return send(res, 409) }
      if (msg.perfil !== ps.profile || !hex(msg.cn, 32) || !hex(msg.sn, 32) || !hex(msg.prova, 64)) return send(res, 400)
      if (pairing.offers.get(msg.cn) !== msg.sn) return send(res, 400)
      const k = pairKey(msg.cn, msg.sn)
      if (!equal(mac(k, 'cliente'), msg.prova)) {
        if (++pairing.tries >= 3) pairing = null
        return send(res, 401)
      }
      pairing = null
      const iv = crypto.randomBytes(12)
      const cipher = crypto.createCipheriv('aes-256-gcm', crypto.createHmac('sha256', k).update('chave').digest(), iv)
      cipher.setAAD(Buffer.from('helena-parear-v1|' + ps.profile + '|' + instance))
      const ct = Buffer.concat([cipher.update(Buffer.from(ps.master(), 'hex')), cipher.final(), cipher.getAuthTag()])
      send(res, 200, {v: 1, perfil: ps.profile, instancia: instance, iv: iv.toString('base64'), ct: ct.toString('base64'), prova: mac(k, 'servidor')})
    })
    send(res, 404)
  }

  const server = http.createServer({requestTimeout: 15000, headersTimeout: 10000}, handle)
  server.maxConnections = 64
  server.setTimeout(15000)
  function bind(candidate) {
    return new Promise((resolve, reject) => {
      const fail = e => { server.off('listening', ok); reject(e) }
      const ok = () => { server.off('error', fail); resolve(server.address().port) }
      server.once('error', fail)
      server.once('listening', ok)
      server.listen(candidate, host)
    })
  }
  return {
    instance, handle,
    projects: () => [...projects.keys()],
    /** Tenta as portas derivadas da chave; só se todas estiverem ocupadas usa uma porta livre qualquer (o app pede o endereço). */
    async listen(candidates = []) {
      for (const c of candidates) {
        try { return port = await bind(c) } catch (e) { if (e.code !== 'EADDRINUSE' && e.code !== 'EACCES') throw e }
      }
      return port = await bind(0)
    },
    /** Abre a janela de pareamento (dono no Termux). Devolve PORTA-XXXXX-XXXXX para digitar no app. */
    pair() {
      const code = pairingCode()
      pairing = {code: Buffer.from(normalizeCode(code)), until: Date.now() + PairWindow, tries: 0, offers: new Map()}
      return port + '-' + code.slice(0, 5) + '-' + code.slice(5)
    },
    close() {
      pairing = null
      for (const p of projects.values()) p.stop()
      server.close()
      server.closeAllConnections()
    }
  }
}
module.exports = service
