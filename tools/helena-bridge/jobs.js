'use strict'
const {createHash} = require('node:crypto')
const field = maxLength => ({type:'string',minLength:1,maxLength})
const texto = field(3000)
const tarefa = {...field(64),description:'ID único de 1 a 64 letras ASCII, números, _ ou -'}
const result = (text, structuredContent) => ({isError:!structuredContent,content:[{type:'text',text}],
  ...(structuredContent && {structuredContent})})

module.exports = function jobs(target, run, timeout=90000, retention=600000, mode, options={}) {
  const records = new Map()
  const queue = []
  let active
  // 0.8.6 R2 F4: quarentena limitada de execucoes que ignoram abort.
  const quarantineGraceMs = Number.isInteger(options.quarantineGraceMs) ? options.quarantineGraceMs : 200
  let quarantined = 0
  const destino = {...field(100),enum:[target],description:target}
  function tool(name,description,properties,readOnlyHint) {
    const outputs = name==='estado_codex' ? Object.fromEntries(
      ['perfil','autenticado','cota','usadoPercentual','reinicioEm','observadoEm','origem','restrito']
      .map(k=>[k,{type:k==='usadoPercentual'?'number':k==='restrito'?'boolean':'string'}])) : name === "simular" ? {palavras:{type:"integer"},caracteres:{type:"integer"}} :
      {tarefa:{type:"string"},situacao:{type:"string"},pronto:{type:"boolean"}}
    return {name,description,inputSchema:{type:'object',properties,required:Object.keys(properties),
      additionalProperties:false},outputSchema:{type:"object",properties:outputs},
      annotations:{readOnlyHint,destructiveHint:name==='cancelar',openWorldHint:!!mode && name!=="simular" && name!=="recuperar"}}
  }
  const tools = [
    tool('simular','Simulação local sem IA. Conta palavras e pontos de código.',{destino,texto},true),
    tool('iniciar',mode?'Codex na nuvem, perfil '+mode.store.profile+'. Pode consumir a assinatura.':'Enviar texto aprovado ao executor local. Guarde o ID antes de enviar.',{destino,tarefa,texto},false),
    tool('consultar','Consultar andamento e obter resposta sem reenviar.',{destino,tarefa},true),
    tool('cancelar','Retirar da fila ou interromper a conexão. Execução remota pode continuar.',{destino,tarefa},false)
  ]
  if(mode) tools.push(tool('estado_codex','Consultar autenticação e cota do perfil '+mode.store.profile,{destino},true))
  // R3: recuperacao somente-leitura da resposta persistida, sem reexecutar.
  // consultar/iniciar mantem a semantica anterior (sessao/CHECK); recuperar e o
  // caminho explicito pos-reinicio/drop para o mesmo projeto+perfil autenticado.
  if(mode) tools.push(tool('recuperar','Recuperar resposta persistida da tarefa sem reenviar.',{destino,tarefa},true))
  function error(code,id,status='falhou',note='') {
    const out=result('HELENA:'+code+' '+status+' '+note)
    if(id) out.structuredContent={tarefa:id,situacao:status,pronto:false}
    return out
  }
  function finish(job, status, answer,code,notSent) {
    // AUD-COD-06: falha certamente pre-envio nao queima o ID para sempre.
    job.notSent = notSent === true
    job.code=code
    if(mode && status==='concluido' && typeof answer==='string' && mode.store.saveAnswer) {
      // Resposta antes do status: crash entre as escritas deixa recibo incerto
      // com resposta recuperavel, nunca concluido sem resposta. Falha ao
      // persistir nao promete recuperacao: vira incerto, como falha de recibo.
      try {
        if(!mode.store.saveAnswer(job.id,job.hash,answer)) throw new Error('resposta nao persistida')
      } catch { status='incerto'; answer=undefined; job.code='INTERNAL' }
    }
    if(mode) {
      try { mode.store.finish(job.id,status,{hash:job.hash,notSent:job.notSent}) }
      catch { status='incerto'; answer=undefined; job.code='INTERNAL' }
    }
    job.status = status
    job.answer = answer
    job.until = Date.now()+retention
    delete job.text
  }
  function releaseSlot(j) {
    if (active === j) { active = undefined; pump() }
  }
  // F4: apos abort, espera curta pelo settle; se o executor ignora, a vaga e
  // liberada com no maximo 1 execucao em quarentena (retorno tardio descartado
  // pelo status terminal). O lock global do mode continua limitando o Codex.
  function quarantine(j) {
    const timer = setTimeout(() => {
      if (j.settled || active !== j || quarantined >= 1) return
      quarantined++
      j.quarantined = true
      releaseSlot(j)
    }, quarantineGraceMs)
    timer.unref?.()
  }
  function pump() {
    if (active || !queue.length) return
    const j = active = queue.shift()
    if(!mode) { j.status = 'executando'; j.started = true }
    const controller = j.controller = new AbortController()
    const timer = setTimeout(() => {
      if (!j.until) {
        // F2: timeout antes de started() e comprovadamente pre-envio.
        if (j.started) finish(j,'incerto',undefined,'TIMEOUT')
        else finish(j,'incerto',undefined,'TIMEOUT',true)
      }
      controller.abort()
      quarantine(j)
    },timeout)
    // Contrato do executor: started() marca o ponto de envio. Antes dele, nada
    // pode ter sido transmitido; e o que torna timeout/cancelamento pre-inicio
    // comprovadamente nao enviados e retomaveis.
    Promise.resolve().then(() => {
      if (!controller.signal.aborted) return run(j.text,controller.signal,j.id,()=>{if(!j.until){j.started=true;j.status='executando'}})
    }).then(answer => {
      if (j.status === 'executando') finish(j,'concluido',answer)
      else if (mode && j.started && typeof answer==='string' && mode.store.saveAnswer) {
        // R3: resposta tardia (timeout/cancelamento apos inicio) fica persistida
        // para recuperar, sem mudar o status terminal nem entregar sozinha.
        try { mode.store.saveAnswer(j.id,j.hash,answer) } catch {}
      }
    },e => {
      if(j.until) return
      if(!mode) return finish(j,e.message === 'indisponivel' ? 'indisponivel' : 'incerto',undefined,'INTERNAL')
      const code=mode.known.has(e?.code)?e.code:'INTERNAL'
      const status=e?.uncertain===true ? 'incerto' : code==='LIMIT' ? 'limite' :
        ['NOT_INSTALLED','UNSUPPORTED','BUSY'].includes(code) ? 'indisponivel' :
        code==='CANCELLED' && e?.uncertain===false ? 'cancelado' :
        code==='LOGIN_REQUIRED'||e?.uncertain===false ? 'falhou' : 'incerto'
      // F2: erro sem uncertain de caminho pre-inicio tambem e pre-envio comprovado.
      finish(j,status,undefined,code,e?.uncertain===false || (!j.started && e?.uncertain!==true))
    }).finally(() => {
      clearTimeout(timer)
      delete j.controller
      j.settled = true
      if (j.quarantined) { quarantined--; j.quarantined = false }
      releaseSlot(j)
      // Vaga de quarentena liberada: job ativo ja terminal e travado pode sair.
      if (active && active.until && !active.settled) quarantine(active)
    })
  }
  function cancel(j) {
    if (j.status === 'fila') {
      if(j===active) { j.controller.abort(); quarantine(j) }
      else queue.splice(queue.indexOf(j),1)
      // F2: nunca chamou started(): comprovadamente nao enviado, retomavel
      // apenas por novo iniciar explicito (nunca reativa sozinho).
      finish(j,'cancelado',undefined,undefined,!j.started)
    } else if (j.status === 'executando') {
      finish(j,'incerto',undefined,'CANCELLED')
      j.controller.abort()
      quarantine(j)
    }
  }
  let lastPrune = 0
  function sweep() {
    const now = Date.now()
    if (mode?.store.prune && now-lastPrune>=3600000) {
      lastPrune = now
      try { mode.store.prune(options.prune) } catch {}
    }
    for (const j of [...records.values()]) if (j.until && j.until <= now) {
      delete j.answer
      j.status = 'expirado'
      delete j.until
      // AUD-COD-04: retencao separada da admissao. Registro expirado so sai da
      // memoria quando o recibo persistente cobre a idempotencia (reuso -> CHECK,
      // nunca reexecuta). Sem recibo, fica tombstone enxuto (hash+status) p/ CONFLICT.
      if (mode) {
        try { if (mode.store.exists(j.id)) records.delete(j.id) } catch { /* mantem: fail-closed */ }
      }
      // Sem recibo: tombstone mantem sessao+hash (CONFLICT e isolamento preservados).
    }
    // Teto de retencao: no maximo 512 respostas terminais retidas; expira as mais
    // antigas primeiro. Ativa/fila nunca sao despejadas e admissao nao depende disto.
    let retained = [...records.values()].filter(j => j.until && j.answer !== undefined)
    while (retained.length > 512) {
      const j = retained.shift()
      delete j.answer
      j.status = 'expirado'
      delete j.until
      if (mode) { try { if (mode.store.exists(j.id)) records.delete(j.id) } catch { /* mantem */ } }
    }
  }
  function drop(session) {
    for (const j of records.values()) if (j.session === session) {
      cancel(j)
      delete j.answer
      delete j.session
    }
  }
  function call(session,name,args) {
    sweep()
    const schema = tools.find(t=>t.name===name)?.inputSchema
    if (!schema || !args || typeof args !== 'object' || Array.isArray(args) ||
        Object.keys(args).length !== schema.required.length ||
        schema.required.some(k=>typeof args[k] !== 'string' || !args[k].trim() ||
          args[k].length > schema.properties[k].maxLength) || args.destino !== target ||
        (schema.properties.tarefa && !/^[\w-]+$/.test(args.tarefa))) return error('INVALID')
    const {texto,tarefa} = args
    if (name === 'simular') {
      const palavras = texto.trim().split(/\s+/).length
      const caracteres = [...texto].length
      return result('Simulação local sem IA. Palavras '+palavras+', caracteres '+caracteres,{palavras,caracteres})
    }
    if(name==='estado_codex') return mode.status().then(v=>result('Perfil '+v.perfil+' · '+v.autenticado+' · '+v.cota+(v.reinicioEm?' · '+v.reinicioEm:''),v))
    if (name === 'recuperar') {
      const j0 = records.get(tarefa)
      if (j0 && j0.session === session && j0.answer !== undefined)
        return result(j0.answer,{tarefa,situacao:j0.status,pronto:j0.status==='concluido'})
      try {
        const receipt = mode.store.receipt ? mode.store.receipt(tarefa) : undefined
        const saved = mode.store.loadAnswer ? mode.store.loadAnswer(tarefa) : undefined
        const maxAge = options.prune?.answerRetentionMs ?? 86400000
        if (receipt && saved && receipt.hash && saved.hash && receipt.hash===saved.hash &&
            Date.now()-saved.at<=maxAge)
          return result(saved.answer,{tarefa,situacao:receipt.status,pronto:receipt.status==='concluido'})
      } catch {}
      return error('CHECK',tarefa,'incerto','Sem resposta persistida. Não reenvie.')
    }
    let j = records.get(tarefa)
    const hash = name === 'iniciar'
      ? createHash('sha256').update(JSON.stringify(texto)).digest('hex') : undefined
    // F3: sem registro em memoria, o recibo decide. Retomada explicita so com
    // notSent comprovado e hash identico, reivindicada atomicamente (claim).
    let resumeClaim = false
    if(!j && mode) {
      let receipt
      try {
        receipt = mode.store.receipt ? mode.store.receipt(tarefa)
          : mode.store.exists(tarefa) ? {status:'incerto',hash:null,notSent:false} : undefined
      } catch { return error('CHECK',tarefa,'incerto','Conferência manual. Não reenvie.') }
      if (receipt) {
        if (name === 'iniciar' && receipt.notSent && receipt.hash && receipt.hash !== hash)
          return error('CONFLICT',tarefa)
        if (name === 'iniciar' && receipt.notSent && receipt.hash === hash && mode.store.claim)
          resumeClaim = true
        else return error('CHECK',tarefa,'incerto','Conferência manual. Não reenvie.')
      }
    }
    if (j && j.session !== session) return error('CHECK',tarefa,'incerto')
    if (name === 'iniciar') {
      if (!run) return error('NOT_INSTALLED',tarefa,'indisponivel')
      if (j && j.hash !== hash) return error('CONFLICT',tarefa)
      // AUD-COD-06: terminal pre-envio (notSent) pode ser reenfileirado com mesmo
      // ID+hash+sessao; incerto nunca. Recibo volta a 'incerto' antes de enfileirar.
      const retryPreSend = j && j.notSent && ['falhou','indisponivel','limite','cancelado','incerto'].includes(j.status)
      if (!j || retryPreSend) {
        // AUD-COD-04: admissao so por saturacao temporaria da fila, antes de reservar.
        if (queue.length >= 8) return error('BUSY',tarefa,'indisponivel')
        if(mode?.problem) return error(mode.problem,tarefa,mode.problem==='LOGIN_REQUIRED'?'falhou':'indisponivel')
        if(mode?.store.paused()) return error('LIMIT',tarefa,'limite')
        // F1/F3: reserva atomica nova ou reivindicacao atomica da retomada.
        // Perder a disputa = CHECK, nunca segundo envio.
        try {
          if(mode && resumeClaim && !mode.store.claim(tarefa,hash)) return error('CHECK',tarefa,'incerto')
          if(mode && !resumeClaim && retryPreSend && mode.store.claim && !mode.store.claim(tarefa,hash))
            return error('CHECK',tarefa,'incerto')
          if(mode && !resumeClaim && !retryPreSend && !mode.store.reserve(tarefa,hash)) return error('CHECK',tarefa,'incerto')
        } catch { return error('CHECK',tarefa,'incerto','Conferência manual. Não reenvie.') }
        if(mode && retryPreSend && !mode.store.claim) { try { mode.store.finish(tarefa,'incerto',{hash,notSent:false}) } catch { return error('CHECK',tarefa,'incerto') } }
        j = {id:tarefa,session,hash,text:texto,status:'fila'}
        records.set(tarefa,j)
        queue.push(j)
        pump()
      }
    }
    if (!j) return error('CHECK',tarefa,'incerto')
    if (name === 'cancelar') cancel(j)
    const situacao = j.status
    const ok = ['fila','executando','concluido','cancelado'].includes(situacao)
    if(!ok) {
      if(situacao==='expirado') return error('CHECK',tarefa,'incerto','expirado')
      const pause=j.code==='LIMIT' && mode?.store.paused()
      return error(j.code||'CHECK',tarefa,situacao,pause && pause!=='?' ? new Date(Number(pause)).toISOString() : 'Confira antes de reenviar.')
    }
    return result(j.answer ?? situacao,{tarefa,situacao,pronto:situacao==='concluido'})
  }
  return {tools,call,drop,sweep}
}
