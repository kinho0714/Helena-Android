// Regression harness for the exact Transcript and findResult template in MediaScripts.
const fs=require('node:fs'), path=require('node:path'), vm=require('node:vm'), assert=require('node:assert/strict')
const kt=fs.readFileSync(path.join(__dirname,'../app/src/main/java/br/com/helena/MediaScripts.kt'),'utf8')
const template=key=>kt.split(key)[1].split('"""')[1]
const body=template('fun findResult(')
 .replace('$Transcript',()=>template('private const val Transcript'))
 .replace('${JSONObject.quote(prompt)}','"Foto do lago"').replace('${JSONObject.quote(requestId)}','"req1"')
 .replaceAll('$video','false').replaceAll('$maxBytes','500000')
const script=template('private fun onChatGpt(').replace('$body',()=>body)
const turn=(text,id,button=false)=>({
 getAttribute:key=>({'data-message-author-role':'user','data-message-id':id}[key]),
 closest:q=>button && q.includes('button')?{}:null,
 matches:()=>false,querySelectorAll:()=>[],querySelector:()=>null,
 innerText:text,textContent:text,cloneNode(){return this}
})
function collect(turns,n=0,prev=null){
 const window={__helenaSubmitted:{id:'req1',previous:prev,userCount:n}}
 const document={querySelector:()=>null,querySelectorAll:q=>q.startsWith('header')?[]:turns}
 return vm.runInNewContext(script,{document,window,location:{protocol:'https:',hostname:'chatgpt.com'}},{timeout:500})
}
const sent=turn('Foto do lago','2'), old=turn('Foto do lago','1')
assert.equal(collect([]),'wait')
assert.equal(collect([turn('Foto do lago','1',true)]),'wait')
assert.equal(collect([turn('sugestão qualquer','1')]),'wait')
assert.equal(collect([old],1,'1'),'wait')
assert.equal(collect([sent]),'posted')
assert.equal(collect([old,sent],1,'1'),'posted')
console.log('6 simulated transcript checks passed')
