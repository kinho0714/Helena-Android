'use strict'
const http = require('node:http')

// Sem proxy, DNS, redirects, ferramentas, histórico ou credenciais do MCP.
function executor(port, model) {
  if (!Number.isInteger(port) || port < 1 || port > 65535 ||
      typeof model !== 'string' || !/^[\w./:-]{1,120}$/.test(model)) throw Error('Configuração inválida')
  return (text, signal) => new Promise((resolve, reject) => {
    const body = JSON.stringify({model, stream:false, max_tokens:700,
      messages:[{role:'user', content:text}]})
    const fail = () => reject(Error('incerto'))
    const req = http.request({hostname:'127.0.0.1', port, agent:false, signal,
      method:'POST', path:'/v1/chat/completions',
      headers:{'Content-Type':'application/json','Content-Length':Buffer.byteLength(body)}}, res => {
      res.on('error', fail)
      if (res.statusCode !== 200) {
        res.destroy()
        return fail()
      }
      const chunks = []
      let size = 0
      res.on('data', chunk => {
        if ((size += chunk.length) > 65536) { res.destroy(); return fail() }
        chunks.push(chunk)
      })
      res.on('end', () => {
        try {
          const choice = JSON.parse(new TextDecoder('utf8',{fatal:true}).decode(Buffer.concat(chunks))).choices[0]
          const value = choice.message.content
          if (choice.finish_reason !== 'stop' || choice.message.tool_calls?.length ||
              typeof value !== 'string' || !value.trim() || value.length > 3000) return fail()
          resolve(value)
        } catch { fail() }
      })
    })
    req.on('error', e => e.code === 'ECONNREFUSED' ? reject(Error('indisponivel')) : fail())
    req.end(body)
  })
}
module.exports = executor
