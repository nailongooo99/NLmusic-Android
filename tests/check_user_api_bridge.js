#!/usr/bin/env node
/* LX Music Mobile UserApi v2 behavioral tests: shipped JS, mocked native IO only. */
'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const assert = require('node:assert/strict');
const { webcrypto } = require('node:crypto');
const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/lx-user-api-bridge.js'), 'utf8');
const output = [];
const context = vm.createContext({
  __nailongScriptInfo: { name: '本地测试源', version: '2.1.0', author: 'fixture' },
  crypto: webcrypto, TextEncoder, TextDecoder, Uint8Array, Promise, Date, Math,
  NailongJsBridge: { post: (action, raw) => output.push({ action, raw: String(raw) }), md5: encoded => { assert.equal(encoded, '%E6%B5%8B%E8%AF%95'); return 'md5-ok'; },
    aesEncrypt: () => '', rsaEncrypt: () => '' },
  btoa: str => Buffer.from(str, 'binary').toString('base64'),
  atob: str => Buffer.from(str, 'base64').toString('binary'),
  addEventListener: () => {},
});
vm.runInContext(source, context);
assert.equal(context.lx.version, '2.0.0');
assert.equal(context.lx.currentScriptInfo.name, '本地测试源');
assert.equal(context.lx.currentScriptInfo.version, '2.1.0');
assert.equal(context.lx.currentScriptInfo.author, 'fixture');
assert.equal(context.__nailongScriptInfo, undefined);
assert.equal(context.lx.utils.buffer.bufToString(context.lx.utils.buffer.from('奶龙')), '奶龙');
assert.equal(context.lx.utils.crypto.md5('测试'), 'md5-ok');

let returnedBody = null;
context.lx.on(context.lx.EVENT_NAMES.request, ({ action, source, info }) => {
  assert.equal(action, 'musicUrl');
  assert.equal(source, 'tx');
  assert.equal(info.musicInfo.songmid, 'abc');
  assert.ok(['128k', 'flac'].includes(info.type));
  return Promise.resolve(info.type === 'flac'
    ? 'https://cdn.music.example/audio.flac?sig=abc'
    : 'http://cdn.music.example/audio.mp3?sig=keep-http');
});
const declaration = { sources: { tx: { type: 'music', actions: ['musicUrl'], qualitys: ['128k', 'flac'] } } };
// Genuine LX script initialization does NOT send status:true.
context.lx.send(context.lx.EVENT_NAMES.inited, declaration);
vm.runInContext("__nailongMusicUrl('id1','tx',{songmid:'abc'},'flac')", context);
vm.runInContext("__nailongMusicUrl('id2','tx',{songmid:'abc'},'128k')", context);
// HTTP response contract: callback's third parameter is the body; binary returns Uint8Array.
context.lx.request('http://api.music.example/resolve', { method: 'post', form: { id: 'abc' } }, (error, response, body) => {
  assert.equal(error, null);
  assert.equal(response.statusCode, 200);
  assert.equal(body.url, 'https://cdn.music.example/a.mp3');
  returnedBody = body;
});
context.lx.request('https://api.music.example/binary', { binary: true }, (error, response, body) => {
  assert.equal(error, null);
  assert.equal(response.statusCode, 200);
  assert.deepEqual(Array.from(body), [0, 255, 16, 128]);
  returnedBody = 'binary-ok';
});
for (const item of output.filter(it => it.action === 'http')) {
  const req = JSON.parse(item.raw);
  if (req.url.includes('binary')) {
    context.__nailongHttpResponse(req.requestKey, { statusCode: 200, binaryBase64: Buffer.from([0, 255, 16, 128]).toString('base64') });
  } else {
    context.__nailongHttpResponse(req.requestKey, { statusCode: 200, body: { url: 'https://cdn.music.example/a.mp3' } });
  }
}
setImmediate(() => {
  const init = output.find(it => it.action === 'inited');
  assert.ok(init);
  assert.deepEqual(JSON.parse(JSON.stringify(JSON.parse(init.raw))), declaration);
  const music = output.filter(it => it.action === 'musicUrl').map(it => JSON.parse(it.raw));
  assert.equal(music.length, 2);
  assert.equal(music.find(it => it.key === 'id1').url, 'https://cdn.music.example/audio.flac?sig=abc');
  assert.equal(music.find(it => it.key === 'id2').url, 'http://cdn.music.example/audio.mp3?sig=keep-http');
  assert.equal(returnedBody, 'binary-ok');
  console.log('PASS LX standard status-free init, song/quality mapping, signed HTTP+HTTPS URLs, POST callback and binary response');
});
