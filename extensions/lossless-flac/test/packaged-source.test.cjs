// Offline end-to-end extension contract. The VM gets the release ZIP's script,
// not a reimplementation or an injected resolver. Every HTTP request is intercepted.
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { readFileSync } = require('node:fs');
const { join } = require('node:path');
const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const vm = require('node:vm');

const dir = join(__dirname, '..');
const zip = join(dir, 'lossless-flac.zip');
const entry = name => execFileSync('python3', ['-c',
  'import sys,zipfile;sys.stdout.buffer.write(zipfile.ZipFile(sys.argv[1]).read(sys.argv[2]))',
  zip, name]);
const js = entry('main.js').toString('utf8');
const fixture = bits => readFileSync(join(dir, '../../base/app/src/androidTest/assets/tone' + bits + '.flac')).subarray(0, 42);
const streamUrl = 'https://fixture.invalid/recording.flac';
const request = { id:'fixture', uri:'spotify:track:fixture', artist:'Artist', title:'A tune',
  isrc:'USXX10000001', durationMs:200000, requireFlac:true, patientFlac:true };
const none = { code:200, result:{ songCount:0, songs:[] } };
const okay = body => ({ status:200, ok:true, headers:{}, body:JSON.stringify(body) });
const refused = status => ({ status, ok:false, headers:{}, body:'' });

function rig(options = {}) {
  const hooks = {}, calls = [], storage = new Map(), unexpected = [];
  const config = { audio_priority:'netease', pool_enabled:false, monochrome_url:'https://fixture.monochrome.st', ...options.settings };
  let active, count = 0, mediaCount = 0;
  const m = { features:['results','audio.quality','audio.expires','sources.race'],
    sources:{race:(hook,input,group)=>options.winner && group.includes(options.winner) ? hooks[hook]({...input,source:options.winner}) : null},
    provide:(key,fn)=>hooks[key]=fn, on(){}, log(){}, notify(){},
    settings:{get:k=>config[k]}, storage:{get:k=>storage.get(k),set:(k,v)=>storage.set(k,v)},
    http:{request:r=>{
      const u = new URL(r.url);
      calls.push(u);
      if (u.hostname === 'u.y.qq.com' && options.qq) return options.qq;
      if (u.hostname === 'music.163.com') {
        if (options.search) return options.search(count++);
        const song = {id:123, name:active.title, ar:[{name:active.artist}], dt:active.durationMs, ...options.song};
        return okay({code:200, result:{songCount:1,songs:[song]}});
      }
      if (u.hostname === 'fixture.monochrome.st' && u.pathname === '/search/tracks') {
        return options.mono ? options.mono() : okay({ tracks:[{trackId:'123', title:active.title,
          artistNames:[active.artist], duration:active.durationMs, ...options.monoSong}] });
      }
      if (u.hostname === 'music-api.gdstudio.xyz') {
        if (u.searchParams.get('types') === 'search') return refused(403);
        if (u.searchParams.get('types') === 'url') return okay({url:options.url || streamUrl, br:1300, size:32500000});
      }
      if (r.url === (options.url || streamUrl) || r.url === 'https://fixture.monochrome.st/track/123') {
        if (r.responsePrefixBytes !== 42 || r.headers.Range !== 'bytes=0-41') unexpected.push('range');
        if (options.denyMedia) return refused(options.denyMedia);
        return {status:206,ok:true,headers:{'content-type':options.mime || 'application/octet-stream',
          'content-range':'bytes 0-41/32500000'},body:options.media ? options.media(mediaCount++) : options.body ?? require('./fixture-prefix.js')};
      }
      unexpected.push(u.hostname);
      return refused(403);
    }}
  };
  vm.runInNewContext(js, {myspoti:m,Date:options.now ? class extends Date { static now(){return options.now()} } : Date}, {filename:'lossless-flac.zip/main.js'});
  return {calls,storage,hooks, info:()=>storage.get('cache.trackinfo')?.[request.uri],
    call(patch={}, hook='audio-source') {
      active={...request, ...patch};
      const reply=hooks[hook](active);
      assert.deepEqual(unexpected, []);
      return reply;
    }};
}

