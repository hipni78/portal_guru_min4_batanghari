'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {openPilot}=require('./server.cjs');
const {DatabaseSync}=require('node:sqlite');
const DATE='2027-01-04',at=t=>Date.parse(DATE+'T'+t+':00+07:00');
const ids=['TEST-WAKA','TEST-GR-A','TEST-GR-B','TEST-GR-C','TEST-GR-D','TEST-TK-E'];
const rows=[
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:1,jtm:1,kelas:'1A',mapel:'Fiqih'},
 {pengampuId:ids[2],hari:'Senin',jamKeMulai:2,jtm:1,kelas:'1A',mapel:'Fiqih'},
 {pengampuId:ids[3],hari:'Senin',jamKeMulai:1,jtm:2,kelas:'4A',mapel:'Fiqih'},
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:3,jtm:1,kelas:'2A',mapel:'Fiqih'},
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:4,jtm:1,kelas:'3A',mapel:'Fiqih'}
];
const settings={enabled:true,breakStart:true,breakEnd:true,transition:true,notifySubjectChangeSameClass:false};
let passed=0;
async function withPilot(fn){
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'min4-bell-v3-test-'));
 const file=path.join(root,'bell-pilot-only.sqlite');
 let time=at('06:30'),pilot=openPilot({file,now:()=>time}),origin=await pilot.start();
 pilot.seedSnapshot({date:DATE,revision:'test-r1',validUntil:at('23:59'),kbmActive:true,rows});
 const tokens=ids.map(id=>pilot.issueSession(id,at('23:59')));
 async function call(route,token,method='GET',payload,headers={}){
  const h={...headers};if(token)h.Authorization='Bearer '+token;
  if(payload!==undefined)h['Content-Type']='application/json';
  const res=await fetch(origin+route,{method,headers:h,...(payload!==undefined?{body:JSON.stringify(payload)}:{})});
  return {status:res.status,data:await res.json(),cache:res.headers.get('cache-control')};
 }
 const api={call,tokens,root,file,get pilot(){return pilot;},get origin(){return origin;},
  setTime:t=>time=t,snapshot:(revision,kbmActive=true,other={})=>pilot.seedSnapshot({date:DATE,revision,validUntil:at('23:59'),kbmActive,rows,...other}),
  enable:async(overrides={})=>{const c=await call('/v3/config',tokens[0]);assert.equal(c.status,200);const r=await call('/v3/config',tokens[0],'PUT',{expectedRevision:c.data.revision,settings:{...settings,...overrides}});assert.equal(r.status,200);return r.data;},
  planned:async(token=tokens[1],timeStr='08:25')=>{const r=await call('/v3/plan',token);assert.equal(r.status,200);const e=r.data.events.find(x=>x.timeStr===timeStr);assert(e,'expected event at '+timeStr);return e;},
  claim:(ticket,token=tokens[1])=>call('/v3/claim',token,'POST',{ticket}),
  restart:async()=>{await pilot.close();pilot=openPilot({file,now:()=>time});origin=await pilot.start();}
 };
 try{await fn(api);}finally{await pilot.close();fs.rmSync(root,{recursive:true,force:true});}
}
async function test(name,fn){await withPilot(fn);passed++;console.log('PASS '+name);}
(async()=>{
 await test('Real HTTP over loopback; no delivery; no-store',async x=>{assert(x.origin.startsWith('http://127.0.0.1:'));const r=await x.call('/health');assert.equal(r.data.status,'TEST_ONLY');assert.equal(r.data.delivery,'disabled');assert.equal(r.cache,'no-store');});
 await test('Session required for config and personal plan',async x=>{assert.equal((await x.call('/v3/config')).status,401);assert.equal((await x.call('/v3/plan')).status,401);});
 await test('Forged bearer rejected',async x=>assert.equal((await x.call('/v3/plan','A'.repeat(43))).status,401));
 await test('Wakakur configuration OFF by default, zero plan events',async x=>{assert.equal((await x.call('/v3/config',x.tokens[0])).data.settings.enabled,false);assert.equal((await x.call('/v3/plan',x.tokens[1])).data.events.length,0);});
 await test('Guru cannot read admin config or preview all staff',async x=>{assert.equal((await x.call('/v3/config',x.tokens[1])).status,403);assert.equal((await x.call('/v3/preview?time=08:25',x.tokens[1])).status,403);});
 await test('Guru cannot impersonate Wakakur by setting client-supplied role',async x=>{const r=await x.call('/v3/config',x.tokens[1],'PUT',{expectedRevision:1,settings,role:'wakakur',accountId:'TEST-WAKA'});assert.equal(r.status,403);assert.equal((await x.call('/v3/config',x.tokens[0])).data.settings.enabled,false);});
 await test('Wakakur can set valid config and receives incremented revision',async x=>{const c=await x.enable();assert.equal(c.revision,2);assert.equal(c.settings.enabled,true);});
 await test('Config optimistic concurrency rejects stale write',async x=>{await x.enable();const r=await x.call('/v3/config',x.tokens[0],'PUT',{expectedRevision:1,settings:{...settings,enabled:false}});assert.equal(r.status,409);assert.equal((await x.call('/v3/config',x.tokens[0])).data.settings.enabled,true);});
 await test('Unexpected settings, invalid boolean and tolerance injection rejected',async x=>{for(const s of [{...settings,maxLateMs:999999},{...settings,enabled:'yes'},{...settings,verified:true}])assert.equal((await x.call('/v3/config',x.tokens[0],'PUT',{expectedRevision:1,settings:s})).status,400);});
 await test('Actual server plan targets A and B, excludes continuing C and idle D/E at 08:25',async x=>{await x.enable();const r=await x.call('/v3/preview?time=08:25',x.tokens[0]);assert.equal(r.status,200);assert.deepEqual(r.data.recipients.filter(y=>y.recipient).map(y=>y.id),[ids[1],ids[2]]);});
 await test('Break start/end & ISOMA recipient preview all 6 active fixture identities',async x=>{await x.enable();for(const t of ['09:00','09:30','11:50','12:40'])assert.equal((await x.call('/v3/preview?time='+t,x.tokens[0])).data.recipients.filter(y=>y.recipient).length,6);});
 await test('Disable break start keeps break end, no fallback at 09:00',async x=>{await x.enable({breakStart:false});assert.equal((await x.call('/v3/preview?time=09:00',x.tokens[0])).data.recipients.filter(y=>y.recipient).length,0);assert.equal((await x.call('/v3/preview?time=09:30',x.tokens[0])).data.recipients.filter(y=>y.recipient).length,6);});
 await test('Own plan contains no other account assignments or session tokens',async x=>{await x.enable();const p=(await x.call('/v3/plan',x.tokens[1])).data;assert(p.events.some(e=>e.timeStr==='08:25'));assert(!JSON.stringify(p).includes(ids[2]));assert(!JSON.stringify(p).includes(x.tokens[1]));assert.equal((await x.call('/v3/plan?accountId='+ids[2],x.tokens[1])).status,400);});
 await test('Missing/unverified or expired snapshot yields zero events',async x=>{await x.enable();x.snapshot('test-unverified',true,{verified:false});assert.equal((await x.call('/v3/plan',x.tokens[1])).data.events.length,0);x.snapshot('test-expired',true,{validUntil:at('06:29')});assert.equal((await x.call('/v3/plan',x.tokens[1])).data.events.length,0);});
 await test('Non-KBM snapshot produces zero events',async x=>{await x.enable();x.snapshot('test-holiday',false);assert.equal((await x.call('/v3/preview?time=09:00',x.tokens[0])).data.recipients.filter(y=>y.recipient).length,0);});
 await test('Inactive account cannot request plan or be recipient',async x=>{await x.enable();x.pilot.setFixtureAccount(ids[1],{active:false});assert.equal((await x.call('/v3/plan',x.tokens[1])).status,401);const p=(await x.call('/v3/preview?time=08:25',x.tokens[0])).data;assert.equal(p.recipients.find(y=>y.id===ids[1]).recipient,false);});
 await test('Account forced password change blocked without resetting anything',async x=>{x.pilot.setFixtureAccount(ids[1],{mustChange:true});assert.equal((await x.call('/v3/plan',x.tokens[1])).status,403);});
 await test('Client cannot alter source jadwal/kaldik through HTTP',async x=>{assert.equal((await x.call('/v3/snapshot',x.tokens[0],'PUT',{rows:[],verified:true})).status,404);});
 await test('Ticket signed by server authorizes one dry-run claim at correct time',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at+49);const r=await x.claim(e.ticket);assert.equal(r.status,200);assert.equal(r.data.deliver,true);assert.equal(r.data.playSound,false);assert.equal(r.data.voice,false);assert.equal(x.pilot.countClaims(),1);});
 await test('Tampered ticket and client supplied timestamp rejected',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at);const [data,sig]=e.ticket.split('.');assert.equal((await x.claim(data+'.'+(sig[0]==='A'?'B':'A')+sig.slice(1))).status,400);assert.equal((await x.call('/v3/claim',x.tokens[1],'POST',{ticket:e.ticket,now:e.at})).status,400);assert.equal(x.pilot.countClaims(),0);});
 await test('Another teacher cannot claim signed ticket',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at);assert.equal((await x.claim(e.ticket,x.tokens[2])).status,403);assert.equal(x.pilot.countClaims(),0);});
 await test('Early claim refused; 78.171-second late case refused',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at-1);assert.equal((await x.claim(e.ticket)).data.reason,'BELUM_WAKTU');x.setTime(e.at+78171);const r=await x.claim(e.ticket);assert.equal(r.data.reason,'TERLAMBAT');assert.equal(x.pilot.countClaims(),0);});
 await test('Duplicate simultaneous requests accept exactly one dry-run grant',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at);const claims=await Promise.all(Array.from({length:12},()=>x.claim(e.ticket)));assert.equal(claims.filter(r=>r.data.deliver).length,1);assert(claims.filter(r=>!r.data.deliver).every(r=>r.data.reason==='DUPLIKAT'));assert.equal(x.pilot.countClaims(),1);});
 await test('Durable dedup survives actual SQLite close and HTTP server restart',async x=>{await x.enable();const e=await x.planned();x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.deliver,true);await x.restart();assert.equal((await x.claim(e.ticket)).data.reason,'DUPLIKAT');assert.equal(x.pilot.countClaims(),1);});
 await test('Duplicate across two valid sessions for same account does not double grant',async x=>{await x.enable();const t2=x.pilot.issueSession(ids[1],at('23:59'));const a=await x.planned(),b=await x.planned(t2);x.setTime(a.at);assert.equal((await x.claim(a.ticket)).data.deliver,true);assert.equal((await x.claim(b.ticket,t2)).data.reason,'DUPLIKAT');});
 await test('Old session ticket cannot be claimed by newly issued session',async x=>{await x.enable();const e=await x.planned(),t2=x.pilot.issueSession(ids[1],at('23:59'));x.setTime(e.at);assert.equal((await x.claim(e.ticket,t2)).status,403);});
 await test('Explicit logout invalidates previously planned bell',async x=>{await x.enable();const e=await x.planned();assert.equal((await x.call('/v3/logout',x.tokens[1],'POST')).status,200);x.setTime(e.at);assert.equal((await x.claim(e.ticket)).status,401);});
 await test('Session expiry after plan invalidates pending event',async x=>{await x.enable();const token=x.pilot.issueSession(ids[1],at('08:25')+1000);const e=await x.planned(token);x.setTime(e.at+1001);assert.equal((await x.claim(e.ticket,token)).status,401);});
 await test('Config revision changes invalidate old ticket',async x=>{await x.enable();const e=await x.planned();await x.enable({transition:false});x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.reason,'CONFIG_CHANGED');});
 await test('Schedule revision or holiday after planning invalidates old ticket',async x=>{await x.enable();const e=await x.planned();x.snapshot('test-r2',false);x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.reason,'SNAPSHOT_BERUBAH');});
 await test('Deactivation and changed role after issue cannot retain privilege',async x=>{x.pilot.setFixtureAccount(ids[0],{role:'guru'});assert.equal((await x.call('/v3/config',x.tokens[0])).status,401);});
 await test('Foreign Origin rejected; no CORS permissions to web origin',async x=>{const r=await x.call('/v3/config',x.tokens[0],'GET',undefined,{Origin:'https://not-authorized.test'});assert.equal(r.status,403);});
 await test('Invalid date or future date cannot plan or replay a different day',async x=>{await x.enable();assert.equal((await x.call('/v3/plan?date=2027-01-05',x.tokens[1])).status,400);});
 await test('Unsupported HTTP routes cannot issue sessions or operate production data',async x=>{assert.equal((await x.call('/v3/issueSession',x.tokens[0],'POST',{accountId:ids[1]})).status,404);assert.equal((await x.call('/api/sync',x.tokens[0],'POST',{})).status,404);});
 await test('Trusted fixture importer rejects non-test account ID',async x=>{assert.throws(()=>x.snapshot('test-r2',true,{rows:[{...rows[0],pengampuId:'GR-08'}]}),/Invalid test snapshot/);});
 await test('Existing unmarked foreign DB refused without adding pilot tables',async x=>{
  const foreignDir=path.join(x.root,'foreign');fs.mkdirSync(foreignDir);const file=path.join(foreignDir,'bell-pilot-only.sqlite');
  const db=new DatabaseSync(file);db.exec('CREATE TABLE existing_table (secret TEXT)');db.close();
  assert.throws(()=>openPilot({file}),/Refuse non-pilot database/);
  const inspect=new DatabaseSync(file);assert.deepEqual(inspect.prepare("SELECT name FROM sqlite_master WHERE type='table'").all().map(x=>x.name),['existing_table']);inspect.close();
 });
 console.log('TOTAL '+passed+' REAL HTTP + SQLITE STAGING TESTS PASS; fixture sessions only; no portal/FCM/Android access.');
})().catch(e=>{console.error(e);process.exitCode=1;});
