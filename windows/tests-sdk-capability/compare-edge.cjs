// Run on a fresh Windows runner only; compare the same local, no-license request in
// full Edge, NOT a WebView2 release claim. No browser profile is read or reused.
'use strict';
const fs = require('node:fs');
const os = require('node:os');
const http = require('node:http');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { spawn } = require('node:child_process');
const assert = require('node:assert/strict');
const { GITHUB_ACTIONS, GITHUB_REF, GITHUB_REPOSITORY, RUNNER_TEMP } = process.env;
assert.equal(process.platform, 'win32');
assert.equal(GITHUB_ACTIONS, 'true');
assert.equal(GITHUB_REF, 'refs/heads/work/spotless-sdk-capability-probe');
assert.equal(GITHUB_REPOSITORY, 'SuvenSeo/spotless');
assert.ok(path.isAbsolute(RUNNER_TEMP));
const edge = path.join(process.env['ProgramFiles(x86)'], 'Microsoft','Edge','Application','msedge.exe');
const dir = fs.mkdtempSync(path.join(os.tmpdir(),'spotless-fresh-edge-'));
const marker = '/' + randomUUID() + '/';
const local = fs.readFileSync(path.join(__dirname,'../Spotless.Windows/Assets/SpotifyProbe/eme.js'),'utf8');
const browserScript = local.replace('window.chrome?.webview?.postMessage','record') + '\n' +
  'function record(msg){fetch("./report",{method:"POST",headers:{"Content-Type":"application/json"},body:JSON.stringify(msg)}).then(()=>window.close());}\n' +
  'document.getElementById("run").click();';
assert.notEqual(browserScript.indexOf('record({kind:'), -1);
const acceptable = new Set(['accepted','unavailable','timeout','insecure','not-supported','denied','error']);
let child, origin, done = false;
const timeout = setTimeout(()=>finish('Full Edge comparison timed out'), 65000);
function finish(error){
  if (done) return;
  done = true;
  clearTimeout(timeout);
  server.close();
  server.closeAllConnections();
  if (child && child.exitCode === null) child.kill();
  if (error) { console.error(error); process.exitCode=1; }
}
const server = http.createServer((req,res)=>{
  res.setHeader('Content-Security-Policy',"default-src 'none'; script-src 'self'; connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'");
  res.setHeader('X-Content-Type-Options','nosniff');
  res.setHeader('Cache-Control','no-store');
  if (req.headers.host !== origin.slice(7)) { res.writeHead(403).end(); return; }
  if (req.url===marker && req.method==='GET') {
    res.writeHead(200,{'Content-Type':'text/html; charset=utf-8'}).end(
      '<!doctype html><meta charset=utf-8><title>Local media capability check</title><button id=run>Check</button><div id=result></div><script src="./probe.js"></script>');
  } else if (req.url===marker+'probe.js' && req.method==='GET') {
    res.writeHead(200,{'Content-Type':'text/javascript; charset=utf-8'}).end(browserScript);
  } else if (req.url===marker+'report' && req.method==='POST' && req.headers.origin===origin &&
             req.headers['content-type']==='application/json' && Number(req.headers['content-length'])<=1024) {
    let raw='';
    req.setEncoding('utf8');
    req.on('data',chunk=>{raw+=chunk; if(raw.length>1024)req.destroy();});
    req.on('end',()=>{
      try {
        const input=JSON.parse(raw);
        assert.equal(input.kind,'eme-result');
        const {secure,eme,aac,clearKey,widevineStatus:widevine,playreadyStatus:playReady}=input;
        for(const b of [secure,eme,aac]) assert.equal(typeof b,'boolean');
        for(const v of [clearKey,widevine,playReady]) assert.ok(acceptable.has(v));
        fs.writeFileSync(path.join(RUNNER_TEMP,'spotless-eme-edge.json'),JSON.stringify({
          backend:'Microsoft Edge',profile:'temporary',secure,eme,aac,clearKey,widevine,playReady,
          spotifyLogin:false,mediaLicense:false,playbackTest:false
        }),{flag:'wx'});
        res.writeHead(204).end(()=>finish());
      } catch { res.writeHead(400).end();finish('Invalid capability receipt'); }
    });
  } else res.writeHead(404).end();
});
server.listen(0,'127.0.0.1',()=>{
  origin='http://127.0.0.1:'+server.address().port;
  child=spawn(edge,['--no-first-run','--no-default-browser-check','--user-data-dir='+dir,'--app='+origin+marker],{stdio:'ignore'});
  child.once('error',()=>finish('Edge could not launch'));
});
