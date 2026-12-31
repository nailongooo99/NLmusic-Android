'use strict';
const assert = require('node:assert/strict'), fs = require('node:fs'), vm = require('node:vm');
const posts = [], calls = [];
const ctx = vm.createContext({
  crypto: require('node:crypto').webcrypto, TextEncoder, TextDecoder, Uint8Array, Promise, Date, Math,
  btoa:s=>Buffer.from(s,'binary').toString('base64'), atob:s=>Buffer.from(s,'base64').toString('binary'),
  addEventListener:()=>{}, NailongJsBridge:{post:(action,raw)=>posts.push({action,raw})},
});
vm.runInContext(fs.readFileSync('app/src/main/assets/lx-user-api-bridge.js','utf8'),ctx);
(async()=>{
  const cancels = [];
  for(let i=0;i<12;i++) cancels.push(ctx.lx.request('https://fixture.invalid/'+i, {method:'POST',form:{i}}, (err,resp,body)=>calls.push([i,err,resp,body])));
  const requests=posts.filter(p=>p.action==='http').map(p=>JSON.parse(p.raw));
  assert.equal(requests.length,12); assert.equal(new Set(requests.map(r=>r.requestKey)).size,12);
  cancels[1](); cancels[7].abort();
  for(let i=0;i<12;i++){
    const payload=i===2?{statusCode:200,body:[1,2]}:i===3?{statusCode:204,body:''}:i===4?{statusCode:429,body:'slow',headers:{'retry-after':'5'},failureCode:'HTTP_RATE_LIMITED'}:{statusCode:200,body:'ok'};
    ctx.__nailongHttpResponse(requests[i].requestKey,payload);
    ctx.__nailongHttpResponse(requests[i].requestKey,payload);
  }
  assert.equal(calls.length,10); assert.equal(calls.find(x=>x[0]===2)[3].length,2);
  assert.equal(calls.find(x=>x[0]===3)[3],'');
  assert.equal(calls.find(x=>x[0]===4)[2].headers['retry-after'],'5');
  assert.equal(calls.find(x=>x[0]===4)[2].failureCode,'HTTP_RATE_LIMITED');
  let overflow=0;
  for(let i=0;i<34;i++)ctx.lx.request('https://fixture.invalid/more',{},err=>{if(err?.message==='HTTP_QUEUE_FULL')overflow++});
  await Promise.resolve(); assert.equal(overflow,2);
  let invalid=0; const bad=ctx.lx.request('file:///private',{},()=>invalid++); bad.abort(); await Promise.resolve(); assert.equal(invalid,0);
  console.log('PASS 12 parallel JS callbacks, cancellation, duplicate suppression, arrays/empty/429 and bounded admission');
})().catch(e=>{console.error(e);process.exitCode=1});
