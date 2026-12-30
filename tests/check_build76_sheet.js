const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const source = fs.readFileSync(path.join(__dirname,'../app/src/main/java/com/apple/android/music/KugouExtraViewer.kt'),'utf8');
const js = source.match(/private const val SHEET_PRESENTATION_CSS = """([\s\S]*?)"""/)[1];
const nodes = new Map(); let resized = 0;
const document = {getElementById: id => nodes.get(id), createElement: () => ({}),
  head: {appendChild: node => nodes.set(node.id,node)}};
const window = {dispatchEvent: event => {assert.equal(event.type,'resize'); resized++}};
const Event = function(type){ this.type=type; };
const requestAnimationFrame = cb => cb();
new Function('document','window','Event','requestAnimationFrame',js)(document,window,Event,requestAnimationFrame);
new Function('document','window','Event','requestAnimationFrame',js)(document,window,Event,requestAnimationFrame);
assert.equal(nodes.size,1);
const css = nodes.values().next().value.textContent;
assert.equal(css,'[class*="mod_navigation_title_bar"][class*="mod_navigation_share"] { display: none !important; }');
assert.equal(resized,4);
for(const selector of ['song_info','doc-top-msg-bar','page_handle','bottom_select','open_pulu_tips','mod_navigation_share_bottom']) assert(!css.includes(selector));
console.log('PASS sheet presentation JS idempotence, two resize frames and preserved controls');
