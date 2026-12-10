// Offline tests of the copied myMusic verification host. No network or real credentials.
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const vm = require('node:vm');
const dir = path.join(__dirname, '..', 'app/src/main/assets/soda/security');
const expected = {
  "bdms.js": "dd918a8d2028d68b47407e205eae01d9d674daa51013bc6c5efc0573e4b0a8e0",
  "react.js": "229bbf4d0e7488209564152c6723497f1ac3934136ca1684233d2fa88fa4146f",
  "react-dom.js": "9db33292007ab6c38527b39d5663e976a305564e19b2a5a8713ea2b2c00f505d",
  "sdk-glue.js": "42f03c3d8f25c3b4f8c499b456999377b1a9d7c5238a0a95d252d6a64ae91b13",
  "security_host.html": "6ccd76ea5e9a7f65c923015927aecdb7d31715731a1f239962c3f698c022b6cf",
  "soda_verify.html": "5cbd2d637a9024d0504085a08fb9f180fc21d8e98fdd357f79e606f65c78c314"
};
for (const [name, hash] of Object.entries(expected)) {
  const buf = fs.readFileSync(path.join(dir, name));
  assert.equal(crypto.createHash('sha256').update(buf).digest('hex'), hash, name);
  if (name.endsWith('.js')) new vm.Script(buf.toString('utf8'), {filename: name});
  else {
    for (const [_, code] of buf.toString('utf8').matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/gi)) {
      if (code.trim()) new vm.Script(code, {filename: name});
    }
  }
}
const html = fs.readFileSync(path.join(dir, 'soda_verify.html'), 'utf8');
const inline = [...html.matchAll(/<script\b[^>]*>([\s\S]*?)<\/script>/gi)]
  .map(m => m[1]).filter(s => s.trim());
function harness(outcome, loadFailure=false) {
  const completions = [];
  const inserted = [];
  const requests = [];
  const sdkCalls = [];
  class MockXHR {
    open() {}
    setRequestHeader() {}
    send() { throw new Error('unexpected real request'); }
  }
  const status = {style:{}};
  const box = {
    URL, URLSearchParams, XMLHttpRequest:MockXHR,
    location:{href:'https://api.qishui.com/'},
    fetch() { throw new Error('unexpected network request'); },
    document:{
      getElementById: () => status,
      createElement: () => ({}),
      head:{appendChild(script) {
        inserted.push(script.src);
        if (loadFailure) return script.onerror();
        box.ucWebSecondVerify = opts => {
          sdkCalls.push(opts);
          opts.verifyFinishCallback({status: outcome, message: 'mock fixture'});
        };
        script.onload();
      }}
    },
    _SdkGlueInit: () => {},
    __qishuiAndroidVerify:{complete(ok, message) { completions.push({ok, message}); }}
  };
  box.window=box;
  vm.createContext(box);
  inline.forEach(code=>vm.runInContext(code,box));
  return {box, completions, inserted, requests, sdkCalls};
}
async function main() {
  const decision={url:'https://api.qishui.com/mock-verify.js',
    verify_portrait_id:'TEST_ONLY',event_params:{verify_reason:'test',verify_scene:'login'}};
  let h=harness(true);
  await h.box.__runSecondVerify(decision,{generalParams:{aid:'386088'}});
  assert.equal(h.completions.length,1);
  assert.equal(h.completions[0].ok,true);
  assert.equal(h.sdkCalls.length,1);
  assert.equal(h.sdkCalls[0].generalParams.aid,'386088');
  assert.ok(h.inserted[0].startsWith('https://api.qishui.com/mock-verify.js?'));
  h=harness(false);
  await h.box.__runSecondVerify(decision,{generalParams:{}});
  assert.equal(h.completions[0].ok,false);
  h=harness(true);
  await h.box.__runSecondVerify({},{generalParams:{}});
  assert.equal(h.completions[0].ok,false);
  h=harness(true,true);
  await h.box.__runSecondVerify(decision,{generalParams:{}});
  assert.equal(h.completions[0].ok,false);
  h=harness(true);
  h.box.__qishuiRequest=async req=>{
    h.requests.push(req);
    return {status:200, body:JSON.stringify({data:{url:decision.url,event_params:{}}})};
  };
  await h.box.__runSecondVerify({verify_from:'verify_center',verify_portrait_id:'TEST_ONLY'},
    {generalParams:{aid:'386088'}});
  assert.equal(h.requests.length,1);
  assert.equal(h.requests[0].method,'POST');
  assert.ok(h.requests[0].url.includes('/passport/safe/pack_verify_ways_data/'));
  assert.equal(h.completions[0].ok,true);
  console.log('PASS 6 exact SDK asset hashes, all JS/HTML script syntax checks, 5 mocked challenge cases');
}
main().catch(e=>{console.error(e);process.exitCode=1;});
