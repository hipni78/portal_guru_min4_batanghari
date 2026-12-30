'use strict';
const assert=require('node:assert/strict'),fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {openPilot}=require('../server.cjs'),{DATE,at,ids,rows}=require('../fixture.cjs');
(async()=>{
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'min4-offline-issuer-'));let pilot,clock=at('07:40');const file=path.join(root,'bell-pilot-only.sqlite');
 try{
  const start=async()=>{pilot=openPilot({file,now:()=>clock});return pilot.start();};
  let origin=await start();
  const snap=(r,kbmActive=true)=>pilot.seedSnapshot({date:DATE,revision:'test-'+r,validUntil:at('23:59'),kbmActive,rows});
  snap('one');
  const admin=pilot.issueSession(ids[0],at('23:59')),ta=pilot.issueSession(ids[1],at('23:59')),tb=pilot.issueSession(ids[2],at('23:59'));
  const cfg=await fetch(origin+'/v3/config',{method:'PUT',headers:{Authorization:'Bearer '+admin,'Content-Type':'application/json'},body:JSON.stringify({expectedRevision:1,settings:{enabled:true,breakStart:true,breakEnd:true,transition:true,notifySubjectChangeSameClass:false}})});assert.equal(cfg.status,200);
  const a=pilot.bindOfflineDevice(ta,'TEST-DEVICE-A'),b=pilot.bindOfflineDevice(tb,'TEST-DEVICE-B');
  assert.throws(()=>pilot.bindOfflineDevice(ta,'TEST-DEVICE-OTHER'),/Another designated/);
  assert.throws(()=>pilot.issueOfflineLease(ta,'TEST-DEVICE-B'),/Designated/);
  const key=pilot.offlineTestPublicKey(),l1=pilot.issueOfflineLease(ta,a.device),lb=pilot.issueOfflineLease(tb,b.device);
  assert.equal(l1.count,1);assert.equal(lb.count,1);assert.equal(l1.expires,at('08:40'));
  await pilot.close();pilot=null;origin=await start();assert.equal(pilot.offlineTestPublicKey(),key);
  const l2=pilot.issueOfflineLease(ta,a.device);assert.equal(l2.generation,l1.generation+1);
  snap('holiday',false);const l3=pilot.issueOfflineLease(ta,a.device);assert.equal(l3.count,0);
  snap('return',true);const l4=pilot.issueOfflineLease(ta,a.device);assert.equal(l4.count,1);
  clock=at('08:25')-1000;const lateRenew=pilot.issueOfflineLease(ta,a.device);
  clock=at('08:40');const l5=pilot.issueOfflineLease(ta,a.device);assert.equal(l5.count,2);assert.equal(l5.expires,at('09:40'));
  await fetch(origin+'/v3/logout',{method:'POST',headers:{Authorization:'Bearer '+ta}});
  assert.throws(()=>pilot.issueOfflineLease(ta,a.device),/Invalid test session/);
  const resp=await fetch(origin+'/v3/offline-lease',{headers:{Authorization:'Bearer '+tb}});assert.equal(resp.status,404);
  console.log('PASS issuer: real pilot HTTP session/config + SQLite, persistent ECDSA key and generation, two personal plans, one designated device/account, holiday empty, two break events, logout denied, no public lease endpoint.');
  const map={key,device:a.device,account:a.accountId,session:a.sessionId,otherDevice:b.device,otherAccount:b.accountId,otherSession:b.sessionId,now:at('07:40'),due:at('08:25'),renewNow:at('08:40'),break1:at('09:00'),break2:at('09:30')};
  for(const [k,l] of Object.entries({one:l1,two:l2,holiday:l3,restored:l4,lateRenew,breaks:l5,other:lb})){map[k+'Payload']=l.payload;map[k+'Sig']=l.signature;}
  fs.writeFileSync(process.argv[2],Object.entries(map).map(([k,v])=>k+'='+v).join('\n')+'\n',{mode:0o600});
 }finally{if(pilot)await pilot.close();fs.rmSync(root,{recursive:true,force:true});}
})().catch(e=>{console.error(e);process.exitCode=1;});
