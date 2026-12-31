"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),fs=require("node:fs"),os=require("node:os"),path=require("node:path");
const {openPreviewLedger,createPreviewRunner}=require("./preview-runner.cjs");
const {project,CODE_BLOB}=require("./snapshot.cjs");
const {initialState}=require("./control.cjs");
const date="2027-01-04",due=Date.parse(date+"T08:00:00+07:00");
function setup(t){
  const dir=fs.mkdtempSync(path.join(os.tmpdir(),"min4-preview-"));fs.chmodSync(dir,0o700);t.after(()=>fs.rmSync(dir,{recursive:true,force:true}));
  let now=due-1000,fail=false;
  const state={...initialState(),enabled:true};
  const portal={jadwalRevision:"TEST_ONLY",settings:{kaldikStatus:"KBM_AKTIF"},guruList:[{id:"GR-08",nama:"Waka uji"},{id:"GR-01",nama:"Guru uji"}],tendikList:[],jadwalList:[{id:"J1",hari:"Senin",kelas:"1A",mapel:"Fiqih",pengampuId:"GR-08",jamKeMulai:1,jtm:1,jamStr:"08:00 - 08:35"}]};
  const accountMetadata=[{ptkId:"GR-08",role:"wakakur",active:true},{ptkId:"GR-01",role:"guru",active:true}];
  const makeSource=c=>({isKaldikKbmActiveForDate:()=>c.kaldikStatus==="KBM_AKTIF",getDailyBellBaseTimeline_:()=>({isKbm:true,events:[{id:"MASUK",timeStr:"08:00",title:"Masuk",narration:"Masuk."}]}),getMaxJamForDay:()=>1,computeJamStrByDay:()=>"08:00 - 08:35"});
  const readCurrent=async()=>{if(fail)throw new Error("SOURCE_UNAVAILABLE");return {state:structuredClone(state),snapshot:project({state:portal,accountMetadata,capturedAt:now,confirmedCoverage:{from:date,to:date},sourceCodeBlob:CODE_BLOB,...makeSource(portal.settings)})}};
  const runner=()=>createPreviewRunner({readCurrent,makeSource,ledger:openPreviewLedger(dir),clock:()=>now});
  return {dir,runner,state,portal,time:t=>{now=t},badSource:()=>{fail=true},goodSource:()=>{fail=false}};
}
test("scheduled tick records only GR-08; real private file contains no message or recipient",async t=>{
  const f=setup(t),r=f.runner();assert.equal((await r.tick()).pendingCount,1);assert.equal(fs.readdirSync(f.dir).length,0);
  f.time(due);const result=await r.tick();assert.equal(result.delivery,false);assert.equal(result.records[0].status,"LOCKED_PREVIEW_RECORDED");
  const file=path.join(f.dir,fs.readdirSync(f.dir)[0]);assert.equal(fs.statSync(file).mode&0o777,0o600);assert.deepEqual(JSON.parse(fs.readFileSync(file,"utf8")),{status:"PREVIEW_ONLY",recordedAt:due,dueAt:due});
});
test("two runners sharing real ledger cannot claim same preview twice",async t=>{
  const f=setup(t),a=f.runner(),b=f.runner();await Promise.all([a.tick(),b.tick()]);f.time(due);
  const rs=await Promise.all([a.tick(),b.tick()]);assert.deepEqual(rs.flatMap(r=>r.records.map(x=>x.status)).sort(),["DUPLICATE_PREVIEW","LOCKED_PREVIEW_RECORDED"]);assert.equal(fs.readdirSync(f.dir).length,1);
});
test("master OFF or calendar change at due time blocks previously queued event",async t=>{
  for(const change of [f=>{f.state.enabled=false},f=>{f.portal.settings.kaldikStatus="LIBUR_SEMESTER"}]){
    const f=setup(t),r=f.runner();await r.tick();change(f);f.time(due);assert.equal((await r.tick()).records[0].status,"REJECTED");assert.equal(fs.readdirSync(f.dir).length,0);
  }
});
test("missed window and restart never backfill a bel",async t=>{
  const f=setup(t),r=f.runner();await r.tick();f.time(due+11000);assert.equal((await r.tick()).records[0].status,"REJECTED");assert.deepEqual((await f.runner().tick()).records,[]);assert.equal(fs.readdirSync(f.dir).length,0);
});
test("source outage clears queue; recovery after due never replays",async t=>{
  const f=setup(t),r=f.runner();await r.tick();f.time(due);f.badSource();assert.equal((await r.tick()).status,"SOURCE_OR_LEDGER_BLOCKED");f.goodSource();assert.deepEqual((await r.tick()).records,[]);assert.equal(fs.readdirSync(f.dir).length,0);
});
test("nonprivate directory and non-preview claim rejected",t=>{
  const f=setup(t);assert.throws(()=>openPreviewLedger(f.dir).claim({status:"SEND"},due),/PREVIEW_ONLY/);fs.chmodSync(f.dir,0o755);assert.throws(()=>openPreviewLedger(f.dir),/NOT_PRIVATE/);
});
