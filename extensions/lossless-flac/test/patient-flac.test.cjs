const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const source = fs.readFileSync(require('node:path').join(__dirname, '../main.js'), 'utf8');
const oldBase='https://tracks.monochrome.st';
const newBase='https://apiv2.monochrome.st/default';
const input={id:'sample',title:'A recording',artist:'An artist',durationMs:200000,isrc:'USXX10000001'};
function run({requested=true,ahead=false,custom,redirect=newBase+'/track/123',denied=false,configured='HIGH'}={}) {
  const calls=[],store=new Map(),hooks={};
  const settings={audio_priority:'tidal', netease_enabled:false, pool_enabled:false, preferred_quality:configured};
  if (custom) settings.monochrome_url=custom;
  const fetch=req=>{
    calls.push([req.url,req.timeout,req.headers.Range]);
    const url=new URL(req.url);
    if(url.pathname.endsWith('/search/tracks')){
      // A 7.2 second endpoint cannot finish in the prefetch window.
      if(req.timeout < 7200) return {error:'Timeout'};
      return {status:200,ok:true,headers:{},body:JSON.stringify({tracks:[
        {trackId:'123',title:input.title,artistNames:[input.artist],duration:input.durationMs,isrc:input.isrc},
      ]})};
    }
    if(denied) return {status:403,ok:false,headers:{location:redirect},body:''};
    if(url.origin===oldBase) return {status:308,ok:false,headers:{location:redirect},body:''};
    return {status:206,ok:true,headers:{'content-type':'application/octet-stream','content-range':'bytes 0-41/1200000'},body:require('./fixture-prefix.js')};
  };
  vm.runInNewContext(source,{myspoti:{
    features:['results','audio.quality'],provide:(name,fn)=>hooks[name]=fn,on(){},log(){},notify(){},
    settings:{get:k=>settings[k]},storage:{get:k=>store.get(k),set:(k,v)=>store.set(k,v)},http:{request:fetch},
  }});
  return {out:hooks['audio-source']({...input,requireFlac:requested,patientFlac:requested,ahead}),calls};
}
test('manual or opted-in foreground FLAC overrides HIGH and survives the exact migration',()=>{
  const {out,calls}=run();
  assert.equal(out.codec,'flac'); assert.equal(out.url,newBase+'/track/123');
  assert(calls[0][0].startsWith(newBase+'/search/tracks?')); assert.equal(calls[0][1],8500);
  assert.deepEqual(calls.slice(1).map(c=>[c[0],c[2]]),[[oldBase+'/track/123','bytes=0-41'],[newBase+'/track/123','bytes=0-41']]);
});
test('prefetch and ordinary lookup do not get the long foreground budget',()=>{
  for (const cfg of [{ahead:true},{requested:false}]) {
    const {out,calls}=run(cfg);
    assert.equal(calls[0][1],2200); assert.equal(out.outcome,'network');
  }
});
test('arbitrary redirects, different track ids and provider denials do not expand access',()=>{
  for (const cfg of [{redirect:'https://other.monochrome.st/default/track/123'},
                     {redirect:newBase+'/track/124'},{denied:true}]) {
    const {out,calls}=run(cfg);
    assert.equal(out.outcome,'network'); assert.equal(calls.length,2);
  }
});
test('a user-provided authorized instance is not silently moved to the default',()=>{
  const custom='https://custom.monochrome.st/my-account';
  const {out,calls}=run({custom});
  assert.equal(out.codec,'flac');
  assert(calls[0][0].startsWith(custom+'/search/tracks?'));
  assert.equal(out.url,custom+'/track/123');
});
