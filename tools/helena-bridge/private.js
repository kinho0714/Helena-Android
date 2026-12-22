'use strict'
const fs = require('node:fs')
const path = require('node:path')
const crypto = require('node:crypto')
const {DatabaseSync} = require('node:sqlite')
const fail = (code,uncertain) => { throw Object.assign(new Error(code),{code,uncertain}) }
const valid = s => typeof s === 'string' && /^[\w-]{1,48}$/.test(s)
const random = () => crypto.randomBytes(32).toString('hex')

function check(file,dir=false) {
  const s = fs.lstatSync(file)
  if (s.uid !== process.getuid() || (s.mode & 0o777)!==(dir?0o700:0o600) ||
      (dir ? !s.isDirectory() : !s.isFile() || s.nlink!==1)) fail('INVALID')
}
function mkdir(dir) {
  try { fs.mkdirSync(dir,{mode:0o700}) } catch(e) { if(e.code!=='EEXIST') throw e }
  check(dir,true)
  return dir
}
function read(file) {
  try {
    check(file)
    if(fs.statSync(file).size > 4096) fail('INVALID')
    return fs.readFileSync(file,'utf8')
  } catch(e) { if(e.code!=='ENOENT') throw e }
}
function fsyncDir(file) {
  const fd=fs.openSync(path.dirname(file),'r')
  try { fs.fsyncSync(fd) } finally { fs.closeSync(fd) }
}
// 0.8.6 R2 F1: cria `file` somente se nao existe, com conteudo ja completo.
// link() e atomico entre processos: um unico vencedor, sem sobrescrever reserva alheia.
// Falha durante a escrita deixa no maximo o tmp orfao; o recibo nunca nasce parcial.
function createExclusive(file,value) {
  const tmp=file+'.'+random()
  try {
    fs.writeFileSync(tmp,value,{flag:'wx',mode:0o600,flush:true})
    try { fs.linkSync(tmp,file) }
    catch(e) {
      if(e.code==='EEXIST') return false
      if(!['EPERM','EXDEV','ENOTSUP','EOPNOTSUPP'].includes(e.code)) throw e
      // Filesystem sem hardlink: 'wx' direto continua exclusivo entre processos.
      try { fs.writeFileSync(file,value,{flag:'wx',mode:0o600,flush:true}) }
      catch(e2) { if(e2.code==='EEXIST') return false; throw e2 }
    }
    // Deslinka o tmp antes do fsync: janela minima com nlink=2 no recibo.
    try { fs.unlinkSync(tmp) } catch {}
    fsyncDir(file)
    return true
  } finally { try { fs.unlinkSync(tmp) } catch {} }
}
function readLarge(file,max) {
  try {
    check(file)
    if(fs.statSync(file).size > max) fail('INVALID')
    return fs.readFileSync(file,'utf8')
  } catch(e) { if(e.code==='ENOENT') return undefined; throw e }
}
// Exclusao segura best-effort: sobrescreve antes de deslinkar (flash pode reter
// blocos antigos; o objetivo e nao deixar o conteudo legivel no caminho).
function secureDelete(file) {
  try {
    const st=fs.lstatSync(file)
    if(!st.isFile() || st.isSymbolicLink()) return false
    const fd=fs.openSync(file,'r+')
    try { fs.writeSync(fd,Buffer.alloc(st.size)); fs.fsyncSync(fd) } finally { fs.closeSync(fd) }
    fs.unlinkSync(file)
    return true
  } catch { return false }
}
function atomic(file,value) {
  const tmp=file+'.'+random()
  fs.writeFileSync(tmp,value,{flag:'wx',mode:0o600,flush:true})
  fs.renameSync(tmp,file)
  const fd=fs.openSync(path.dirname(file),'r')
  try { fs.fsyncSync(fd) } finally { fs.closeSync(fd) }
}
// Uma conexão por bloqueio. O kernel solta a trava se o processo morrer.
function lock(file) {
  try { fs.closeSync(fs.openSync(file,'wx',0o600)) }
  catch(e) { if(e.code!=='EEXIST') throw e }
  check(file)
  const db=new DatabaseSync(file)
  try {
    db.exec('PRAGMA busy_timeout=0; BEGIN IMMEDIATE')
    return ()=>db.close()
  } catch(e) {
    db.close()
    if(e.errcode!==5) throw e
    return null
  }
}
// 0.8.4.1 · Paralelismo configurável: HELENA_CODEX_PARALELO (1 a 4, padrão 1) vagas de execução no aparelho.
// Com 1, o comportamento é o da 0.8.4: uma execução do Codex por vez em todos os perfis.
function slots() {
  const n=Number(process.env.HELENA_CODEX_PARALELO||1)
  return Number.isInteger(n)&&n>=1&&n<=4?n:1
}
function globalLock(root) {
  for(let i=0;i<slots();i++) {
    const release=lock(root+(i?'/.codex-'+i+'.db':'/.codex.db'))
    if(release) return release
  }
  return null
}
function store(project,profile,home=require('node:os').homedir()) {
  if(!valid(project)||!valid(profile)||!path.isAbsolute(home)) fail('INVALID')
  const root=mkdir(path.join(home,'.helena-083'))
  const dir=mkdir(mkdir(root+'/'+project)+'/'+profile)
  const pair=project+'/'+profile
  const quota=root+'/.quota-'+profile
  const key=dir+'/token'
  function token(create=false) {
    let value=read(key)
    if(value===undefined && create) atomic(key,value=random())
    if(!/^[a-f0-9]{64}$/.test(value)) fail('INVALID')
    return value
  }
  const sign = data=>crypto.createHmac('sha256',token()).update(pair+'|'+data).digest('hex')
  const receipt=id=>dir+'/r-'+crypto.createHash('sha256').update(id).digest('hex')
  return {project,profile,dir,token,sign,
    lock:name=>name==='global'?globalLock(root):lock(dir+'/'+name+'.db'),
    request:()=>read(dir+'/request'),
    send:body=>atomic(dir+'/request',body+':'+sign(body)),
    save(data) {
      const body=JSON.stringify(data)
      atomic(dir+'/ready',JSON.stringify([body,sign(body)]))
    },
    load() {
      const raw=read(dir+'/ready')
      if(!raw) return null
      const [body,mac]=JSON.parse(raw)
      if(sign(body)!==mac) fail('INVALID')
      const v=JSON.parse(body)
      if(!Number.isInteger(v.port)||v.port<1||v.port>65535||!/^[a-f0-9]{24}$/.test(v.instance)) fail('INVALID')
      if(v.versao!==undefined && !/^\d+\.\d+\.\d+(?:\.\d+)?$/.test(v.versao)) fail('INVALID')
      return v
    },
    // Recibo principal continua sendo so a string de status (compatibilidade);
    // hash/notSent vivem no sidecar .meta, sem texto sensivel. Recibo antigo sem
    // sidecar e preservado conservadoramente: nunca retomavel.
    reserve(id,hash) {
      if(!createExclusive(receipt(id),'incerto')) return false
      if(hash) atomic(receipt(id)+'.meta',JSON.stringify({v:2,hash,notSent:false}))
      return true
    },
    exists:id=>read(receipt(id))!==undefined,
    receipt(id) {
      const status=read(receipt(id))
      if(status===undefined) return undefined
      let hash=null,notSent=false
      try {
        const meta=JSON.parse(read(receipt(id)+'.meta')||'null')
        if(meta && meta.v===2) { hash=typeof meta.hash==='string'?meta.hash:null; notSent=meta.notSent===true }
      } catch {}
      return {status,hash,notSent,legacy:hash===null}
    },
    finish(id,status,meta={}) {
      // Sidecar primeiro: crash entre as escritas nunca marca notSent indevido
      // num recibo ja concluido, nem perde o notSent de um pre-envio.
      if(meta.hash) atomic(receipt(id)+'.meta',
        JSON.stringify({v:2,hash:meta.hash,notSent:meta.notSent===true}))
      atomic(receipt(id),status)
    },
    // 0.8.6 R2 F3: retomada explicita pos-reinicio. Transicao atomica sob trava
    // por recibo: so um processo reivindica; exige notSent e hash identico.
    claim(id,hash) {
      const name='r-'+crypto.createHash('sha256').update(id).digest('hex')
      const release=lock(dir+'/'+name+'.db')
      if(!release) return false
      try {
        const current=this.receipt(id)
        if(!current || !current.notSent || !hash || current.hash!==hash) return false
        if(!['falhou','indisponivel','limite','cancelado','incerto'].includes(current.status)) return false
        this.finish(id,'incerto',{hash,notSent:false})
        return true
      } finally { release() }
    },
    // 0.8.6 R3: resposta persistida em sidecar proprio (0600, sem prompt, so
    // hash+instante+resposta), para recuperacao apos reinicio/drop de sessao.
    saveAnswer(id,hash,answer,at=Date.now()) {
      if(typeof answer!=='string' || !answer || answer.length>6000) return false
      atomic(receipt(id)+'.resposta',JSON.stringify({v:3,hash:hash||null,at,answer}))
      return true
    },
    loadAnswer(id) {
      const raw=readLarge(receipt(id)+'.resposta',32768)
      if(raw===undefined) return undefined
      try {
        const v=JSON.parse(raw)
        if(v && v.v===3 && typeof v.answer==='string' && v.answer.length<=6000 &&
           Number.isFinite(v.at) && (v.hash===null || /^[a-f0-9]{64}$/.test(v.hash)))
          return {hash:v.hash,at:v.at,answer:v.answer}
      } catch {}
      return undefined
    },
    // R3: crescimento limitado. Respostas expiram por idade/quantidade; recibos
    // terminais antigos saem com sidecars/trava. Incerto e retomavel (notSent)
    // nunca sao podados: sao a garantia contra duplicidade.
    prune({now=Date.now(),answerRetentionMs=86400000,maxAnswers=512,
           receiptRetentionMs=2592000000,maxReceipts=2000}={}) {
      const groups=new Map()
      for(const name of fs.readdirSync(dir)) {
        const m=/^(r-[a-f0-9]{64})(\.meta|\.resposta|\.db)?$/.exec(name)
        if(!m) continue
        if(!groups.has(m[1])) groups.set(m[1],[])
        groups.get(m[1]).push(name)
      }
      let answersRemoved=0,receiptsRemoved=0
      const answerFiles=[]
      const terminal=[]
      for(const [base,names] of groups) {
        let status,mtime=0
        try { status=read(dir+'/'+base) } catch {}
        for(const name of names) {
          try { mtime=Math.max(mtime,fs.lstatSync(dir+'/'+name).mtimeMs) } catch {}
        }
        if(names.includes(base+'.resposta')) answerFiles.push({base,mtime})
        let notSent=false
        try {
          const meta=JSON.parse(read(dir+'/'+base+'.meta')||'null')
          notSent=meta?.notSent===true
        } catch {}
        if(['concluido','falhou','cancelado','limite','indisponivel'].includes(status) && !notSent)
          terminal.push({base,names,mtime})
      }
      answerFiles.sort((a,b)=>a.mtime-b.mtime)
      for(const {base,mtime} of answerFiles) {
        if(answersRemoved>=100) break
        if(now-mtime>answerRetentionMs || answerFiles.length-answersRemoved>maxAnswers) {
          if(secureDelete(dir+'/'+base+'.resposta')) answersRemoved++
        }
      }
      // Orfaos de crash (sidecar sem recibo, tmp de atomic) tambem expiram.
      for(const name of fs.readdirSync(dir)) {
        if(answersRemoved>=100) break
        const orphan=/^(r-[a-f0-9]{64})(\.meta|\.resposta)$/.exec(name)
        const tmp=/^r-[a-f0-9]{64}(\.(meta|resposta))?\.[a-f0-9]{64}$/.test(name)
        try {
          const age=now-fs.lstatSync(dir+'/'+name).mtimeMs
          if(tmp && age>3600000 && secureDelete(dir+'/'+name)) answersRemoved++
          else if(orphan && !fs.existsSync(dir+'/'+orphan[1]) && age>answerRetentionMs &&
                  secureDelete(dir+'/'+name)) answersRemoved++
        } catch {}
      }
      terminal.sort((a,b)=>a.mtime-b.mtime)
      for(const {base,names,mtime} of terminal) {
        if(receiptsRemoved>=100) break
        // Dupla condicao (idade E quantidade): apagar recibo reabre o ID, entao
        // a janela de idempotencia so encolhe sob pressao real de crescimento.
        if(now-mtime<=receiptRetentionMs || terminal.length-receiptsRemoved<=maxReceipts) continue
        const release=lock(dir+'/'+base+'.db')
        if(!release) continue
        try {
          const status=read(dir+'/'+base)
          let notSent=false
          try { notSent=JSON.parse(read(dir+'/'+base+'.meta')||'null')?.notSent===true } catch {}
          if(!['concluido','falhou','cancelado','limite','indisponivel'].includes(status) || notSent) continue
          for(const name of names) if(name!==base+'.db') secureDelete(dir+'/'+name)
          receiptsRemoved++
        } catch {} finally {
          release()
          secureDelete(dir+'/'+base+'.db')
        }
      }
      return {answersRemoved,receiptsRemoved}
    },
    paused() {
      const v=read(quota)
      if(v!==undefined && v!=='?' && !/^\d{1,15}$/.test(v)) fail('INVALID')
      return v==='?' || (v && Number(v)>Date.now()) ? v : null
    },
    pause:iso=>atomic(quota,iso?String(Date.parse(iso)):'?'),
    resume:()=>atomic(quota,'0')
  }
}

