const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const assert = require('node:assert/strict');
const raw = fs.readFileSync(path.join(__dirname, '../app/src/main/java/br/com/helena/TabDownloadScript.kt'), 'utf8');
const script = raw.match(/val install = """([\s\S]*?)"""/)[1]
  .replaceAll('$Bridge','laCremeDownloads').replaceAll('$MaxWebBlobBytes',String(128*1024*1024));
const wrapper = raw.match(/private fun entry[\s\S]*?= """([\s\S]*?)"""/)[1];
const metadata = raw.match(/fun metadata[\s\S]*?entry\(id, """([\s\S]*?)"""\)/)[1];
const chunk = raw.match(/fun chunk[\s\S]*?entry\(id, """([\s\S]*?)"""\)/)[1];
function sleepTick() { return new Promise(resolve => setImmediate(resolve)); }
async function simulate(name,mime,bytes) {
  let click, fetches = 0;
  const messages=[], timers=[];
  const window = {laCremeDownloads:{postMessage:text=>messages.push(JSON.parse(text))}};
  window.top=window;
  class Link {
    constructor() { this.href='blob:https://chatgpt.com/generated'; this.download=name; }
    hasAttribute(key) { return key==='download'; }
    click() { throw Error('The file click should be captured'); }
  }
  const context = vm.createContext({
    window, AbortController, Blob, HTMLAnchorElement:Link, URL, performance:{now:()=>20}, crypto:{randomUUID:()=>String(fetches+1)},
    location:{origin:'https://chatgpt.com'}, document:{addEventListener:(_, fn)=>{click=fn;}},
    setTimeout:(fn,ms)=>timers.push([fn,ms]), fetch:async()=>{ fetches++; return new Response(bytes,{headers:{'content-type':mime}}); },
    FileReader:class { readAsDataURL(blob) { blob.arrayBuffer().then(b=>{
        this.result='data:application/octet-stream;base64,'+Buffer.from(b).toString('base64');
        this.onload();
    }); } }
  });
  vm.runInContext(script,context);
  const button = {closest:q=>q==='a[href]'?null:button,hasAttribute:()=>false,
      getAttribute:k=>k==='aria-label'?'Baixar arquivo':null};
  click({target:button,isTrusted:false});
  assert.equal(messages.length,0);
  click({target:button,isTrusted:true});
  assert.deepEqual(messages.shift(),{event:'prepare'});
  const link=new Link(); link.click(); link.click();
  assert.equal(fetches,1);
  assert.deepEqual(messages.shift(),{id:'1',name});
  const run = (body) => vm.runInContext(wrapper.replace('${JSONObject.quote(id)}','"1"').replace('$body',body),context);
  await sleepTick(); run(metadata); await sleepTick();
  assert.deepEqual(JSON.parse(run(metadata)),{size:bytes.length,type:mime});
  const read=chunk.replaceAll('$start','0').replaceAll('$end',String(bytes.length));
  assert.equal(run(read),'wait');
  await sleepTick();
  assert.deepEqual(Buffer.from(run(read),'base64'),bytes);
  window.__lcDownloads.transfers.clear();
  link.click(); assert.equal(fetches,2);
  timers.filter(([,ms])=>ms===12000).at(-1)[0]();
  link.click(); assert.equal(fetches,3);
  console.log(name, 'start, duplicate suppression, bytes, and retry verified');
}
(async()=>{
  await simulate('sprite.png','image/png',Buffer.from([137,80,78,71,13,10,26,10]));
  await simulate('projeto.zip','application/zip',Buffer.from([80,75,3,4,8,1]));
  await simulate('build.apk','application/vnd.android.package-archive',Buffer.from([80,75,3,4,255,0]));
  await simulate('anuncio.mp4','video/mp4',Buffer.from([0,0,0,20,102,116,121,112,105,115,111,109]));
})().catch(e=>{console.error(e);process.exitCode=1;});