test('the exact installer pin, manifest, code, script and ZIP agree',()=>{
  const manifest = JSON.parse(entry('manifest.json'));
  assert.equal(manifest.id,'audio.lossless.flac');
  assert.equal(manifest.version,'1.2.7');
  assert.equal(manifest.versionCode,10);
  assert.match(js,/var EXT_VERSION = '1\.2\.7'/);
  for(const name of ['main.js','manifest.json','README.md','icon.png','LICENSE']) {
    assert.deepEqual(entry(name),readFileSync(join(dir,name)));
  }
  const screen=readFileSync(join(dir,'../../base/app/src/main/java/com/music/spotui/ui/screens/SourceSetup.kt'),'utf8');
  const sha=createHash('sha256').update(readFileSync(zip)).digest('hex');
  assert(screen.includes('packageSha256 = "'+sha+'"'));
  assert(screen.includes('url = "https://raw.githubusercontent.com/SuvenSeo/spotless/v14.1.6/extensions/lossless-flac/lossless-flac.zip"'));
  assert(screen.includes('versionCode = '+manifest.versionCode+','));
  assert(!screen.includes('Extensions.moveSource('));
});

for (const [label,artist,titles] of [
  ['English','Artist',['Moonlight','Road to the Sun','Stars']],
  ['Tamil','இசை',['நிலவே','ஆசை','காற்று']],
  ['Hindi','कलाकार',['चाँदनी','ख़्वाब','ज़िंदगी']],
  ['Sinhala','ගායකයා',['සඳ එළිය']],
  ['romanized','Artist',['Nilave','Chandni']],
]) {
  test(label + ' exact fixture metadata survives title and artist matching without a provider ISRC',()=>{
    for(const title of titles) {
      const r=rig();
      assert.equal(r.call({title,artist}).codec,'flac',title);
      assert.equal(r.info().isrcMatched,false);
    }
  });
}

test('different native titles, conflicting ISRC, wrong edition and mismatched runtime are not successful matches',()=>{
  for(const song of [{name:'காற்று'}, {isrc:'USXX10000002'}, {name:'நிலவே (Live)',isrc:request.isrc}, {dt:350000}]) {
    const r=rig({song});
    assert.match(r.call({title:'நிலவே'}).detail,/^Unverified:/);
    assert(r.calls.every(u=>u.hostname==='music.163.com'));
  }
});

test('ISRC requires an actual matching provider code, not equal duration or a learned lookup hint',()=>{
  for(const [source,requested,expected] of [['us-xx1-00-00001',request.isrc,true],
    [undefined,request.isrc,false],['not-an-isrc','not-an-isrc',false],[request.isrc,'',false]]) {
    for (const lane of ['netease','tidal']) {
      const r=rig({settings:{audio_priority:lane},song:{isrc:source},monoSong:{isrc:source}});
      assert.equal(r.call({isrc:requested}).codec,'flac');
      assert.equal(r.info().isrcMatched,expected,lane);
      assert.equal(r.call({isrc:requested},'trackinfo')[0].blocks[0].subtitle.includes('ISRC match'),expected);
      assert(!r.calls.some(u=>lane==='tidal' && u.hostname==='music.163.com'));
    }
  }
});

test('actual intact STREAMINFO overrides file size and requested tier; UTF-8 damaged or collapsed bytes do not invent values',()=>{
  for (const [bits,hz] of [[16,44100],[24,96000]]) {
    const prefix=fixture(bits);
    for (const lane of ['netease','tidal']) {
      const result=rig({settings:{audio_priority:lane},body:prefix.toString('latin1')}).call();
      assert.equal(result.bitDepth,bits);
      assert.equal(result.sampleRate,hz);
      const losses=rig({settings:{audio_priority:lane},body:prefix.toString('utf8')}).call();
      assert.equal(losses.codec,'flac');
      assert.equal(losses.bitDepth,undefined);
      assert.equal(losses.sampleRate,undefined);
      assert.doesNotMatch(losses.source,/bit|kHz|Hi-Res/);
    }
  }
});

