#!/usr/bin/env node
'use strict';
const assert = require('node:assert/strict');
const fs = require('node:fs');
const vm = require('node:vm');
const path = require('node:path');
const output = [];
const ctx = vm.createContext({
  TextEncoder, TextDecoder, Uint8Array, Promise, Date, Math,
  NailongJsBridge: { post: (action, raw) => output.push({action, raw: String(raw)}) },
  addEventListener: () => {},
  btoa: s => Buffer.from(s, 'binary').toString('base64'),
  atob: s => Buffer.from(s, 'base64').toString('binary'),
});
vm.runInContext(fs.readFileSync(path.join(__dirname, '../app/src/main/assets/lx-user-api-bridge.js'), 'utf8'), ctx);
let rejected = 0;
ctx.lx.request({href:'  //api.example.com/resolve?sig=a%2Bb  '}, {}, () => {});
ctx.lx.request('HTTP://api.example.com/test', {}, () => {});
ctx.lx.request('file:///private/data', {}, err => { assert.ok(err); rejected++; });
ctx.lx.request({bad:'url'}, {}, err => { assert.ok(err); rejected++; });
let cancelledCallbacks = 0;
const abort = ctx.lx.request('https://api.example.com/cancel', {}, () => { cancelledCallbacks++; });
const requests = output.filter(x => x.action === 'http').map(x => JSON.parse(x.raw));
assert.equal(requests.length, 3);
assert.equal(requests[0].url, 'https://api.example.com/resolve?sig=a%2Bb');
assert.equal(requests[1].url, 'HTTP://api.example.com/test');
abort(); abort();
ctx.__nailongHttpResponse(requests[2].requestKey, {statusCode:200,body:'late'});
assert.equal(cancelledCallbacks, 0);
assert.equal(output.filter(x => x.action === 'cancel').length, 1);
setImmediate(() => {
  assert.equal(rejected, 2);
  console.log('PASS normalized URL forms, signed query, invalid protocol, abort and stale callback');
});