// 0.8.4.1 · Serviço por perfil. Uma chave-mestra privada por perfil (0600, nunca impressa) que só o próprio perfil e o app
// pareado conhecem. Cada projeto recebe um token derivado (HMAC) próprio: o token de A não abre B e não revela a chave.
// A porta é derivada da chave (sem número fixo no código) para o app reencontrar o serviço depois de reinícios.
const Alphabet='0123456789ABCDEFGHJKMNPQRSTVWXYZ'
function profileStore(profile,home=require('node:os').homedir()) {
  if(!valid(profile)||!path.isAbsolute(home)) fail('INVALID')
  const root=mkdir(path.join(home,'.helena-083'))
  // '.perfis' não colide com projetos: IDs de projeto não aceitam ponto.
  const dir=mkdir(mkdir(root+'/.perfis')+'/'+profile)
  const quota=root+'/.quota-'+profile
  const key=dir+'/chave'
  function master(create=false) {
    let value=read(key)
    if(value===undefined && create) atomic(key,value=random())
    if(!/^[a-f0-9]{64}$/.test(value)) fail('INVALID')
    return value
  }
  const hmac=(label,data)=>crypto.createHmac('sha256',Buffer.from(master(),'hex')).update(label+'|'+profile+'|'+data).digest()
  const sign=data=>hmac('helena-controle-v1',data).toString('hex')
  return {profile,project:'perfil',dir,master,sign,
    hasKey:()=>read(key)!==undefined,
    projectToken:project=>{
      if(!valid(project)) fail('INVALID')
      return hmac('helena-projeto-v1',project).toString('hex')
    },
    hello:(project,c,instance)=>hmac('helena-ola-v1',project+'|'+c+'|'+instance).toString('hex'),
    ports:()=>[0,1,2,3].map(k=>20000+hmac('helena-porta-v1',String(k)).readUInt32BE(0)%40000),
    lock:name=>name==='global'?globalLock(root):lock(dir+'/'+name+'.db'),
    request:()=>read(dir+'/request'),
    send:body=>atomic(dir+'/request',body+':'+sign(body)),
    save(data) {
      const body=JSON.stringify(data)
      atomic(dir+'/ready',JSON.stringify([body,sign(body)]))
    },
    load() {
      const raw=read(dir+'/ready')
      if(!raw) return null
      const [body,mac]=JSON.parse(raw)
      if(sign(body)!==mac) fail('INVALID')
      const v=JSON.parse(body)
      if(!Number.isInteger(v.port)||v.port<1||v.port>65535||!/^[a-f0-9]{24}$/.test(v.instance)) fail('INVALID')
      if(v.versao!==undefined && !/^\d+\.\d+\.\d+(?:\.\d+)?$/.test(v.versao)) fail('INVALID')
      if(v.codigo!==undefined && !/^\d{4,5}-[0-9A-Z]{5}-[0-9A-Z]{5}$/.test(v.codigo)) fail('INVALID')
      return v
    },
    paused() {
      const v=read(quota)
      if(v!==undefined && v!=='?' && !/^\d{1,15}$/.test(v)) fail('INVALID')
      return v==='?' || (v && Number(v)>Date.now()) ? v : null
    },
    pause:iso=>atomic(quota,iso?String(Date.parse(iso)):'?'),
    resume:()=>atomic(quota,'0')
  }
}
// Código de pareamento: 10 símbolos (50 bits), uso único, 5 minutos, 3 tentativas. Não é a chave-mestra.
function pairingCode() {
  const bytes=crypto.randomBytes(10)
  return [...bytes].map(b=>Alphabet[b&31]).join('')
}
function normalizeCode(text) {
  return String(text).toUpperCase().replace(/[\s-]/g,'').replace(/O/g,'0').replace(/[IL]/g,'1')
}
module.exports={store,profileStore,pairingCode,normalizeCode,valid,fail}
