'use strict'
const http = require('node:http')
const fs = require('node:fs')
const crypto = require('node:crypto')
const path = require('node:path')
const versions = ['2025-11-25','2025-06-18','2025-03-26']
const host = '127.0.0.1'

function bridge(project, run, timeout, retention, options={}) {
  if (typeof project !== 'string' || !/^[\w-]{1,48}$/.test(project)) throw Error('Projeto inválido')
  const token = options.token ?? crypto.randomBytes(32).toString('hex')
  const expected = Buffer.from('Bearer '+token)
  const target = project+'-'+(options.instance ?? crypto.randomBytes(12).toString('hex'))
  const jobs = require('./jobs')(target,run,timeout,retention,options.mode)
  const sessions = new Map()
  function drop(sid) {
    sessions.delete(sid)
    jobs.drop(sid)
  }
  function sweep() {
    for (const [sid,s] of sessions) if (s.end <= Date.now()) drop(sid)
    jobs.sweep()
  }
  const timer = setInterval(sweep,5000).unref()
  const route = options.path ?? '/mcp'
  function handle(req,res) {
    const h = req.headers
    const authority = host+':'+req.socket.localPort
    function send(status,data,headers={}) {
      const body = data ? JSON.stringify(data) : ''
      res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store',
        'Content-Length':Buffer.byteLength(body),...headers})
      res.end(body)
    }
    if (req.socket.remoteAddress !== host || h.host !== authority ||
        ['host','authorization','origin'].some(k=>req.headersDistinct[k]?.length>1) ||
        (h.origin !== undefined && h.origin !== 'http://'+authority)) return send(403)
    if (req.url !== route) return send(404)
    const auth = Buffer.from(h.authorization || '')
    if (auth.length !== expected.length || !crypto.timingSafeEqual(auth,expected)) return send(401)
    const sid = h['mcp-session-id']
    const version = h['mcp-protocol-version']
    if (req.method === 'DELETE') {
      if (!sessions.has(sid)) return send(404)
      if (sessions.get(sid).version !== version) return send(400)
      drop(sid)
      return send(200)
    }
    if (req.method !== 'POST') return send(405,undefined,{Allow:'POST, DELETE'})
    if (!/^application\/json(;|$)/i.test(h['content-type']||'')) return send(415)
    if (!['application/json','text/event-stream'].every(t=>h.accept?.includes(t))) return send(406)
    let size = 0
    const chunks = []
    req.on('error',()=>res.destroy())
    req.on('data',c=>{
      if ((size+=c.length)<=32768) chunks.push(c)
      else if (!res.writableEnded) send(413)
    })
    req.on('end',()=>{
      if (res.writableEnded || res.destroyed) return
      let msg
      try { msg = JSON.parse(new TextDecoder('utf8',{fatal:true}).decode(Buffer.concat(chunks))) }
      catch { return send(400,{jsonrpc:'2.0',id:null,error:{code:-32700,message:'JSON inválido'}}) }
      if (msg?.jsonrpc !== '2.0' || typeof msg.method !== 'string') return send(400)
      const {id,method,params:p} = msg
      if (id !== undefined && typeof id !== 'string' && !Number.isSafeInteger(id)) return send(400)
      const reply = (result,headers)=>send(200,{jsonrpc:'2.0',id,result},headers)
      sweep()
      if (method === 'initialize') {
        if (sid !== undefined || id === undefined || typeof p?.protocolVersion !== 'string') return send(400)
        // Independent sessions. Only expiry, explicit DELETE or shutdown may drop jobs.
        if (sessions.size>=16) return send(429,undefined,{'Retry-After':'60'})
        const key = crypto.randomUUID()
        const protocolVersion = versions.includes(p.protocolVersion)?p.protocolVersion:versions[0]
        sessions.set(key,{version:protocolVersion,end:Date.now()+60000})
        return reply({protocolVersion,capabilities:{tools:{}},serverInfo:{name:'helena-bridge',version:'0.8.5'}},
          {'MCP-Session-Id':key})
      }
      const session = sessions.get(sid)
      if (!session) return send(sid ? 404 : 400)
      if (version !== session.version) return send(400)
      if (id === undefined && method === 'notifications/initialized') session.ready = true
      if (!session.ready) return send(400)
      session.end = Date.now()+1800000
      // A resposta RPC é imediata. Cancelamento de RPC não identifica um trabalho.
      if (id === undefined) return send(202)
      if (method === 'ping') return reply({})
      if (method === 'tools/list') return reply({tools:jobs.tools})
      if (method === 'tools/call') {
        Promise.resolve().then(()=>jobs.call(sid,p?.name,p?.arguments)).then(value=>{
          if(!res.destroyed) reply(value)
        }).catch(()=>{if(!res.destroyed) reply({isError:true,content:[{type:'text',text:'HELENA:INTERNAL'}]})})
        return
      }
      send(200,{jsonrpc:'2.0',id,error:{code:-32601,message:'Método desconhecido'}})
    })
  }
  const server = http.createServer({requestTimeout:15000,headersTimeout:10000},handle)
  server.maxConnections = 32
  server.setTimeout(15000)
  return {token,target,handle,sessions:()=>sessions.size,listen:()=>new Promise((resolve,reject)=>{
    server.once('error',reject)
    server.listen(0,host,()=>resolve(server.address().port))
  }),close:()=>{
    clearInterval(timer)
    for (const sid of sessions.keys()) drop(sid)
    server.close()
    server.closeAllConnections()
  },stop:()=>{
    clearInterval(timer)
    for (const sid of sessions.keys()) drop(sid)
  }}
}
module.exports = bridge

if (require.main === module) {
  process.umask(0o077)
  const env = process.env
  async function main() {
    const run = env.MODELO !== undefined || env.PORTA_IA !== undefined ?
      require('./executor')(Number(env.PORTA_IA),env.MODELO) : null
    const app = bridge(process.argv[2],run)
    const port = await app.listen()
    const dir = fs.mkdtempSync(path.join(require('node:os').homedir(),'.helena-'))
    process.on('exit',()=>fs.rmSync(dir,{recursive:true,force:true}))
    fs.writeFileSync(path.join(dir,'token'),app.token,{mode:0o600,flag:'wx'})
    for (const sig of ['SIGINT','SIGTERM','SIGHUP']) process.once(sig,()=>{app.close();process.exit(0)})
    console.log('http://127.0.0.1:'+port+'/mcp','Destino',app.target,
      run?'Executor configurado':'Somente simulação','Arquivo privado',dir+'/token')
  }
  main().catch(()=>{console.error('Falha ao iniciar. Confira projeto, modelo, porta e HOME privado.');process.exit(1)})
}
