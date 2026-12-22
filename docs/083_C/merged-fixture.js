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
// O runtime de produção exige Termux real. Substitua somente o ambiente e processos no teste.
process.env.HOME=home
const options={}
const fake=require(root+'/codex/fixture').fixture(options)
const connect=require('./client')
async function run() {
  const factory=({profile,project})=>fake.adapter(profile,project)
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
    assert.equal(fake.turns().length,1)
    options.hang=true
    await c.call('iniciar','longo',text)
    for(let i=0;i<100 && fake.turns().length<2;i++) await new Promise(r=>setTimeout(r,40))
    assert.equal(fake.turns().length,2)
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
