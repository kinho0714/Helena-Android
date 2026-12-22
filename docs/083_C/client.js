'use strict'
const assert=require('node:assert/strict')
const sleep=require('node:timers/promises').setTimeout
async function connect(info,token) {
  const headers={'Content-Type':'application/json',Accept:'application/json, text/event-stream',Authorization:'Bearer '+token}
  let seq=0
  async function rpc(method,params,extra={}) {
    const id=method.startsWith('notifications/')?undefined:++seq
    const res=await fetch(info.url,{method:'POST',headers:{...headers,...extra},redirect:'error',
      signal:AbortSignal.timeout(8000),body:JSON.stringify({jsonrpc:'2.0',method,params,id})})
    if(res.status===202) return
    if(res.status!==200) throw Error('HTTP '+res.status)
    if(method==='initialize') headers['MCP-Session-Id']=res.headers.get('mcp-session-id')
    const msg=await res.json()
    assert.equal(msg.id,id)
    return msg.result
  }
  const init=await rpc('initialize',{protocolVersion:'2025-11-25',capabilities:{},clientInfo:{name:'teste',version:'1'}})
  headers['MCP-Protocol-Version']=init.protocolVersion
  await rpc('notifications/initialized')
  const {tools}=await rpc('tools/list')
  assert.equal(tools.length,6)
  assert.equal(tools.find(t=>t.name==='iniciar').annotations.openWorldHint,true)
  const call=(name,tarefa,texto)=>rpc('tools/call',{name,arguments:{destino:info.destino,tarefa,texto}})
  async function final(id) {
    for(let i=0;i<120;i++) {
      const r=await call('consultar',id)
      if(!['fila','executando'].includes(r.structuredContent?.situacao)) return r
      await sleep(50)
    }
    throw Error('Sem conclusão')
  }
  return {rpc,call,final}
}
module.exports=connect
