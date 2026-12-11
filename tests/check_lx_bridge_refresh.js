#!/usr/bin/env node
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const { webcrypto } = require('node:crypto');
const bridge = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/lx-user-api-bridge.js'), 'utf8');
const flush = () => new Promise(resolve => setImmediate(resolve));
function engine(rawScript) {
  const posts = [], listeners = {};
  const ctx = vm.createContext({
    __nailongScriptInfo: {name: 'fixture', version:'2.0'},
    __nailongRawScript: rawScript,
    crypto:webcrypto, TextEncoder, TextDecoder, Uint8Array, Promise, Date, Math,
    NailongJsBridge:{post:(action,raw)=>posts.push({action,raw:String(raw)}),md5:()=>'',aesEncrypt:()=>'',rsaEncrypt:()=>''},
    btoa:s=>Buffer.from(s,'binary').toString('base64'),
    atob:s=>Buffer.from(s,'base64').toString('binary'),
    addEventListener:(name,handler)=>{listeners[name]=handler},
  });
  vm.runInContext(bridge,ctx);
  vm.runInContext('__nailongRunScript()',ctx);
  return {ctx,posts,listeners};
}
const fixture = version => `
lx.on(lx.EVENT_NAMES.request,function({source,action,info}) {
  if(this !== lx || source!=='tx' || action!=='musicUrl'||info.musicInfo.songmid!=='track') throw Error('bad LX request context');
  return 'https://music.example/${version}.mp3';
});
lx.send(lx.EVENT_NAMES.inited,{sources:{tx:{type:'music',actions:['musicUrl'],qualitys:['320k']}}});
`;
(async()=>{
  for (const version of ['old','new']) {
    const raw = fixture(version);
    const {ctx,posts,listeners} = engine(raw);
    assert.equal(ctx.lx.currentScriptInfo.rawScript,raw);
    assert.equal(ctx.__nailongRunScript,undefined);
    assert.equal(posts.filter(p=>p.action==='inited').length,1);
    ctx.__nailongMusicUrl('lookup','tx',{songmid:'track'},'320k');
    await flush();
    assert.equal(JSON.parse(posts.find(p=>p.action==='musicUrl').raw).url,`https://music.example/${version}.mp3`);
    let n=0;
    const cancel=ctx.lx.request('https://api.example/fixture',{},()=>{n++});
    const request=JSON.parse(posts.find(p=>p.action==='http').raw);
    assert.equal(cancel.aborted,false);
    cancel.abort(); cancel();
    assert.equal(cancel.aborted,true);
    ctx.__nailongHttpResponse(request.requestKey,{statusCode:200,body:'ignored'});
    assert.equal(n,0);
    assert.equal(posts.filter(p=>p.action==='cancel').length,1);
    ctx.lx.request('https://api.example/status',{},(err,response,body)=>{
      assert.equal(err,null); assert.equal(response.statusCode,403); assert.equal(response.ok,false);
      assert.equal(response.url,'https://api.example/status'); assert.equal(body,'not permitted'); n++;
    });
    const status=JSON.parse(posts.filter(p=>p.action==='http').at(-1).raw);
    for(let i=0;i<2;i++)ctx.__nailongHttpResponse(status.requestKey,{statusCode:403,url:'https://api.example/status',body:'not permitted'});
    assert.equal(n,1);
    listeners.unhandledrejection({reason:new Error('fixture rejection')});
    assert.ok(posts.some(p=>p.action==='scriptError'&&p.raw.includes('fixture rejection')));
  }
  const bad=engine('function {');
  assert.ok(bad.posts.some(p=>p.action==='scriptError'));
  assert.ok(!bad.posts.some(p=>p.action==='inited'));
  const good=engine(fixture('ok'));
  let large=false;
  good.ctx.lx.request('https://api.example/large',{body:'x'.repeat(2000001)},(err)=>{
    assert.ok(err); large=true;
  });
  await flush();
  assert.ok(large);
  assert.ok(!good.posts.some(p=>p.action==='http'));
  console.log('PASS LX raw script, new script instance, callback this, cancel/duplicate response, HTTP status, syntax/rejection, oversized request fixtures');
})().catch(err=>{console.error(err);process.exitCode=1});
