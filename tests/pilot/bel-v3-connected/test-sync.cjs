'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {DatabaseSync}=require('node:sqlite');
const {openPilot}=require('./server.cjs'),{openStagingSource,openReadonlyAdapter}=require('./staging-source.cjs');
const {harness}=require('./harness.cjs'),{DATE,at,ids,fixture,rows,importFixture}=require('./fixture.cjs');
const settings={enabled:true,breakStart:true,breakEnd:true,transition:true,notifySubjectChangeSameClass:false};
let passed=0;
async function check(name,run){await run();++passed;console.log('PASS '+name);}
async function signedHarness(run){
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'min4-source-sync-'));let clock=at('06:30');
 const db=path.join(root,'bell-pilot-only.sqlite'),source=openStagingSource();
 let pilot,origin,adapter;
 try{
  await source.start();source.seed(fixture());
  function open(){return openPilot({file:db,now:()=>clock});}
  pilot=open();origin=await pilot.start();
  const makeAdapter=(opts={})=>openReadonlyAdapter({origin:source.origin,...source.credentials(),now:()=>clock,...opts});
  adapter=makeAdapter();const imported=await adapter.sync(pilot,DATE);
  const tokens=ids.map(id=>pilot.issueSession(id,at('23:59')));
  const http=async(route,token=tokens[0],method='GET',body)=>{const r=await fetch(origin+route,{method,headers:{Authorization:'Bearer '+token,...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});return {status:r.status,data:await r.json()};};
  const enabled=await http('/v3/config',tokens[0],'PUT',{expectedRevision:1,settings});assert.equal(enabled.status,200);
  const x={source,imported,tokens,http,makeAdapter,root,db,get pilot(){return pilot;},sync:()=>adapter.sync(pilot,DATE),
   setTime:t=>{clock=t;},plan:async(token=tokens[1])=>(await http('/v3/plan',token)).data,
   ticket:async(token=tokens[1],time='08:25')=>{const e=(await http('/v3/plan',token)).data.events.find(x=>x.timeStr===time);assert(e);return e;},
   claim:(ticket,token=tokens[1])=>http('/v3/claim',token,'POST',{ticket}),
   preview:async(time='08:25')=>(await http('/v3/preview?time='+time)).data,
   restart:async()=>{await pilot.close();pilot=open();origin=await pilot.start();adapter=makeAdapter();}
  };
  await run(x);
 }finally{if(pilot)await pilot.close();await source.close();fs.rmSync(root,{recursive:true,force:true});}
}
(async()=>{
 await check('Local identical fixture read 20 times preserves effective revision and leaves bel enabled',async()=>{
  const x=await harness();try{
   await x.call('/v3/config',x.tokens[0],'PUT',{expectedRevision:1,settings});
   const rev=(await x.call('/v3/me')).data.snapshotRevision;
   for(let i=0;i<20;i++){const got=x.importData(fixture());assert.equal(got.status,'UNCHANGED');assert.equal(got.revision,rev);}
   const p=(await x.call('/v3/preview?time=08:25')).data;assert.equal(p.snapshotRevision,rev);assert.equal(p.recipients.filter(y=>y.recipient).length,2);
  }finally{await x.close();}
 });
 await check('Local JSON whitespace, key and row order do not alter revision',async()=>{
  const x=await harness();try{
   const rev=(await x.call('/v3/me')).data.snapshotRevision;
   const f=fixture({assignments:[...rows].reverse().map(r=>Object.fromEntries(Object.entries(r).reverse()))});
   fs.writeFileSync(x.file,JSON.stringify(Object.fromEntries(Object.entries(f).reverse()),null,2));
   const got=importFixture(x.pilot,x.file,DATE,at('06:30'));assert.equal(got.status,'UNCHANGED');assert.equal(got.revision,rev);
  }finally{await x.close();}
 });
 await check('Signed authenticated source uses separate HTTP port; only intended accounts receive',()=>signedHarness(async x=>{
  assert.equal(x.imported.status,'IMPORTED');const p=await x.preview();assert.deepEqual(p.recipients.filter(y=>y.recipient).map(y=>y.id),[ids[1],ids[2]]);
  const before=x.source.stats();const anonymous=await fetch(x.source.origin+'/snapshot?date='+DATE);assert.equal(anonymous.status,401);
  const forbidden=await fetch(x.source.origin+'/snapshot?date='+DATE,{method:'PUT',headers:{Authorization:'Bearer '+x.source.credentials().readToken},body:'{}'});assert.equal(forbidden.status,405);assert.deepEqual(x.source.stats(),before);
 }));
 await check('Repeated signed read keeps active ticket and no database revision or source data change',()=>signedHarness(async x=>{
  const e=await x.ticket(),first=x.imported.revision,stats=x.source.stats();
  for(let i=0;i<10;i++){const r=await x.sync();assert.equal(r.status,'UNCHANGED');assert.equal(r.revision,first);}
  assert.equal(x.source.stats().mutations,stats.mutations);x.setTime(e.at);const c=await x.claim(e.ticket);assert(c.data.deliver);assert.equal(c.data.playSound,false);
 }));
 await check('12 concurrent sync requests coalesce into a single read; duplicate grants still rejected',()=>signedHarness(async x=>{
  const n=x.source.stats().reads,e=await x.ticket();const r=await Promise.all(Array.from({length:12},()=>x.sync()));assert(r.every(y=>y.status==='UNCHANGED'));assert.equal(x.source.stats().reads,n+1);
  x.setTime(e.at);const claims=await Promise.all(Array.from({length:12},()=>x.claim(e.ticket)));assert.equal(claims.filter(y=>y.data.deliver).length,1);
 }));
 await check('Same source survives SQLite/server restart without invalidating outstanding decision',()=>signedHarness(async x=>{
  const e=await x.ticket(),rev=x.imported.revision;await x.restart();const r=await x.sync();assert.equal(r.revision,rev);assert.equal(r.status,'UNCHANGED');x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.deliver,true);
 }));
 await check('New holiday revision silences everyone and invalidates prior pending ticket',()=>signedHarness(async x=>{
  const e=await x.ticket();x.source.seed(fixture({revision:'2',kbmActive:false}));const r=await x.sync();assert.equal(r.status,'UPDATED');assert.notEqual(r.revision,x.imported.revision);assert.equal((await x.preview('09:00')).recipients.filter(y=>y.recipient).length,0);x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.reason,'SNAPSHOT_BERUBAH');
 }));
 await check('Changed schedule resets decision, A to B to A uses new unique revision',()=>signedHarness(async x=>{
  const e=await x.ticket();x.source.seed(fixture({revision:'2',assignments:rows.filter(r=>r.pengampuId!==ids[2])}));await x.sync();assert.deepEqual((await x.preview()).recipients.filter(y=>y.recipient).map(y=>y.id),[ids[1]]);
  x.source.seed(fixture({revision:'3'}));const r=await x.sync();assert.notEqual(r.revision,x.imported.revision);x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.reason,'SNAPSHOT_BERUBAH');
 }));
 await check('Rejected rollback persists across database restart, valid latest source recovers with new revision',()=>signedHarness(async x=>{
  const e=await x.ticket();x.source.seed(fixture({revision:'2'}));const r=await x.sync();await x.restart();x.source.seed(fixture({revision:'1'}));await assert.rejects(x.sync(),/rollback/);assert.equal((await x.plan()).snapshotVerified,false);
  x.source.seed(fixture({revision:'2'}));const recovered=await x.sync();assert.equal(recovered.status,'RESTORED');assert.notEqual(recovered.revision,r.revision);assert.notEqual(recovered.revision,x.imported.revision);
  x.setTime(e.at);assert.equal((await x.claim(e.ticket)).data.reason,'SNAPSHOT_BERUBAH');
 }));
 await check('Same signed version with different content rejected; invalid snapshot cannot be replayed',()=>signedHarness(async x=>{
  x.source.seed(fixture({revision:'1',kbmActive:false}));await assert.rejects(x.sync(),/conflict/);assert.equal((await x.plan()).snapshotVerified,false);assert.equal((await x.preview()).recipients.filter(y=>y.recipient).length,0);
 }));
 await check('Source outage fails closed; same authenticated export restores with a fresh ticket only',()=>signedHarness(async x=>{
  const old=await x.ticket();x.source.mode('UNAVAILABLE');await assert.rejects(x.sync(),/unavailable/);const invalid=await x.plan();assert(!invalid.snapshotVerified);assert.equal(invalid.events.length,0);await assert.rejects(x.sync());assert.equal((await x.plan()).snapshotRevision,invalid.snapshotRevision);
  x.source.mode('NORMAL');const r=await x.sync();assert.equal(r.status,'RESTORED');assert.notEqual(r.revision,x.imported.revision);const fresh=await x.ticket();x.setTime(old.at);assert.equal((await x.claim(old.ticket)).data.reason,'SNAPSHOT_BERUBAH');assert.equal((await x.claim(fresh.ticket)).data.deliver,true);
 }));
 await check('Forged signatures, tampered body, replay nonce, redirect and oversized response fail closed',()=>signedHarness(async x=>{
  for(const mode of ['BAD_SIGNATURE','TAMPER_BODY','REPLAY_NONCE','REDIRECT','TOO_LARGE']){x.source.mode(mode);await assert.rejects(x.sync());assert.equal((await x.plan()).snapshotVerified,false);}
  x.source.mode('NORMAL');assert.equal((await x.sync()).status,'RESTORED');
 }));
 await check('Wrong read credential and wrong verification key rejected, non-loopback address refused before fetch',()=>signedHarness(async x=>{
  assert.throws(()=>x.makeAdapter({origin:'https://not-a-pilot.example'}),/loopback/);
  await assert.rejects(x.makeAdapter({readToken:'A'.repeat(43)}).sync(x.pilot,DATE));assert.equal((await x.plan()).snapshotVerified,false);
  await assert.rejects(x.makeAdapter({key:Buffer.alloc(32)}).sync(x.pilot,DATE),/signature/);assert.equal((await x.plan()).snapshotVerified,false);
 }));
 await check('Expired signed source and new-day plan cannot reuse previous day alerts',()=>signedHarness(async x=>{
  x.setTime(at('23:59'));await assert.rejects(x.sync());const lateToken=x.pilot.issueSession(ids[1],at('23:59')+3600000);assert.equal((await x.plan(lateToken)).snapshotVerified,false);
  x.setTime(at('23:59')+60000);const token=x.pilot.issueSession(ids[1],at('23:59')+3600000);const plan=await x.plan(token);assert.equal(plan.events.length,0);assert.equal(plan.snapshotVerified,false);
 }));
 await check('Non-KBM weekend explicitly imported as valid silent plan',async()=>{
  const x=await harness();try{
   const date='2027-01-09';const time=Date.parse(date+'T06:30:00+07:00');const validUntil=Date.parse(date+'T23:59:00+07:00');
   x.setTime(time);fs.writeFileSync(x.file,JSON.stringify(fixture({date,validUntil,kbmActive:false,assignments:[]})));
   assert.equal(importFixture(x.pilot,x.file,date,time).status,'IMPORTED');const token=x.pilot.issueSession(ids[1],validUntil);
   const r=await x.call('/v3/plan',token);assert.equal(r.status,200);assert.equal(r.data.snapshotVerified,true);assert.equal(r.data.events.length,0);
  }finally{await x.close();}
 });
 await check('Source invalid rows: real account or overlapping teacher assignment never accepted',()=>signedHarness(async x=>{
  for(const f of [fixture({revision:'2',assignments:[{...rows[0],pengampuId:'GR-08'}]}),fixture({revision:'2',assignments:[rows[0],rows[0]]})]){
   x.source.seed(f);await assert.rejects(x.sync());assert.equal((await x.plan()).snapshotVerified,false);
  }
 }));
 await check('Deactivated/reactivated account cannot revive old session or ticket',()=>signedHarness(async x=>{
  const e=await x.ticket();x.pilot.setFixtureAccount(ids[1],{active:false});x.pilot.setFixtureAccount(ids[1],{active:true});assert.equal((await x.http('/v3/plan',x.tokens[1])).status,401);
  const freshToken=x.pilot.issueSession(ids[1],at('23:59'));const newEvent=await x.ticket(freshToken);x.setTime(e.at);assert.equal((await x.claim(e.ticket,x.tokens[1])).status,401);assert.equal((await x.claim(newEvent.ticket,freshToken)).data.deliver,true);
 }));
 await check('Role reversal and forced password-change clearing require new test session',()=>signedHarness(async x=>{
  x.pilot.setFixtureAccount(ids[0],{role:'guru'});x.pilot.setFixtureAccount(ids[0],{role:'wakakur'});assert.equal((await x.http('/v3/config')).status,401);
  x.pilot.setFixtureAccount(ids[1],{mustChange:true});assert.equal((await x.http('/v3/plan',x.tokens[1])).status,403);
  x.pilot.setFixtureAccount(ids[1],{mustChange:false});assert.equal((await x.http('/v3/plan',x.tokens[1])).status,401);
  const t=x.pilot.issueSession(ids[1],at('23:59'));assert.equal((await x.http('/v3/plan',t)).status,200);
 }));
 await check('Signed source cannot be replaced by local importer or direct fixture interface',()=>signedHarness(async x=>{
  const f=path.join(x.root,'bell-snapshot-test.json');fs.writeFileSync(f,JSON.stringify(fixture({revision:'99',kbmActive:true})));
  assert.throws(()=>importFixture(x.pilot,f,DATE,at('06:30')),/source kind/);assert.equal((await x.plan()).snapshotVerified,false);
  assert.throws(()=>x.pilot.seedSnapshot({date:DATE,revision:'test-r99',validUntil:at('23:59'),kbmActive:true,rows}),/source kind/);
  assert.equal((await x.sync()).status,'RESTORED');
 }));
 console.log('TOTAL '+passed+' new synchronization/security tests PASS; actual localhost source HTTP + pilot HTTP/SQLite; no live data or sound');
})().catch(e=>{console.error(e);process.exitCode=1;});