test('a MIME type, file suffix, fragment or non-FLAC payload cannot satisfy FLAC only',()=>{
  for (const body of ['','fLaC','fLaC'+'0'.repeat(38),'ID3wrong','1234ftypM4A ','nothing']) {
    const r=rig({body,mime:'audio/flac'});
    const out=r.call();
    assert.match(out.detail,/^Unverified:/);
    assert.equal(out.url,undefined);
  }
});

test('a lossy ahead cache entry cannot be reused by strict mode; old or prefetched metadata never looks verified',()=>{
  const r=rig({body:'ID3fixture',mime:'audio/mpeg'});
  r.storage.set('cache.trackinfo',{[request.uri]:{format:'FLAC',bitDepth:24,sampleRate:192000,isrcMatched:true}});
  assert.equal(r.call({},'trackinfo')[0].blocks[0].type,'text');
  const loose=r.call({ahead:true,requireFlac:false});
  assert.equal(loose.codec,'mp3');
  assert.doesNotMatch(loose.source,/FLAC|Lossless/);
  assert.match(r.call({ahead:true}).detail,/^Unverified:/);
  assert.equal(r.call({},'trackinfo')[0].blocks[0].type,'text');
});

test('both serial catalog queries and all configured lanes must explicitly confirm zero results',()=>{
  for (const lane of ['netease','tidal','netease,tidal']) {
    const r=rig({settings:{audio_priority:lane},search:()=>okay(none), mono:()=>okay({total:0,tracks:[]})});
    assert.equal(r.call().outcome,'not-found');
    assert.equal(r.calls.length,lane.indexOf(',')<0 ? 2 : 4);
  }
  const mixed=rig({settings:{audio_priority:'netease,tidal'},search:()=>okay(none),mono:()=>refused(429)});
  assert.match(mixed.call().detail,/^Unverified:/);
  const noCount=rig({settings:{audio_priority:'tidal'},mono:()=>okay({tracks:[]})});
  assert.match(noCount.call().detail,/^Unverified:/);
});

test('missing evidence, conflicting results and access/transport failures are never catalog misses',()=>{
  const failures=[refused(401),refused(403),refused(429),refused(503),{error:'timeout'},okay({}),
    okay({code:403,result:{songCount:0,songs:[]}}),okay({code:200,result:{songs:[]}}),
    okay({code:200,result:{songCount:0,songs:[{id:1,name:'Another title'}]}}),
    okay({code:200,result:{songCount:0,songs:[],hasMore:true}}),
    okay({code:200,error:'busy',result:{songCount:0,songs:[]}})];
  for (const failure of failures) {
    for(const i of [0,1]) {
      assert.match(rig({search:n=>n===i ? failure : okay(none)}).call().detail,/^Unverified:/);
    }
  }
  for (const status of [401,403,429,503]) assert.match(rig({denyMedia:status}).call().detail,/^Unverified:/);
  assert.match(rig({denyMedia:403}).call({},'download-source').detail,/^Unverified:/);
});

test('disabled audio advertises the actual setting and never makes a request',()=>{
  const r=rig({settings:{enable_audio_stream:false}});
  const status=r.call({},'status');
  assert.equal(status.live,true); // the host also uses this flag to allow downloads
  assert.match(status.detail,/Downloads only/);
  assert.match(r.call().detail,/disabled/);
  assert.equal(r.calls.length,0);
});

test('disabled sources do not turn a complete lookup into an unverified one, and zero active lanes do not count as a miss',()=>{
  const r=rig({settings:{audio_priority:'netease,tidal',tidal_enabled:false},search:()=>okay(none)});
  assert.equal(r.call().outcome,'not-found');
  assert.equal(r.calls.length,2);
  const disabled=rig({settings:{netease_enabled:false}});
  assert.match(disabled.call().detail,/^Unverified:/);
  assert.equal(disabled.calls.length,0);
});

