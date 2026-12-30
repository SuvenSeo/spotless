const assert = require('node:assert/strict');
const { test } = require('node:test');
const { readFileSync } = require('node:fs');
const vm = require('node:vm');
const src = readFileSync(require('node:path').join(__dirname, '../main.js'), 'utf8');
const track = { id:'fixture',title:'Fixture Tone',artist:'Test Artist',durationMs:200000,isrc:'USXX10000001',requireFlac:true,patientFlac:true };

function setup({code=200, error=null, tracks=true, priority='tidal', strict=true}={}) {
  const logs=[], calls=[], hooks={}, mem=new Map();
  let now = Date.now();
  class FixtureDate extends Date { static now() { return now; } }
  const settings={audio_priority:priority,netease_enabled:false,pool_enabled:false,monochrome_url:'https://fixture.example.org'};
  vm.runInNewContext(src,{Date:FixtureDate,myspoti:{
    features:['results','audio.quality','sources.race'],provide:(k,f)=>hooks[k]=f,on(){},notify(){},log:x=>logs.push(x),
    settings:{get:k=>settings[k]},storage:{get:k=>mem.get(k),set:(k,v)=>mem.set(k,v)},http:{request:r=>{
      calls.push(r);
      if (new URL(r.url).pathname === '/search/tracks') return {status:200,ok:true,headers:{},body:JSON.stringify({tracks:tracks?[{
        trackId:'123',title:track.title,artistNames:[track.artist],duration:track.durationMs,isrc:track.isrc
      }]:[]})};
      if (error) throw new Error(error);
      return {status:code,ok:code===200,headers:{'content-type':'application/octet-stream','content-length':'9000000'},body:code===200?require('./fixture-prefix.js'):'secret-body-marker'};
    }}
  }});
  return {logs,calls,hooks,lookup:opts=>hooks['audio-source']({...track,requireFlac:strict,...opts}),
    advance(ms) { now += ms; }, recover() { code=200; error=null; }};
}

test('an origin that ignores a range still only needs a 42-byte prefix; no truncation on catalog JSON',()=>{
  const t=setup();
  assert.equal(t.lookup().codec,'flac');
  assert.equal(t.calls[0].responsePrefixBytes,undefined);
  assert.equal(t.calls[1].headers.Range,'bytes=0-41');
  assert.equal(t.calls[1].responsePrefixBytes,42);
});

test('catalog, transport, and media refusals are distinguished without exposing response bodies',()=>{
  for (const [cfg,expected] of [[{code:403},'http-403+media-probe-failed'],[{code:429},'rate-limited+media-probe-failed'],[
    {code:503},'upstream-503+media-probe-failed'],[{tracks:false},'catalog-no-verified-match'],[
    {error:'the data saver is on'},'app-data-saver+media-probe-failed'],[{error:'timed out https://secret.example/session'},'transport-timeout+media-probe-failed']]) {
    const t=setup(cfg);
    assert.match(t.lookup().detail,/^Unverified:/);
    assert(t.logs.some(x=>x.includes(expected)), t.logs.join('|'));
    assert(!t.logs.some(x=>x.includes('secret')));
  }
});
test('the exact same recording can verify once a temporary media failure clears',()=>{
  for (const failure of [{code:401},{code:503},{error:'timed out'}]) {
    const t=setup(failure);
    const blocked=t.lookup();
    assert.match(blocked.detail,/^Unverified:/);
    assert.equal(blocked.codec,undefined);
    t.recover();
    t.advance(60 * 60_000);
    const playable=t.lookup();
    assert.equal(playable.codec,'flac');
    assert.equal(t.calls.filter(r=>r.responsePrefixBytes===42).length,2);
  }
});
test('strict serial mode avoids lossy-only lookups and duplicate lanes',()=>{
  const t=setup({priority:'jiosaavn,youtube,tidal,tidal',code:403});
  assert.match(t.lookup().detail,/^Unverified:/);
  assert.equal(t.calls.length,2);
  assert(t.calls.every(r=>new URL(r.url).hostname==='fixture.example.org'));
});
test('parallel lane refuses to mint a stream and logs the same reason',()=>{
  const t=setup({code:403});
  assert.equal(t.lookup({parallelFlac:true,source:'tidal'}),null);
  assert(t.logs.some(s=>s.includes('parallel FLAC tidal: http-403+media-probe-failed')));
});

test('foreground NetEase catalog is allowed to answer after the old 2.8-second cutoff',()=>{
  for (const [patch, expected] of [[{},true],[{ahead:true},false],[{patientFlac:false},false],[{parallelFlac:true,source:'netease'},true]]) {
    const calls=[], hooks={}, memory=new Map();
    const config={audio_priority:'netease',pool_enabled:false};
    vm.runInNewContext(src,{myspoti:{features:['results','sources.race','audio.quality'],
      provide:(k,v)=>hooks[k]=v,on(){},notify(){},log(){},settings:{get:k=>config[k]},
      storage:{get:k=>memory.get(k),set:(k,v)=>memory.set(k,v)},http:{request:r=>{
        const u=new URL(r.url);
        calls.push(r);
        if(u.hostname==='music.163.com'){
          if(r.timeout<8600) return {error:'timeout'};
          return {ok:true,status:200,headers:{},body:JSON.stringify({result:{songs:[
            { id:123,name:track.title,ar:[{name:track.artist}],dt:track.durationMs }
          ]}})};
        }
        // A real match still isn't a playable stream. Respect the test provider's refusal.
        return {ok:false,status:403,headers:{},body:''};
      }}
    }});
    hooks['audio-source']({...track,...patch});
    const search=calls.find(r=>r.url.startsWith('https://music.163.com/'));
    assert(search);
    assert.equal(search.timeout>=8600,expected,JSON.stringify(patch));
    assert.equal(calls.some(r=>new URL(r.url).searchParams.get('types')==='url'),expected);
  }
});
