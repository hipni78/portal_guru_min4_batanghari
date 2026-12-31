"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict");
const {preparePilotEnvelope}=require("./delivery-adapter.cjs");
const {initialState}=require("./control.cjs");
const {project,planAuditedDay,CODE_BLOB}=require("./snapshot.cjs");
const date="2027-01-04", start=Date.parse(date+"T07:59:50+07:00");
function makeSource(calendar){return {
  isKaldikKbmActiveForDate:d=>calendar.kaldikStatus==="KBM_AKTIF"&&d===date,
  getDailyBellBaseTimeline_:()=>({isKbm:true,events:[{id:"MASUK",timeStr:"08:00",title:"Masuk",narration:"Masuk madrasah."}]}),
  getMaxJamForDay:()=>2,computeJamStrByDay:(_d,i,n)=>["08:00","08:35"][i-1]+" - "+["08:35","09:10"][i+n-2]
};}
function fixture(){
  const portal={jadwalRevision:"TEST_ONLY",settings:{kaldikStatus:"KBM_AKTIF"},guruList:[{id:"GR-08",nama:"Waka uji"},{id:"GR-01",nama:"Guru uji"}],tendikList:[],jadwalList:[{id:"J1",hari:"Senin",kelas:"1A",mapel:"Fiqih",pengampuId:"GR-08",jamKeMulai:1,jtm:1,jamStr:"08:00 - 08:35"},{id:"J2",hari:"Senin",kelas:"1A",mapel:"Bahasa Arab",pengampuId:"GR-01",jamKeMulai:2,jtm:1,jamStr:"08:35 - 09:10"}]};
  const accountMetadata=[{ptkId:"GR-08",role:"wakakur",active:true},{ptkId:"GR-01",role:"guru",active:true}];
  const build=(capturedAt)=>project({state:portal,accountMetadata,capturedAt,confirmedCoverage:{from:date,to:date},sourceCodeBlob:CODE_BLOB,...makeSource(portal.settings)});
  const state={...initialState(),enabled:true},snapshot=build(start);
  const events=planAuditedDay({state,snapshot,now:start,date,makeSource});
  function args(kind="general",recipient="GR-08"){
    const event=events.find(e=>e.kind===kind&&e.recipientId===recipient),now=event.at;
    return {event:structuredClone(event),state:structuredClone(state),snapshot:build(now-1000),now,makeSource};
  }
  return {args,portal,build};
}
test("general bell maps to APK data only, GR-08 and locked",()=>{
  const a=fixture().args(),p=preparePilotEnvelope(a);
  assert.equal(p.status,"LOCKED_PREVIEW_ONLY");assert.equal(p.delivery,false);assert.equal(p.recipientId,"GR-08");
  assert.deepEqual(Object.keys(p.message).sort(),["android","data"]);assert.equal(p.message.data.kind,"MIN4_SPECIAL_BELL");
  assert.equal(p.message.data.tone,"UMUM");assert.equal(p.message.data.recipientPtk,"GR-08");assert.match(p.message.data.eventId,/^[0-9a-f]{32}$/);
  assert.ok(Object.values(p.message.data).every(v=>typeof v==="string"));assert.equal(p.message.android.ttl,"10s");
});
test("transition uses own teaching change and existing KHUSUS tone",()=>{
  const a=fixture().args("transition"),p=preparePilotEnvelope(a);assert.equal(p.message.data.tone,"KHUSUS");
  assert.match(p.message.data.message,/Fiqih di kelas 1A/);assert.equal(p.message.data.title,"Selesai mengajar");
});
test("other account never receives an envelope even when planned",()=>{
  for(const kind of ["general","transition"])assert.throws(()=>preparePilotEnvelope(fixture().args(kind,"GR-01")),/OTHER_RECIPIENT_LOCKED/);
});
test("master off, manual mode, type off and account mute block",()=>{
  for(const patch of [{enabled:false},{mode:"manual"},{general:false},{perAccount:{"GR-08":{enabled:false}}},{perAccount:{"GR-08":{mutedUntil:Date.parse(date+"T09:00:00+07:00")}}}]){
    const a=fixture().args();Object.assign(a.state,patch);assert.throws(()=>preparePilotEnvelope(a),/POLICY_OR_EVENT_REJECTED/);
  }
});
test("future, late and stale source reject; valid TTL decreases",()=>{
  const a=fixture().args();assert.throws(()=>preparePilotEnvelope({...a,now:a.now-1}),/NOT_DUE/);
  assert.equal(preparePilotEnvelope({...a,now:a.now+4000}).message.android.ttl,"6s");
  assert.throws(()=>preparePilotEnvelope({...a,now:a.now+9500}),/TOO_LATE/);
  assert.throws(()=>preparePilotEnvelope({...a,now:a.now+11000}),/POLICY_OR_EVENT_REJECTED/);
  a.snapshot.capturedAt=a.now-120001;assert.throws(()=>preparePilotEnvelope(a),/POLICY_OR_EVENT_REJECTED/);
});
test("changed calendar, changed assignment, and tampering reject",()=>{
  const f=fixture(),a=f.args("transition");f.portal.settings.kaldikStatus="LIBUR_SEMESTER";
  assert.throws(()=>preparePilotEnvelope({...a,snapshot:f.build(a.now-1000)}),/POLICY_OR_EVENT_REJECTED/);
  f.portal.settings.kaldikStatus="KBM_AKTIF";f.portal.jadwalList[0].mapel="MTK";
  assert.throws(()=>preparePilotEnvelope({...a,snapshot:f.build(a.now-1000)}),/POLICY_OR_EVENT_REJECTED/);
  a.snapshot.rows[0].mapel="TAMPERED";assert.throws(()=>preparePilotEnvelope(a),/SNAPSHOT_CONTENT_MISMATCH/);
});
test("altered narration or policy version fails server-side recomputation",()=>{
  for(const patch of [{narration:"other"},{policyVersion:99},{eventId:"forged"}]){
    const a=fixture().args();Object.assign(a.event,patch);assert.throws(()=>preparePilotEnvelope(a),/POLICY_OR_EVENT_REJECTED/);
  }
});
test("manual intent cannot bypass automatic event checks",()=>{
  const a=fixture().args();a.event.status="INTENT_ONLY";a.event.recipientIds=["GR-08"];a.event.snapshotRevision=a.snapshot.revision;a.event.expiresAt=a.now+10000;
  assert.throws(()=>preparePilotEnvelope(a),/SCHEDULED_EVENT_REQUIRED/);
});
test("stable event ID across fresh snapshots and revisions, different event differs",()=>{
  const f=fixture(),a=f.args();const one=preparePilotEnvelope(a);
  const v=f.args();v.state.version=1;v.event.policyVersion=1;assert.equal(preparePilotEnvelope(v).ledgerKey,one.ledgerKey);
  f.portal.jadwalRevision="TEST_OTHER";const snapshot=f.build(a.now-1000),event=planAuditedDay({state:a.state,snapshot,now:a.now-1000,date,makeSource}).find(e=>e.kind==="general"&&e.recipientId==="GR-08");
  assert.equal(preparePilotEnvelope({...a,snapshot,event}).ledgerKey,one.ledgerKey);
  assert.notEqual(preparePilotEnvelope(fixture().args("transition")).ledgerKey,one.ledgerKey);
});
