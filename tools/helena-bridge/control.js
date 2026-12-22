'use strict'
let store,profileStore,valid,fail
const {spawn}=require('node:child_process')
const wait=require('node:timers/promises').setTimeout
const crypto=require('node:crypto')
const nonce=()=>crypto.randomBytes(12).toString('hex')
const Versao='0.8.5' // versao do processo ativo; ready grava esta constante carregada
const error=code=>({v:1,ok:false,state:'error',code:['INVALID','BUSY','NOT_INSTALLED','UNSUPPORTED','LOGIN_REQUIRED'].includes(code)?code:'INTERNAL'})
const reply=data=>process.stdout.write(JSON.stringify(data)+'\n',()=>process.exit(data.ok?0:1))

// Uma única instância pode publicar ou consumir pedidos autenticados deste par.
async function serve(s) {
  const unlock=s.lock('service')
  if(!unlock) return
  const mode=require('./codex-mode')(s)
  const instance=nonce()
  const app=require('./server')(s.project,mode.run,90000,600000,{mode,instance,token:s.token()})
  const port=await app.listen()
  let stopping=false
  async function stop() {
    if(stopping) return
    stopping=true
    clearInterval(poll)
    setTimeout(()=>process.exit(1),2200).unref()
    app.close()
    try { await mode.close() } finally { unlock();process.exit(0) }
  }
  // Sem confirmação do controlador, um filho recém-criado não fica solto.
  const startup=setTimeout(stop,10000)
  let previous=''
  const poll=setInterval(()=>{
    try {
      const request=s.request()
      if(!request || request===previous) return
      previous=request
      const [op,id,target,mac]=request.split(':')
      if(!/^[a-f0-9]{24}$/.test(id)||mac!==s.sign([op,id,target].join(':'))) return
      if(op==='ack' && target===instance) {
        clearTimeout(startup)
        s.save({port,instance,id,versao:Versao})
      }
      if(op==='stop' && target===instance) return void stop()
      if(op==='status') s.save({port,instance,id,versao:Versao})
    } catch { void stop() }
  },100)
  for(const sig of ['SIGINT','SIGTERM','SIGHUP']) process.once(sig,stop)
  s.save({port,instance,id:'',versao:Versao})
}
// 0.8.4.1 · Serviço por perfil: um processo atende todos os projetos autorizados no app, cada um com token próprio.
async function serveProfile(ps) {
  const unlock=ps.lock('service')
  if(!unlock) return
  ps.master(true)
  const mode=require('./codex-mode')(ps,undefined,{lockWait:60000})
  const instance=nonce()
  const app=require('./service')(ps,mode,{instance})
  const port=await app.listen(ps.ports())
  let stopping=false
  async function stop() {
    if(stopping) return
    stopping=true
    clearInterval(poll)
    setTimeout(()=>process.exit(1),2200).unref()
    app.close()
    try { await mode.close() } finally { unlock();process.exit(0) }
  }
  const startup=setTimeout(stop,10000)
  let previous=''
  const poll=setInterval(()=>{
    try {
      const request=ps.request()
      if(!request || request===previous) return
      previous=request
      const [op,id,target,mac]=request.split(':')
      if(!/^[a-f0-9]{24}$/.test(id)||mac!==ps.sign([op,id,target].join(':'))) return
      if(op==='ack' && target===instance) { clearTimeout(startup); ps.save({port,instance,id,versao:Versao}) }
      if(op==='stop' && target===instance) return void stop()
      if(op==='status') ps.save({port,instance,id,versao:Versao})
      if(op==='parear' && target===instance) ps.save({port,instance,id,versao:Versao,codigo:app.pair()})
    } catch { void stop() }
  },100)
  for(const sig of ['SIGINT','SIGTERM','SIGHUP']) process.once(sig,stop)
  ps.save({port,instance,id:'',versao:Versao})
}
async function command(op,s,scope) {
  const {project,profile}=s
  const response=scope==='perfil'?{v:1,ok:true,state:'stopped',escopo:'perfil',profile}:{v:1,ok:true,state:'stopped',project,profile}
  const limit=Date.now()+6500
  async function tick() {
    if(Date.now()>=limit) fail('BUSY')
    await wait(40)
  }
  let release
  while(!(release=s.lock('control'))) await tick()
  try {
    function running() {
      const free=s.lock('service')
      if(!free) return true
      free()
      return false
    }
    if(!running()) {
      if(op!=='start' && op!=='parear') return response
      if(scope==='perfil') s.master(true); else s.token(true)
      const child=spawn(process.execPath,scope==='perfil'?[__filename,'serve-perfil',profile]:[__filename,'serve',project,profile],{
        stdio:'ignore',detached:true,env:{...process.env,HELENA_CHILD:'1'}})
      let failed=false
      child.once('error',()=>{failed=true})
      child.unref()
      while(!running()) {
        if(failed || child.exitCode!==null || child.signalCode) fail('INTERNAL')
        await tick()
      }
    }
    const id=nonce()
    s.send('status:'+id+':')
    let info
    do {
      await tick()
      if(!running()) fail('BUSY')
      info=s.load()
    } while(info?.id!==id)
    const {instance,port}=info
    const versaoAtiva=typeof info.versao==='string'?info.versao:undefined
    if(op==='stop') {
      s.send('stop:'+nonce()+':'+instance)
      while(running()) await tick()
      return response
    }
    const ack=nonce()
    s.send('ack:'+ack+':'+instance)
    do { await tick() } while(s.load()?.id!==ack)
    if(scope!=='perfil') return {...response,state:'ready',url:'http://127.0.0.1:'+port+'/mcp',destino:project+'-'+instance,instance,...(versaoAtiva?{versao:versaoAtiva}:{})}
    const ready={...response,state:'ready',url:'http://127.0.0.1:'+port+'/',instance,...(versaoAtiva?{versao:versaoAtiva}:{})}
    if(op!=='parear') return ready
    const id2=nonce()
    s.send('parear:'+id2+':'+instance)
    let paired
    do { await tick(); paired=s.load() } while(paired?.id!==id2)
    return {...ready,codigo:paired.codigo}
  } finally { release() }
}
if(require.main===module && process.argv[2]==='versao') {
  process.stdout.write(JSON.stringify({v:1,ok:true,versao:Versao,perfil:true})+'\n')
} else if(require.main===module) {
  process.umask(0o077)
  const argv=process.argv.slice(2)
  const scope=argv[0]==='perfil'||argv[0]==='serve-perfil'?'perfil':'par'
  // perfil <start|status|stop|parear> <perfil>   ·   <start|status|stop> <projeto> <perfil> (par, compatível com 0.8.4)
  const [op,project,profile='default',...extra]=scope!=='perfil'?argv:argv[0]==='serve-perfil'?['serve-perfil','perfil',argv[1],...argv.slice(2)]:[argv[1],'perfil',argv[2]??'default',...argv.slice(3)]
  const child=(op==='serve'||op==='serve-perfil') && process.env.HELENA_CHILD==='1'
  if(!child) setTimeout(()=>reply(error('BUSY')),8000).unref()
  Promise.resolve().then(()=>{
    try { ({store,profileStore,valid,fail}=require('./private')) }
    catch { if(child) process.exit(1); return reply(error('UNSUPPORTED')) }
    if(extra.length||!valid(project)||!valid(profile)) fail('INVALID')
    if(child) return op==='serve-perfil'?serveProfile(profileStore(profile)):serve(store(project,profile))
    if(!['start','stop','status'].concat(scope==='perfil'?['parear']:[]).includes(op)) fail('INVALID')
    if(scope!=='perfil') return command(op,store(project,profile)).then(reply)
    return command(op,profileStore(profile),'perfil').then(r=>{
      // No terminal, o código aparece legível para digitar no app; o app (RUN_COMMAND) recebe a linha JSON.
      if(r.codigo && process.stdout.isTTY) {
        process.stdout.write('Código de pareamento do perfil '+profile+': '+r.codigo+'\nVale 5 minutos, uma vez. Digite na laCreme em Integrações → Codex → Conectar.\n',()=>process.exit(0))
        return
      }
      reply(r)
    })
  }).catch(e=>child?process.exit(1):reply(error(e.code)))
}
