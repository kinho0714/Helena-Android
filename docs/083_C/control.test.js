'use strict'
const test=require('node:test')
const assert=require('node:assert/strict')
const fs=require('node:fs')
const os=require('node:os')
const path=require('node:path')
const sleep=require('node:timers/promises').setTimeout
const exec=require('node:util').promisify(require('node:child_process').execFile)
const root=path.resolve(__dirname,'../../tools/helena-bridge')
const bridge=require(root+'/server')
const {store}=require(root+'/private')
const mode=require(root+'/codex-mode')
const connect=require('./client')
function home(t) {
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),'hc-'))
  t.after(()=>fs.rmSync(dir,{recursive:true,force:true}))
  return dir
}
function ctl(dir) {
  return async(op,p='demo',q='default')=>{
    let out
    try { out=await exec(process.execPath,[root+'/control.js',op,p,q],{env:{HOME:dir,PATH:dir},timeout:9500}) }
    catch(e) { out=e }
    assert.equal(out.stdout.trim().split('\n').length,1)
    assert.ok(!out.stdout.includes('token'))
    return JSON.parse(out.stdout)
  }
}
async function open(t,dir,profile,run,status=async()=>({}),project='demo',factory) {
  const s=store(project,profile,dir)
  const m=mode(s,factory||((opts)=>{
    assert.deepEqual(opts,{project,profile})
    return {run,status,close:async()=>{}}
  }))
  const app=bridge(project,m.run,3000,60000,{mode:m,token:s.token(true)})
  const info={url:'http://127.0.0.1:'+await app.listen()+'/mcp',destino:app.target}
  let closed=false
  function close(){if(!closed){closed=true;app.close()}}
  t.after(close)
  const reconnect=()=>connect(info,app.token)
  return {...await reconnect(),reconnect,close,s}
}

test('controle concorrente, isolamento, adulteração e revogação',async t=>{
  const dir=home(t), cmd=ctl(dir)
  assert.equal((await cmd('start','../x')).code,'INVALID')
  assert.equal((await cmd('status')).state,'stopped')
  const [a,b]=await Promise.all([cmd('start'),cmd('start')])
  try {
    assert.equal(a.state,'ready')
    assert.deepEqual(a,b)
    const s=store('demo','default',dir)
    const token=s.token()
    assert.equal(fs.statSync(s.dir+'/token').mode&511,384)
    assert.equal(fs.statSync(s.dir).mode&511,448)
    const c=await connect(a,token)
    await assert.rejects(c.rpc('ping',{}, {Authorization:'Bearer bad'}),/401/)
    await assert.rejects(c.rpc('ping',{}, {Origin:'https://invalid.invalid'}),/403/)
    await assert.rejects(c.rpc('ping',{}, {'MCP-Session-Id':'outro'}),/404/)
    assert.equal((await cmd('stop','demo','outro')).state,'stopped')
    assert.deepEqual(await cmd('status'),a)
    assert.equal((await cmd('stop')).state,'stopped')
    const d=await cmd('start')
    assert.notEqual(d.instance,a.instance)
    assert.ok(token===s.token())
    await cmd('stop')
    fs.unlinkSync(s.dir+'/token')
    await cmd('start')
    assert.ok(token!==s.token())
    await cmd('stop')
    fs.chmodSync(s.dir+'/token',0o644)
    assert.equal((await cmd('start')).code,'INVALID')
    fs.writeFileSync(s.dir+'/ready','["{}", "adulterado"]')
    assert.throws(()=>s.load())
  } finally { await cmd('stop') }
})

test('ID, texto, toque duplo, recibo privado, sessão perdida e reinício',async t=>{
  const dir=home(t)
  let calls=0
  const run=async({taskId,text,signal})=>{
    assert.equal(taskId,'id1');assert.equal(text,'prompt-privado');assert.ok(signal)
    calls++;await sleep(60);return {text:'HELENA_CODEX_OK',usage:{inputTokens:90}}
  }
  const c=await open(t,dir,'default',run)
  await Promise.all([1,2].map(()=>c.call('iniciar','id1','prompt-privado')))
  assert.ok((await c.call('iniciar','id1','diferente')).isError)
  const diagnostic=await c.reconnect()
  assert.ok((await diagnostic.call('consultar','id1')).isError)
  assert.equal((await c.final('id1')).content[0].text,'HELENA_CODEX_OK')
  assert.equal((await c.call('estado_codex')).structuredContent.cota,'desconhecida')
  const fresh=await c.reconnect()
  assert.equal((await c.call('consultar','id1')).content[0].text,'HELENA_CODEX_OK')
  assert.ok((await fresh.call('consultar','id1')).isError)
  c.close()
  const next=await open(t,dir,'default',run)
  assert.equal((await next.call('iniciar','id1','prompt-privado')).structuredContent.situacao,'incerto')
  assert.equal(calls,1)
  const file=fs.readdirSync(c.s.dir).find(f=>f.startsWith('r-'))
  assert.equal(fs.readFileSync(c.s.dir+'/'+file,'utf8'),'concluido')
})

