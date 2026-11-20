#!/usr/bin/env node
/* Execute the exact shipped JS bridge in a fake WebView-like runtime. No network. */
'use strict';
const fs = require('node:fs');
const vm = require('node:vm');
const { webcrypto } = require('node:crypto');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname, '../app/src/main/assets/lx-user-api-bridge.js'), 'utf8');
const output = [];
const context = vm.createContext({
  crypto: webcrypto, TextEncoder, TextDecoder, Uint8Array, Promise, Date, Math,
  NailongJsBridge: { post: (action, raw) => output.push({ action, raw: String(raw) }), md5: () => '',
    aesEncrypt: () => '', rsaEncrypt: () => '' },
  btoa: str => Buffer.from(str, 'binary').toString('base64'),
  atob: str => Buffer.from(str, 'base64').toString('binary'),
  addEventListener: () => {},
});
vm.runInContext(source, context);
if (!context.lx || context.lx.version !== '2.0.0') throw Error('LX UserApi v2 missing');
if (context.lx.utils.buffer.bufToString(context.lx.utils.buffer.from('奶龙')) !== '奶龙')
  throw Error('UTF-8 buffer adapter failed');
context.lx.on(context.lx.EVENT_NAMES.request, ({ action, source, info }) => {
  if (action !== 'musicUrl' || source !== 'tx') throw Error('Wrong LX musicUrl request shape');
  return Promise.resolve(info.type === 'flac'
    ? 'https://example.test/music.mp3' : 'http://example.test/music-legacy.flac');
});
context.lx.send(context.lx.EVENT_NAMES.inited,
  { status: true, sources: { tx: { type: 'music', actions: ['musicUrl'] } } });
vm.runInContext("__nailongMusicUrl('id1','tx',{songmid:'abc'},'flac')", context);
// Existing LX sources sometimes return HTTP URLs that have HTTPS equivalents.
// The bridge must upgrade these without making any cleartext request.
vm.runInContext("__nailongMusicUrl('id2','tx',{songmid:'abc'},'128k')", context);
setImmediate(() => {
  const init = output.find(x => x.action === 'inited');
  const play = output.find(x => x.action === 'musicUrl');
  if (!init || !play) throw Error('LX init/musicUrl flow not completed');
  const parsed = JSON.parse(play.raw);
  if (parsed.key !== 'id1' || parsed.url !== 'https://example.test/music.mp3')
    throw Error('Returned music URL did not reach native bridge');
  const upgraded = output.find(x => x.action === 'musicUrl' && JSON.parse(x.raw).key === 'id2');
  if (!upgraded || JSON.parse(upgraded.raw).url !== 'https://example.test/music-legacy.flac')
    throw Error('Legacy HTTP playback URL was not upgraded safely to HTTPS');
  console.log('PASS LX UserApi v2 init/event/request/buffer/musicUrl + HTTPS upgrade simulated flow');
});
