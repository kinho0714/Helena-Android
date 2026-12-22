'use strict'
// Executar em um processo Node dedicado. Nenhum binário Codex real é permitido.
const fs=require('node:fs')
const path=require('node:path')
const os=require('node:os')
const cp=require('node:child_process')
const assert=require('node:assert/strict')
const root=path.resolve(__dirname,'../../tools/helena-bridge')
const home=fs.mkdtempSync(path.join(os.tmpdir(),'ponte-fake-'))
process.on('exit',()=>fs.rmSync(home,{recursive:true,force:true}))
const bin=home+'/codex'
const marker=home+'/calls'
const fake=`#!${process.execPath}
const fs=require('node:fs')
const args=process.argv.slice(2)
if(args.includes('login') && args.includes('status')) {
  console.error('Logged in using ChatGPT')
} else if(args.includes('--version')) {
  console.log('codex-cli 0.163.0')
} else if(args.includes('exec')) {
  const marker=${JSON.stringify(marker)}
  fs.appendFileSync(marker,'1')
  if(fs.readFileSync(marker).length>1) setTimeout(()=>process.exit(1),15000)
  else {
    const i=args.findIndex(x=>x==='-o'||x==='--output-last-message')
    if(i>=0) fs.writeFileSync(args[i+1],'HELENA_CODEX_OK')
    console.log(JSON.stringify({type:'thread.started',thread_id:'exemplo-anonimizado'}))
    console.log(JSON.stringify({type:'turn.started'}))
    console.log(JSON.stringify({type:'item.completed',item:{id:'item_0',type:'agent_message',text:'HELENA_CODEX_OK'}}))
    console.log(JSON.stringify({type:'turn.completed',usage:{input_tokens:13225,cached_input_tokens:0,output_tokens:9}}))
  }
} else if(args.includes('app-server')) {
  require('node:readline').createInterface({input:process.stdin}).on('line',line=>{
    const m=JSON.parse(line)
    if(m.id==null) return
    const result=m.method==='initialize'?{userAgent:'fake'}:
      {rateLimits:{primary:{usedPercent:20,windowDurationMins:300,resetsAt:Math.floor(Date.now()/1000)+600},secondary:null}}
    console.log(JSON.stringify({id:m.id,result}))
  })
} else process.exit(2)
`
fs.writeFileSync(bin,fake,{mode:0o700})
const smoke=cp.spawnSync(process.execPath,[bin,'exec'],{env:{HOME:home},encoding:'utf8',timeout:3000})
assert.equal(smoke.status,0)
assert.ok(smoke.stdout.includes('HELENA_CODEX_OK'))
fs.unlinkSync(marker)
for(const key of Object.keys(process.env)) delete process.env[key]
Object.assign(process.env,{HOME:home,TMPDIR:home,PATH:home,CODEX_HOME:home+'/.codex',PREFIX:home})
fs.mkdirSync(process.env.CODEX_HOME,{mode:0o700})
fs.mkdirSync(home+'/bin')
fs.symlinkSync(bin,home+'/bin/codex')
process.chdir(home)
for(const name of ['exec','execSync','fork']) cp[name]=()=>{throw Error('Processo bloqueado')}
for(const name of ['spawn','spawnSync','execFile','execFileSync']) {
  const original=cp[name]
  cp[name]=(file,args,...rest)=>{
    if(path.basename(file)!=='codex'||!Array.isArray(args)||rest[0]?.shell) throw Error('Somente Codex falso')
    return original(process.execPath,[bin,...args],...rest)
  }
}
require('node:module').syncBuiltinESMExports()
const connect=require('./client')
async function run() {
  const factory=require(root+'/codex/index.js').createCodexAdapter
  assert.equal(typeof factory,'function')
  const s=require(root+'/private').store('aurora','default')
  const m=require(root+'/codex-mode')(s,factory)
  assert.ok(!m.problem)
  const app=require(root+'/server')('aurora',m.run,8000,60000,{mode:m,token:s.token(true)})
  try {
    const info={url:'http://127.0.0.1:'+await app.listen()+'/mcp',destino:app.target}
    const c=await connect(info,app.token)
    await assert.rejects(c.rpc('ping',{}, {Authorization:'Bearer negado'}),/401/)
    assert.equal((await c.call('estado_codex')).structuredContent.autenticado,'sim')
    const text='Responda somente HELENA_CODEX_OK'
    await c.call('iniciar','teste',text)
    await c.call('iniciar','teste',text)
    const r=await c.final('teste')
    assert.equal(r.structuredContent.pronto,true)
    assert.equal(r.content[0].text,'HELENA_CODEX_OK')
    assert.equal(fs.readFileSync(marker).length,1)
    await c.call('iniciar','longo',text)
    for(let i=0;i<100 && fs.readFileSync(marker).length<2;i++) await new Promise(r=>setTimeout(r,40))
    assert.equal(fs.readFileSync(marker).length,2)
    assert.equal((await c.call('cancelar','longo')).structuredContent.situacao,'incerto')
    const next=await connect(info,app.token)
    assert.ok((await next.call('consultar','teste')).isError)
    assert.equal((await c.call('consultar','teste')).content[0].text,'HELENA_CODEX_OK')
    console.log('B+C OK com Codex falso')
  } finally { app.close();await m.close() }
}
if(!fs.existsSync(root+'/codex/index.js')) {
  console.error('PENDENTE: instale a frente B antes deste teste.')
  process.exitCode=2
} else {
  const timer=setTimeout(()=>process.exit(1),30000)
  run().catch(e=>{console.error('Falha B+C',e.code||'INTERNAL',e.stack?.split('\n').find(x=>x.includes('pos-merge.js:')));process.exitCode=1})
    .finally(()=>clearTimeout(timer))
}