test('known identifier does not override conflicting title, artist, mix, edit or vocal version',()=>{
  const same = {isrc:request.isrc};
  for (const [title,song] of [
    ['A tune',{name:'Completely different'}],['A tune',{ar:[{name:'Unrelated'}]}],
    ['A tune',{name:'A tune (Cover)'}],['A tune',{name:'A tune (Radio Edit)',dt:188000}],
    ['A tune',{name:'A tune (Reprise)'}],['A tune',{al:{name:'A tune Remixes'}}],
    ['A tune',{tns:['Title','Club Remix']}],['A tune',{alia:['Acoustic']}],
    ['A tune (Bob Remix)',{name:'A tune (Alice Remix)'}],
    ['A tune (Explicit)',{name:'A tune (Clean)'}],
    ['A tune (From "Film A")',{name:'A tune (From "Film B")'}],
    ['A tune (Female Version)',{name:'A tune (Male Version)'}],
    ['A tune (Tamil Version)',{name:'A tune (Hindi Version)'}],
    ['A tune (Slowed)',{name:'A tune (Sped Up)'}],
  ]) {
    for(const id of [same,{}]) {
      const t=rig({song:{...song,...id}});
      assert.match(t.call({title}).detail,/^Unverified:/,JSON.stringify(song));
      assert(t.calls.every(u=>u.hostname==='music.163.com'));
    }
  }
  for(const title of ['A tune (Alice Remix)','A tune (Radio Edit)','A tune (Reprise)','A tune (Cover)','Live Forever'])
    assert.equal(rig({song:same}).call({title}).codec,'flac',title);
});

test('exact provider aliases can bridge native and Roman scripts, not runtime or artist conflicts',()=>{
  for(const [title,roman] of [['நீ சிங்கம் தான்','Nee Singam Dhan'],['தீமா','Dheema'],['அரபிக் குத்து','Arabic Kuthu'],
     ['केसरिया','Kesariya'],['इलाही','Ilahi'],['तेरा यार हूँ मैं','Tera Yaar Hoon Main']]) {
    const song={name:roman,alia:['alternative',title]};
    assert.equal(rig({song}).call({title}).codec,'flac');
    assert.equal(rig({song:{name:title,tns:[roman]}}).call({title:roman}).codec,'flac');
    assert.equal(rig({song:{name:roman,isrc:request.isrc}}).call({title}).codec,'flac');
    for(const bad of [{alia:[]},{dt:193000},{isrc:'USXX10000002'},{ar:[{name:'Unrelated'}]},{alia:[title,'Remix']}])
      assert.equal(rig({song:{...song,...bad}}).call({title}).outcome,'network');
  }
});

test('eligible empty sources count, unconfigured optional lanes do not manufacture uncertainty',()=>{
  const manifest=JSON.parse(entry('manifest.json'));
  const settings={...Object.fromEntries(manifest.settings.map(s=>[s.key,s.default])),
    monochrome_url:'https://fixture.monochrome.st'};
  const qq={code:0,req:{code:0,data:{meta:{sum:0},body:{song:{list:[]}}}}};
  const t=rig({settings,search:()=>okay(none),mono:()=>okay({tracks:[],total:0}),qq:okay(qq)});
  assert.equal(t.call().outcome,'not-found');
  assert.equal(t.calls.length,5);
  for(const lane of ['qobuz','deezer','amazon']) {
    const r=rig({settings:{audio_priority:'netease,'+lane},search:()=>okay(none)});
    assert.equal(r.call().outcome,'not-found');
    assert.equal(r.calls.length,2);
    assert.equal(rig({settings:{audio_priority:lane}}).call().outcome,'network');
  }
  for(const invalid of [refused(429),okay({...qq,code:1}),okay({req:qq.req}),okay({...qq,req:{...qq.req,code:1}}),
    okay({code:0,req:{code:0,data:{body:{song:{list:[]}}}}})])
    assert.equal(rig({settings:{audio_priority:'qqmusic'},qq:invalid}).call().outcome,'network');
});

