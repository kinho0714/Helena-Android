'use strict'
const test = require('node:test')
const assert = require('node:assert/strict')
const http = require('node:http')
const sleep = require('node:timers/promises').setTimeout
const bridge = require('./server')
const adapter = require('./executor')
const version = '2025-11-25'

async function setup(t,run,timeout,retention) {
  const b = bridge('demo',run,timeout,retention)
  const port = await b.listen()
  t.after(()=>b.close())
  let seq = 0
  async function client() {
    const headers = {'Content-Type':'application/json',Accept:'application/json, text/event-stream',
      Authorization:'Bearer '+b.token}
    function rpc(method,params,extra={},verb='POST') {
      const id = method.startsWith('notifications/') ? undefined : ++seq
      return new Promise((resolve,reject)=>{
        const req = http.request({hostname:'127.0.0.1',port,path:'/mcp',method:verb,agent:false,
          headers:{...headers,...extra}},res=>{
          let data = ''
          res.setEncoding('utf8')
          res.on('data',c=>data+=c)
          res.on('end',()=>{
            const msg = data && JSON.parse(data)
            if (msg) assert.equal(msg.id,id)
            resolve({status:res.statusCode,result:msg?.result,sid:res.headers['mcp-session-id']})
          })
        })
        req.on('error',reject)
        req.end(verb==='DELETE'?undefined:JSON.stringify({jsonrpc:'2.0',method,id,params}))
      })
    }
    const init = await rpc('initialize',{protocolVersion:version,capabilities:{},clientInfo:{name:'test',version:'1'}})
    assert.equal(init.result.protocolVersion,version)
    headers['MCP-Session-Id']=init.sid
    headers['MCP-Protocol-Version']=version
    assert.equal((await rpc('tools/list')).status,400)
    assert.equal((await rpc('notifications/initialized')).status,202)
    const {tools} = (await rpc('tools/list')).result
    assert.equal(tools.length,4)
    const destino = tools[0].inputSchema.properties.destino.enum[0]
    const call = async(name,args)=>(await rpc('tools/call',{name,arguments:{destino,...args}})).result
    return {rpc,call,destino}
  }
  return {client,...await client()}
}

test('segurança, negociação, simulação e ausência de IA',async t=>{
  const {rpc,call} = await setup(t)
  for (const [h,s] of [[{Authorization:''},401],[{Host:'host.invalid'},403],[{Origin:'null'},403],
    [{'MCP-Protocol-Version':'x'},400],[{'MCP-Session-Id':'x'},404]]) {
    assert.equal((await rpc('ping',{},h)).status,s)
  }
  assert.deepEqual((await call('simular',{texto:'olá 🌙'})).structuredContent,{palavras:2,caracteres:5})
  for (const args of [{texto:'a'.repeat(3001)},{texto:[]},{texto:'x',url:'x'},{texto:'x',destino:'outro'}])
    assert.ok((await call('simular',args)).isError)
  assert.ok((await call('iniciar',{texto:'x',tarefa:'a'})).isError)
  assert.equal((await rpc('',{}, {},'DELETE')).status,200)
  assert.equal((await rpc('ping')).status,404)
})

async function mock(t,timeout=1200,retention) {
  const seen = []
  const s = http.createServer((req,res)=>{
    let data = ''
    req.on('data',c=>data+=c)
    req.on('end',()=>{
      assert.equal(req.url,'/v1/chat/completions')
      assert.equal(req.headers.authorization,undefined)
      const body = JSON.parse(data)
      assert.equal(body.model,'local')
      const text = body.messages[0].content
      seen.push(text)
      if (text==='lento') return
      if (text==='falha') {res.writeHead(503);return res.end()}
      res.end(JSON.stringify({choices:[{finish_reason:'stop',message:{content:'Recebi '+text}}]}))
    })
  })
  await new Promise(r=>s.listen(0,'127.0.0.1',r))
  t.after(()=>{s.close();s.closeAllConnections()})
  return {seen,...await setup(t,adapter(s.address().port,'local'),timeout,retention)}
}

test('resposta descartada, consulta, conflito, próxima etapa, isolamento e reinício',async t=>{
  const {call,client,seen,destino} = await mock(t)
  const args = {tarefa:'abc',texto:'teste'}
  await call('iniciar',args) // não usar a resposta inicial
  await call('iniciar',args)
  assert.ok((await call('iniciar',{...args,texto:'novo'})).isError)
  const other = await client()
  for (const tool of ['consultar','cancelar','iniciar'])
    assert.ok((await other.call(tool,tool==='iniciar'?args:{tarefa:'abc'})).isError)
  let r
  for (let i=0;i<30;i++) {
    r = await call('consultar',{tarefa:'abc'})
    if (r.structuredContent?.pronto) break
    await sleep(10)
  }
  assert.equal(r.structuredContent.pronto,true)
  assert.equal((await call('simular',{texto:r.content[0].text})).structuredContent.palavras,2)
  assert.equal((await call('consultar',{tarefa:r.structuredContent.tarefa})).content[0].text,'Recebi teste')
  const fresh = await setup(t,()=>assert.fail())
  assert.ok((await fresh.call('iniciar',{...args,destino})).isError)
  assert.deepEqual(seen,['teste'])
})

test('fila limitada, cancelamento e RPC independente',async t=>{
  const {call,rpc,seen} = await mock(t)
  await call('iniciar',{tarefa:'a',texto:'lento'})
  for(let i=0;i<8;i++) await call('iniciar',{tarefa:String(i),texto:'x'})
  assert.ok((await call('iniciar',{tarefa:'b',texto:'x'})).isError)
  await rpc('notifications/cancelled',{requestId:4})
  assert.equal((await call('consultar',{tarefa:'a'})).structuredContent.situacao,'executando')
  assert.equal((await call('cancelar',{tarefa:'0'})).structuredContent.situacao,'cancelado')
  assert.deepEqual(seen,['lento'])
  assert.match((await call('cancelar',{tarefa:'a'})).content[0].text,/incerto/)
})

test('timeout, erro HTTP e expiração sem reexecução',async t=>{
  const {call,seen} = await mock(t,100,300)
  for (const texto of ['lento','falha','ok']) await call('iniciar',{tarefa:texto,texto})
  await sleep(200)
  for (const tarefa of ['lento','falha'])
    assert.match((await call('consultar',{tarefa})).content[0].text,/incerto/)
  await sleep(350)
  assert.match((await call('iniciar',{tarefa:'ok',texto:'ok'})).content[0].text,/expirado/)
  assert.deepEqual(seen,['lento','falha','ok'])
})

test('processo Termux, arquivo privado e revogação no encerramento',async t=>{
  const fs = require('node:fs')
  const {once} = require('node:events')
  const dir = fs.mkdtempSync(require('node:path').join(require('node:os').tmpdir(),'bridge-'))
  const proc = require('node:child_process').spawn(process.execPath,[require.resolve('./server'),'teste'],
    {env:{HOME:dir}})
  t.after(()=>{proc.kill();fs.rmSync(dir,{recursive:true,force:true})})
  const [line] = await once(proc.stdout,'data',{signal:AbortSignal.timeout(5000)})
  const file = line.toString().trim().split(' ').pop()
  assert.equal(fs.statSync(file).mode & 0o777,0o600)
  const secret = fs.readFileSync(file,'utf8')
  assert.ok(secret.length===64 && !line.includes(secret))
  const exit = once(proc,'exit')
  proc.kill('SIGINT')
  await exit
  assert.ok(!fs.existsSync(file))
})