test('trava global entre perfis, fila cheia, desconexão e cancelamento',async t=>{
  const dir=home(t)
  let current=0,peak=0
  async function run({signal,taskId}) {
    current++;peak=Math.max(current,peak)
    try {await sleep(taskId==='long'?1000:45,null,{signal});return {text:'ok'}}
    finally {current--}
  }
  const a=await open(t,dir,'a',run),b=await open(t,dir,'b',run)
  await Promise.all([a,b].map(c=>c.call('iniciar','id','x')))
  for(const c of [a,b]) assert.equal((await c.final('id')).structuredContent.pronto,true)
  assert.equal(peak,1)
  await a.call('iniciar','long','x')
  for(let i=0;i<8;i++) await a.call('iniciar','t'+i,'x')
  assert.match((await a.call('iniciar','overflow','x')).content[0].text,/BUSY/)
  assert.equal((await a.call('cancelar','t1')).structuredContent.situacao,'cancelado')
  assert.equal((await a.call('cancelar','long')).structuredContent.situacao,'incerto')
  a.close()
  const reopened=await open(t,dir,'a',run)
  assert.ok((await reopened.call('iniciar','long','x')).isError)
})

test('limite de um perfil, horário confirmado, login e erro incerto',async t=>{
  const dir=home(t),iso=new Date(Date.now()+3600000).toISOString()
  const run=async({taskId})=>{
    if(taskId==='ok') return {text:'ok'}
    if(taskId==='json') return {text:'{"type":"turn.completed"}'}
    if(taskId==='queda') throw Error('stderr privado')
    throw Object.assign(Error('stderr privado'),{code:taskId,uncertain:taskId==='TIMEOUT',reinicioEm:iso})
  }
  const a=await open(t,dir,'a',run)
  await a.call('iniciar','LIMIT','x')
  assert.equal((await a.final('LIMIT')).structuredContent.situacao,'limite')
  assert.equal((await a.call('estado_codex')).structuredContent.reinicioEm,iso)
  assert.equal((await a.call('iniciar','ok','x')).structuredContent.situacao,'limite')
  const b=await open(t,dir,'b',run)
  for(const [id,state] of Object.entries({LOGIN_REQUIRED:'falhou',TIMEOUT:'incerto',queda:'incerto',json:'incerto',ok:'concluido'})){
    await b.call('iniciar',id,'x')
    const r=await b.final(id)
    assert.equal(r.structuredContent.situacao,state)
    assert.ok(!JSON.stringify(r).includes('privado'))
  }
  const c=await open(t,dir,'c',run,undefined,'demo',()=>{throw Object.assign(Error(),{code:'NOT_INSTALLED'})})
  assert.equal((await c.call('iniciar','n','x')).structuredContent.situacao,'indisponivel')
})

test('bloqueio por processo e liberação pelo sistema após queda',async t=>{
  const dir=home(t)
  const s=store('demo','default',dir)
  const probe=()=>exec(process.execPath,['-e',
    'const free=require("./private").store("outro","outro").lock("global");console.log(free?"livre":"ocupado")'],
    {cwd:root,env:{HOME:dir}})
  const release=s.lock('global')
  try {assert.equal((await probe()).stdout.trim(),'ocupado')} finally {release()}
  assert.equal((await probe()).stdout.trim(),'livre')
  const free=s.lock('global')
  assert.ok(free)
  free()
})

test('cota informada, recuperação confirmada e campos privados omitidos',async t=>{
  const dir=home(t)
  let limited=true
  const a=await open(t,dir,'alpha',async()=>({text:'ok'}),async()=>({
    perfil:'alpha',autenticado:'sim',origem:'app-server',cota:limited?'limite':'disponivel',
    usadoPercentual:limited?100:12,observadoEm:new Date().toISOString(),email:'privado'}))
  const status=await a.call('estado_codex')
  assert.equal(status.structuredContent.usadoPercentual,100)
  assert.ok(!JSON.stringify(status).includes('privado'))
  assert.equal((await a.call('iniciar','x','texto')).structuredContent.situacao,'limite')
  limited=false
  await a.call('estado_codex')
  await a.call('iniciar','novo','texto')
  assert.equal((await a.final('novo')).content[0].text,'ok')
})

test('saída abrupta após reserva, sem segundo envio nem acesso ao resultado',async t=>{
  const dir=home(t)
  await assert.rejects(exec(process.execPath,['-e',`
    const s=require('./private').store('demo','default')
    const m=require('./codex-mode')(s,()=>({close:async()=>{},status:async()=>({}),run:async()=>process.exit(17)}))
    const jobs=require('./jobs')('dest',m.run,2000,6000,m)
    jobs.call('sessao','iniciar',{destino:'dest',texto:'privado',tarefa:'queda'})
  `],{cwd:root,env:{HOME:dir}}),{code:17})
  let calls=0
  const c=await open(t,dir,'default',async()=>{calls++;return {text:'ok'}})
  assert.equal((await c.call('iniciar','queda','outro')).structuredContent.situacao,'incerto')
  assert.equal(calls,0)
  await c.call('iniciar','distinta','texto')
  assert.equal((await c.final('distinta')).structuredContent.pronto,true)
})
