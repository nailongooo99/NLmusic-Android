const fs = require("fs"), vm = require("vm"), path = require("path"), assert = require("assert");
const dir = path.join(__dirname, "../app/src/main/assets/songrec");
const code = fs.readFileSync(path.join(dir,"afp.wasm.js"),"utf8")+"\n"+fs.readFileSync(path.join(dir,"afp.js"),"utf8");
vm.runInThisContext(code, {filename:"reference-afp.js"});
(async()=>{
  const x=new Float32Array(24000);
  // Synthesized audio only; no copyrighted song or microphone input.
  for(let i=0;i<x.length;i++){
    const t=i/8000;
    x[i]=0.45*Math.sin(2*Math.PI*(300*t+210*t*t))+0.20*Math.sin(2*Math.PI*880*t);
  }
  const first=await GenerateFP(x);
  const second=await GenerateFP(x);
  assert(typeof first==="string" && first.length>0,"fingerprint output");
  assert.strictEqual(first,second,"deterministic fingerprint");
  console.log("PASS reference WASM generates a deterministic fingerprint from 3 seconds of synthesized 8 kHz PCM");
  process.exit(0);
})().catch(e=>{console.error(e);process.exit(1)});
