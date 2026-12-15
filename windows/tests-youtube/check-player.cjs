"use strict";
// The public API surface is mocked; this suite never contacts a service and
// never claims actual playback. It exercises the exact script shipped in Assets.
const assert = require("node:assert/strict");
const vm = require("node:vm");
const fs = require("node:fs");
const path = require("node:path");
const dir = path.resolve(__dirname, "../Spotless.Windows/Assets/YouTube");
const content = vm.createScript(fs.readFileSync(path.join(dir,"player.js"), "utf8"));
const html = fs.readFileSync(path.join(dir,"player.html"), "utf8");
const pkg = fs.readFileSync(path.join(dir, "../../../installer/Spotless.iss"),"utf8");
const app = fs.readFileSync(path.join(dir, "../../app.manifest"),"utf8");
assert.ok(pkg.includes('AppUserModelID: "Spotless.Windows"'));
assert.ok(app.includes('name="Spotless.Windows"'));
assert.ok(html.includes('content="strict-origin-when-cross-origin"'));
function entry(opts={}) {
  let destroyed = 0, removed = 0, players = 0, script, args, timer, events = {}, output=[];
  const document = {
    hidden: opts.hidden || false,
    createElement: kind => {assert.equal(kind,"script"); return {};},
    head: {appendChild: node=>{script=node;}},
    getElementById: id => id==="player"?{remove:()=>++removed}:null,
    addEventListener: (kind,handler)=>events[kind]=handler
  };
  const env = {
    window:{addEventListener: (kind,handler)=>events[kind]=handler,chrome:{webview:{postMessage:value=>output.push(value)}}},
    document, location:{origin:opts.origin || "https://spotless.windows",hash:opts.hash || "#M7lc1UVf-VE"},
    innerWidth:opts.width || 920,innerHeight:opts.height || 530,
    setTimeout:(fn,ms)=>{assert.equal(ms,20000); timer=fn;return 1;},
    clearTimeout:()=>timer=null,
    YT:{Player:class {
      constructor(id,options) { assert.equal(id,"player"); args=options;players++; }
      destroy() { destroyed++; }
      playVideo() { throw new Error("No automatic playback"); }
    }}
  };
  content.runInNewContext(env);
  return {env,events,output,document,script, get args(){return args;},get timer(){return timer;}, get players(){return players;},get destroyed(){return destroyed;},get removed(){return removed;}};
}
for (const opts of [{origin:"https://unrelated.example"},{hash:"#M7lc1UVf-VE&t=xyz"},{hash:"#1234"},{width:199},{height:199},{hidden:true}]) {
  const t=entry(opts);
  assert.equal(t.script,undefined);
  assert.equal(t.players,0);
  assert.equal(t.output.length,1);
}
let passes = 0;
for (let i=0;i<200;i++) {
  const t = entry();
  assert.equal(t.script.src,"https://www.youtube.com/iframe_api");
  assert.equal(t.players,0);
  const load=t.env.window.onYouTubeIframeAPIReady;
  load();load();
  assert.equal(t.players,1);
  assert.equal(t.args.playerVars.origin,"https://spotless.windows");
  assert.equal(t.args.playerVars.autoplay,0);
  assert.equal(t.args.playerVars.controls,1);
  assert.equal(t.args.videoId,"M7lc1UVf-VE");
  const e = t.args.events;
  e.onReady();
  assert.equal(t.timer,null);
  for (const data of [-1,5,3,1,2,0])e.onStateChange({data});
  assert.deepEqual(t.output,["ready","buffering","playing","paused","ended"]);
  for(const data of [2,5,100,101,150,153,123]) {
    e.onError({data});assert.equal(t.output.at(-1), data===123?"error":"error:"+data);
  }
  if(i%3===0) { t.document.hidden=true;t.events.visibilitychange(); }
  else if(i%3===1){ t.env.innerHeight=199; t.events.resize(); }
  else t.events.pagehide();
  assert.equal(t.destroyed,1);
  assert.equal(t.removed,1);
  const last=t.output.length;
  e.onReady();e.onStateChange({data:1});e.onError({data:100});load();
  assert.equal(t.output.length,last);
  assert.equal(t.players,1);
  passes++;
}
for(const phase of ["api","timeout","hide"]) {
  const t=entry();
  if(phase==="api") t.script.onerror();
  if(phase==="timeout") t.timer();
  if(phase==="hide") { t.document.hidden=true;t.events.visibilitychange(); }
  t.env.window.onYouTubeIframeAPIReady();
  assert.equal(t.players,0);
  assert.equal(t.output[0],phase==="hide"?"hidden":"timeout");
}
console.log(passes+" simulated YouTube player lifecycle and interruption loops passed; startup guards and error branches passed.");
