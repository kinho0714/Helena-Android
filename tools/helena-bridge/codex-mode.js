'use strict'
const {fail}=require('./private')
const wait=require('node:timers/promises').setTimeout
const utc=s=>typeof s==='string' && /^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?Z$/.test(s) && Number.isFinite(Date.parse(s))
const known = new Set(['LOGIN_REQUIRED','NOT_INSTALLED','UNSUPPORTED','LIMIT','TIMEOUT','CANCELLED','PROTOCOL','BUSY','INTERNAL'])
function mode(store,factory,options={}) {
  const lockWait=Number.isInteger(options.lockWait)?options.lockWait:15000
  const {profile,project}=store
  let adapter, problem, pending, lastLogin=false
  try {
    if(!factory) {
      if(!require('node:fs').existsSync(__dirname+'/codex/index.js')) fail('NOT_INSTALLED')
      factory=require('./codex/index.js').createCodexAdapter
    }
    adapter=factory({profile,project})
    if(!adapter || !['status','run','close'].every(k=>typeof adapter[k]==='function')) fail('UNSUPPORTED')
  } catch(e) { problem=known.has(e.code)?e.code:'INTERNAL' }

  function clean(raw={}) {
    const v={perfil:profile,autenticado:lastLogin?'nao':'desconhecido',cota:'desconhecida',restrito:false,
      observadoEm:new Date().toISOString(),origem:lastLogin?'erro':'desconhecida'}
    if(raw?.perfil===profile) {
      if(['sim','nao','desconhecido'].includes(raw.autenticado)) v.autenticado=raw.autenticado
      if(['app-server','erro'].includes(raw.origem)) v.origem=raw.origem
      if(raw.restrito===true && !problem) v.restrito=true
      if(utc(raw.observadoEm)) v.observadoEm=raw.observadoEm
      if(v.origem!=='desconhecida') {
        if(['disponivel','limite'].includes(raw.cota)) v.cota=raw.cota
        if(Number.isFinite(raw.usadoPercentual)&&raw.usadoPercentual>=0&&raw.usadoPercentual<=100)
          v.usadoPercentual=raw.usadoPercentual
        if(utc(raw.reinicioEm)) v.reinicioEm=raw.reinicioEm
      }
      if(v.cota==='limite' && (v.reinicioEm || !store.paused())) store.pause(v.reinicioEm)
      if(v.cota==='disponivel' && v.origem==='app-server' && v.autenticado==='sim' && store.paused()) store.resume()
    }
    const pause=store.paused()
    if(pause) {
      if(v.cota!=='limite') v.origem='erro'
      v.cota='limite'
      if(pause!=='?') v.reinicioEm=new Date(Number(pause)).toISOString()
      else delete v.reinicioEm
    }
    return v
  }
  async function status() {
    if(problem) { lastLogin=problem==='LOGIN_REQUIRED'; return clean() }
    if(pending) return Promise.race([pending,new Promise(resolve=>{
      setTimeout(()=>resolve(undefined),4500)
    })]).then(v=>v===undefined?clean():v)
    const release=store.lock('global')
    if(!release) return clean()
    const c=new AbortController()
    let timer
    const task=Promise.resolve().then(()=>adapter.status({signal:c.signal})).catch(e=>{
      if(e?.code==='LOGIN_REQUIRED') lastLogin=true
      if(e?.code==='LIMIT' && !store.paused()) store.pause(utc(e.reinicioEm)?e.reinicioEm:null)
      return {}
    }).finally(release)
    // Corte de 4,5s responde desconhecido sem cancelar a sonda nem limpar o
    // pending: o proximo status reusa a mesma verificacao em vez de disputar
    // o lock global com ela. A sonda continua limitada pelo adaptador.
    const full=task.then(clean)
    pending=full
    full.then(()=>{clearTimeout(timer);if(pending===full)pending=null},()=>{clearTimeout(timer);if(pending===full)pending=null})
    return Promise.race([full,new Promise(resolve=>{
      timer=setTimeout(()=>resolve(undefined),4500)
    })]).then(v=>v===undefined?clean():v)
  }
  async function run(text,signal,taskId,started) {
    // F2: falhas deste trecho sao comprovadamente anteriores ao envio.
    if(problem) fail(problem,false)
    let release
    const until=Date.now()+lockWait
    while(!(release=store.lock('global'))) {
      if(Date.now()>until) fail('BUSY',false)
      await wait(75,undefined,{signal})
    }
    try {
      if(signal.aborted) fail('CANCELLED',false)
      if(store.paused()) fail('LIMIT',false)
      started()
      const r=await adapter.run({taskId,text,signal})
      if(typeof r?.text!=='string'||!r.text.trim()||r.text.length>6000 ||
         /^\s*HELENA:/.test(r.text)) fail('PROTOCOL')
      for(const line of r.text.split('\n').concat(r.text)) try {
        const o=JSON.parse(line)
        if(o && typeof o==='object' && ['type','jsonrpc','usage','state','situacao','error','thread_id'].some(k=>k in o))
          fail('PROTOCOL')
      } catch(e) { if(e.code==='PROTOCOL') throw e }
      lastLogin=false
      return r.text
    } catch(e) {
      if(e?.code==='LIMIT'&&!store.paused()) store.pause(utc(e.reinicioEm)?e.reinicioEm:null)
      if(e?.code==='LOGIN_REQUIRED') lastLogin=true
      throw e
    } finally { release() }
  }
  return {store,problem,run,status,known,close:async()=>{await adapter?.close?.()}}
}
module.exports=mode
