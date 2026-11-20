// Synthetic text fixture: test the port of LX's bundled QRC transform.
const fs = require('fs'), vm = require('vm'), zlib = require('zlib'), assert = require('assert');
const path = require('path');
const source = fs.readFileSync(path.join(__dirname,'../app/src/main/assets/lx-qrc-decode.js'),'utf8');
const sandbox = {Buffer};
vm.createContext(sandbox);
vm.runInContext(source + `
globalThis.encryptFixture = (hex) => {
    const input = Uint8Array.from(hex.match(/../g), h => parseInt(h,16));
    const schedule = tripledes_key_setup(QRC_KEY, DES_ENCRYPT);
    const out = new Uint8Array(8);
    for (let i=0;i<input.length;i+=8) {
        tripledes_crypt(input.subarray(i,i+8),schedule,out);
        input.set(out,i);
    }
    return Array.from(input,b=>b.toString(16).padStart(2,"0")).join("");
};`,sandbox);
const fixture = '[1000,600]A(1000,300)B(1300,300)';
const compressed=zlib.deflateSync(Buffer.from(fixture));
const padded=Buffer.alloc(Math.ceil(compressed.length/8)*8);compressed.copy(padded);
const encrypted=sandbox.encryptFixture(padded.toString('hex'));
assert.equal(zlib.inflateSync(Buffer.from(sandbox.decodeQrcBytes(encrypted),'hex')).toString(),fixture);
assert.equal(sandbox.decodeQrcBytes('not hex'),'');
assert.equal(sandbox.decodeQrcBytes('ab'),'');
console.log('PASS QRC bundled algorithm round-trip and malformed-input checks (synthetic fixture)');
