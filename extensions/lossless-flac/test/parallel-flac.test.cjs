const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const js = fs.readFileSync(path.join(__dirname, '../main.js'), 'utf8');
const recording = {id:'owned-test', title:'A tune', artist:'Artist', durationMs:200000, isrc:'USXX10000001'};
const ask = {...recording, requireFlac:true, patientFlac:true, parallelFlac:true};
function setup(race) {
  const hooks={}, calls=[], memory = new Map(), traces=[];
  const settings = { audio_priority:'tidal,jiosaavn,qobuz,deezer,youtube,qqmusic,amazon,tidal,qobuz_backup',
    qobuz_instances:'https://fixture.invalid',deezer_instances:'https://fixture.invalid',amazon_instances:'https://fixture.invalid',
    netease_enabled:false,qobuz_backup_enabled:true,pool_enabled:false,preferred_quality:'HIGH'};
  vm.runInNewContext(js, {myspoti:{
    features:['results','audio.quality','sources.race'],provide:(key,fn)=>hooks[key]=fn,on(){},notify(){},log:(s)=>traces.push(s),
    settings:{get:(key)=>settings[key]},storage:{get:(key)=>memory.get(key),set:(key,x)=>memory.set(key,x)},
    sources:{race:(hook,query,providers)=>{
      const lanes=Array.from(providers);calls.push(lanes);
      return race && race(hook,query,lanes);
    }},
    http:{request(req) {
      if(new URL(req.url).pathname.endsWith('/search/tracks')) return {status:200,ok:true,headers:{},body:JSON.stringify({
        tracks:[{trackId:'123',title:recording.title,artistNames:[recording.artist],duration:recording.durationMs,isrc:recording.isrc}],
      })};
      return {status:206,ok:true,headers:{'content-type':'application/octet-stream','content-range':'bytes 0-41/1200000'},body:require('./fixture-prefix.js')};
    }}
  }});
  return {resolve:hooks['audio-source'], calls, traces};
}
test('parallel mode uses bounded non-duplicated FLAC-capable groups; no winner is unverified',()=>{
  const {resolve,calls}=setup();
  const result=resolve(ask);
  assert.deepEqual(calls,[['tidal','qobuz','deezer','qqmusic'],['amazon','qobuz_backup']]);
  assert.equal(result.outcome,'network');
  assert.match(result.detail,/Unverified.*tidal/);
});
test('parallel returns a valid lane, hides lane bookkeeping and stops after the first group',()=>{
  const {resolve,calls}=setup((_,query,lanes)=>{
    assert.equal(query.isrc, ask.isrc);
    return {_raceProvider:lanes[1],url:'https://example.org/original.flac',codec:'flac'};
  });
  const result=resolve(ask);
  assert.equal(result.codec,'flac');
  assert.equal(result._raceProvider,undefined);
  assert.equal(calls.length,1);
});
test('a lossy or unrequested winner never escapes the strict lookup',()=>{
  for(const stream of [{_raceProvider:'tidal',codec:'aac'},{_raceProvider:'unknown',codec:'flac'}]){
    const {resolve}=setup(()=>({...stream,url:'https://example.org/original'}));
    assert.equal(resolve(ask).outcome,'network');
  }
});
test('a child only runs its allowed lane; no recursive race, no lossy offer',()=>{
  const {resolve,calls,traces}=setup();
  assert.equal(resolve({...ask,source:'jiosaavn'}),null);
  const result=resolve({...ask,source:'tidal'});
  assert.equal(result.codec,'flac');
  assert.equal(result._raceProvider,'tidal');
  assert.deepEqual(calls,[]);
  assert(traces.some(s=>s.includes('tidal: verified descriptor')));
});
test('defaults, prefetch and a failed-open recovery do not launch a race',()=>{
  for(const patch of [{parallelFlac:false},{ahead:true},{again:true},{requireFlac:false}]){
    const {resolve,calls}=setup();
    resolve({...ask,...patch});
    assert.deepEqual(calls,[]);
  }
});

test('each provider trace has its own attempt number and no provider payload', () => {
  const {resolve,traces}=setup();
  resolve({...ask,source:'tidal',diagnosticAttempt:51});
  resolve({...ask,title:'வேறு பாடல்',isrc:'USXX10000002',source:'tidal',diagnosticAttempt:52});
  assert(traces.some(s=>/trace-v1 51 tidal [0-9]+ descriptor/.test(s)));
  assert(traces.some(s=>/trace-v1 52 tidal [0-9]+.*\bmatch-isrc\b/.test(s)));
  assert(!traces.filter(s=>s.includes('trace-v1')).some(s=>/https:|USXX|வேறு/.test(s.replace(/ [0-9]+ /g,' '))));
  const before=traces.length;
  resolve({...ask,source:'tidal',diagnosticAttempt:'51\nurl=secret'});
  assert(!traces.slice(before).some(s=>s.includes('trace-v1')));
});