test('two exact candidates: continue past the lossy representation but never after refusal',()=>{
  const songs=[123,124].map(id=>({id,dt:200000,isrc:request.isrc,name:request.title,ar:[{name:request.artist}]}));
  const config={search:()=>okay({code:200,result:{songs,songCount:2}}),media:n=>n===0?'ID3sample':require('./fixture-prefix.js')};
  const first=rig(config);
  assert.equal(first.call().codec,'flac');
  assert.equal(first.calls.filter(u=>u.hostname==='fixture.invalid').length,2);
  const loose=rig(config);
  assert.equal(loose.call({requireFlac:false}).codec,'mp3');
  for(const status of [401,403,429]) {
    const denied=rig({...config,denyMedia:status});
    assert.equal(denied.call().outcome,'network');
    assert.equal(denied.calls.filter(u=>u.hostname==='fixture.invalid').length,1);
  }
});

test('expired links are not offered, and reusing a prefetch does not extend its lease',()=>{
  let now=1800000000000;
  const load=ms=>rig({now:()=>now,url:streamUrl+'?expires='+(now+ms)});
  for(const ms of [-1000,4000,5000]) assert.equal(load(ms).call().url,undefined);
  for(const ms of [6000,20000,44000,47000,1000000]) {
    const result=load(ms).call();
    assert(result.expiresInMs>0 && result.expiresInMs<=Math.min(600000,ms-5000));
  }
  const t=load(47000);
  assert.equal(t.call({ahead:true}).expiresInMs,17000);
  const before=t.calls.length;
  now+=13000;
  assert.equal(t.call({ahead:true}).expiresInMs,4000);
  assert.equal(t.calls.length,before);
  now+=40000;
  assert.equal(t.call({ahead:true}).url,undefined);
  assert(t.calls.length>before);
  assert.equal(rig().call().expiresInMs,180000);
});

test('reject truncated, zero-rate or impossible STREAMINFO blocks despite a valid marker',()=>{
  for (const n of [22,30,41,42]) {
    const bytes=Buffer.alloc(n);
    Buffer.from('664c614300000022','hex').copy(bytes);
    assert.equal(rig({body:bytes.toString('latin1')}).call().url,undefined);
  }
  for(const [from,to] of [[8,10],[10,12],[18,21]]) {
    const prefix=Buffer.from(fixture(16)); prefix.fill(0,from,to);
    assert.equal(rig({body:prefix.toString('latin1')}).call().url,undefined);
  }
});

test('only the parallel race winner updates last lookup, without exposing internal fields',()=>{
  const t=rig({settings:{audio_priority:'netease,tidal'},winner:'tidal'});
  assert.match(t.call().source,/NetEase/);
  const result=t.call({parallelFlac:true});
  assert.match(result.source,/Tidal/);
  assert.equal(result._raceInfo,undefined);
  assert.equal(result._raceProvider,undefined);
  assert.equal(t.info().provider,'Tidal / Monochrome');
  assert.match(t.call({},'trackinfo')[0].blocks[0].title,/Tidal/);
});

test('transport and matching failures surface bounded categories, never URLs or response bodies',()=>{
  for(const [status,message] of [[401,/refused access/],[403,/refused access/],[429,/asked to wait/],[503,/media check failed/]]) {
    const out=rig({denyMedia:status}).call();
    assert.equal(out.outcome,'network');assert.match(out.detail,message);
    assert.doesNotMatch(out.detail,/https|fixture/);
  }
  assert.match(rig({song:{name:'Something else'}}).call().detail,/could not be matched/);
});
test('unlabelled runtime changes without a matching recording ID are not trusted',()=>{
  for(const dt of [188000,212000]) assert.equal(rig({song:{dt}}).call().outcome,'network');
  assert.equal(rig({song:{dt:197000}}).call().codec,'flac');
  assert.equal(rig({song:{al:{name:'Tales of the Sea'}}}).call().codec,'flac');
});