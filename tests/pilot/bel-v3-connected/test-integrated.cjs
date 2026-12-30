'use strict';
const {harness}=require('./harness.cjs'),{fixture,rows,at}=require('./fixture.cjs');
const assert=require('node:assert/strict'),fs=require('node:fs'),vm=require('node:vm'),{createHash}=require('node:crypto');
const html=fs.readFileSync(__dirname+'/pilot.html','utf8'),script=html.match(/<script>([\s\S]*?)<\/script>/)[1];
assert(html.includes("script-src 'sha256-"+createHash('sha256').update(script).digest('base64')+"'"));
class El{constructor(){this.value='';this.checked=false;this.disabled=false;this.children=[];this.handlers={};this.textContent='';} addEventListener(k,f){(this.handlers[k]??=[]).push(f);} appendChild(x){this.children.push(x);} append(...x){this.children.push(...x);} replaceChildren(...x){this.children=x;} emit(k){for(const f of this.handlers[k]||[])f({target:this});}}
const ids=[...html.matchAll(/\bid="([^"]+)"/g)].map(m=>m[1]);
async function ui(x,token){
 const els=Object.fromEntries(ids.map(k=>[k,new El()])),doc={getElementById:k=>els[k],createElement:()=>new El()};
 const urls=[],ctx=vm.createContext({document:doc,location:{hash:token?'#session='+token:'',pathname:'/pilot'},history:{replaceState:()=>{}},URLSearchParams,fetch:(p,o)=>{assert(/^\/v3\//.test(p));urls.push(p);return fetch(x.origin+p,o);},console});
 vm.runInContext(script,ctx);const wait=async(f)=>{for(let i=0;i<500;i++){if(f())return;await new Promise(r=>setTimeout(r,5));}throw Error('Timeout '+els.status.textContent);};
 const settled=()=>wait(()=>!els.reload.disabled||els.status.textContent.includes('berakhir')||els.status.textContent.includes('mengganti sandi'));
 const act=async(k,e)=>{els[k].emit(e);await settled();};await settled();
 return {els,urls,text:k=>els[k].textContent,click:k=>act(k,'click'),check:(k,value)=>{els[k].checked=value;els[k].emit('change');},select:async(v)=>{els.time.value=v;await act('time','change');},labels:()=>els.roster.children.map(tr=>[tr.children[0].textContent,tr.children[1].children[0].textContent])};
}
let n=0;async function test(name,f){const x=await harness();try{await f(x);console.log('PASS '+name);n++;}finally{await x.close();}}
(async()=>{
 await test('bundled UI uses real HTTP: defaults off, draft not saved, apply persists revision',async x=>{
 const a=await ui(x,x.tokens[0]);assert.equal(a.text('sent'),'0');a.check('enabled',true);assert.equal((await x.call('/v3/config')).data.settings.enabled,false);await a.click('apply');assert.equal(a.text('sent'),'2');assert.deepEqual(a.labels().filter(i=>i[1]==='Calon penerima').map(i=>i[0]),['Guru A','Guru B']);assert.equal((await x.call('/v3/config')).data.revision,2);});
 await test('break start, end and ISOMA individually controlled; continuing/idle silent',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');for(const t of ['09:00','09:30','11:50','12:40']){await a.select(t);assert.equal(a.text('sent'),'6');}a.check('breakStart',false);await a.click('apply');await a.select('09:00');assert.equal(a.text('sent'),'0');await a.select('09:30');assert.equal(a.text('sent'),'6');});
 await test('reload with fixture session after DB and HTTP restart keeps configuration',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');await x.restart();const b=await ui(x,x.tokens[0]);assert.equal(b.text('sent'),'2');assert(b.els.enabled.checked);});
 await test('two Wakakur sessions: stale draft does not overwrite newest revision',async x=>{
 const a=await ui(x,x.tokens[0]),b=await ui(x,x.pilot.issueSession('TEST-WAKA',at('23:59')));a.check('enabled',true);await a.click('apply');b.check('breakEnd',false);await b.click('apply');assert.match(b.text('status'),/berubah/);assert.equal(b.text('sent'),'—');assert(b.els.apply.disabled);assert.equal((await x.call('/v3/config')).data.settings.breakEnd,true);await b.click('reload');assert.equal(b.text('sent'),'2');});
 await test('teacher only sees self and has no admin GET; forged admin write denied',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');const b=await ui(x,x.tokens[1]);assert.deepEqual(b.labels(),[['Guru A','Calon penerima']]);assert(b.els.enabled.disabled);assert(b.els.settingFields.hidden);assert(!b.urls.includes('/v3/config'));assert.equal((await x.call('/v3/config',x.tokens[1],'PUT',{expectedRevision:2,settings:{}})).status,403);});
 await test('valid snapshot update: holiday preview suppressed; old UI view rejected on revision change',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');x.importData(fixture({revision:'2',kbmActive:false}));await a.select('09:00');assert.equal(a.text('sent'),'—');await a.click('reload');assert.equal(a.text('sent'),'0');assert.equal(a.text('mode'),'Non-KBM');});
 await test('invalid fixture envelope/real account/overlap/expired source fail closed',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');
 for(const f of [{...fixture(),scope:'PRODUCTION'},fixture({assignments:[{...rows[0],pengampuId:'GR-08'}]}),fixture({assignments:[rows[0],rows[0]]}),fixture({validUntil:at('06:00')})]){
 assert.throws(()=>x.importData(f));assert.equal((await x.call('/v3/preview?time=08:25')).data.recipients.filter(y=>y.recipient).length,0);
 }await a.click('reload');assert.equal(a.text('sent'),'0');assert.equal(a.text('mode'),'Jadwal tidak valid');});
 await test('logout revokes actual test token, clears UI and prevents further access',async x=>{
 const a=await ui(x,x.tokens[0]);await a.click('logout');assert(a.els.apply.disabled);assert.equal(a.text('sent'),'—');assert.equal((await x.call('/v3/config')).status,401);});
 await test('no token fails closed; pilot page served no-store and no external connection CSP',async x=>{
 const a=await ui(x,'');assert.equal(a.text('sent'),'—');assert(a.els.apply.disabled);const r=await fetch(x.origin+'/pilot');assert.equal(r.headers.get('cache-control'),'no-store');assert((await r.text()).includes("connect-src 'self'"));});
 await test('reset requires explicit save; reload after reset stays off',async x=>{
 const a=await ui(x,x.tokens[0]);a.check('enabled',true);await a.click('apply');await a.click('reset');assert.equal((await x.call('/v3/config')).data.settings.enabled,true);await a.click('apply');assert.equal(a.text('sent'),'0');assert.equal((await x.call('/v3/config')).data.settings.enabled,false);});
 console.log('TOTAL '+n+' integrated bundled UI DOM + actual HTTP/SQLite tests PASS (not Chromium; fixture only)');
})().catch(e=>{console.error(e);process.exitCode=1;});
