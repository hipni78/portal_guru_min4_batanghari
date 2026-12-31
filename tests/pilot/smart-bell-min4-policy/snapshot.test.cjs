"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),vm=require("node:vm"),fs=require("node:fs"),path=require("node:path");
const {CODE_BLOB,project,verifyStable,planAuditedDay}=require("./snapshot.cjs");
const {initialState}=require("./control.cjs");
const html=fs.readFileSync(process.env.SMART_BELL_SOURCE||path.resolve(__dirname,"../../../index.html"),"utf8");
function slice(a,b){const i=html.indexOf(a),j=html.indexOf(b,i+1);assert(i>=0&&j>i,a);return html.slice(i,j);}
function makeSource(settings){
  const ctx=vm.createContext({state:{settings},HARI_LIST:["Senin","Selasa","Rabu","Kamis","Jumat"]});
  vm.runInContext([
    slice("      function getDailyBellTimeline(dayName)","            function buildChimeWavDataUri"),
    slice("      function computeJamStrByDay(","      // Selaraskan jamStr"),
    slice("      function getMaxJamForDay(","      function scanAllJadwalConflicts("),
    slice("      var KALDIK_MODE_MAP = {","      function buildPortalJsonExportPayload"),
    slice("      function getKaldikStatusForDate(","      function renderKaldikNoticeHtml(")
  ].join("\n"),ctx);
  return Object.fromEntries(["getDailyBellBaseTimeline_","computeJamStrByDay","getMaxJamForDay","isKaldikKbmActiveForDate"].map(k=>[k,ctx[k]]));
}
const now=Date.parse("2027-01-04T06:00:00+07:00");
const person=(id,nama)=>({id,nama,nip:"PRIVATE_IGNORED",email:"PRIVATE_IGNORED"});
const row=(id,pengampuId,kelas,mapel,jamKeMulai,jtm,jamStr)=>({id,hari:"Senin",pengampuId,kelas,mapel,jamKeMulai,jtm,jamStr});
function input(){
  const state={jadwalRevision:"TEST_REV",settings:{kaldikStatus:"KBM_AKTIF",kaldikGenapMulai:"2027-01-04",kaldikGenapSelesai:"2027-06-19",kaldikLiburMulai:"2027-01-05",kaldikLiburSelesai:"2027-01-05",restrictedSwitchPin:"PRIVATE_IGNORED"},guruList:[person("GR-08","Uji Waka"),person("GR-01","Uji Guru"),person("KM-01","Uji Kepala")],tendikList:[person("TK-01","Uji Tendik")],jadwalList:[row("J1","GR-08","1A","Fiqih",1,1,"07:50 – 08:25"),row("J2","GR-01","1A","Bahasa Arab",2,1,"08:25 - 09:00")],siswaList:[{name:"PRIVATE_IGNORED"}]};
  const accountMetadata=[["GR-08","wakakur"],["GR-01","guru"],["KM-01","kepala"],["TK-01","tendik"]].map(([ptkId,role])=>({ptkId,role,active:true,hash:"PRIVATE_IGNORED"}));
  return {state,accountMetadata,capturedAt:now,confirmedCoverage:{from:"2027-01-04",to:"2027-01-10"},sourceCodeBlob:CODE_BLOB,...makeSource(state.settings)};
}
test("projection uses canonical portal schema with no unrelated fields",()=>{const p=input(),before=JSON.stringify(p.state);const x=project(p);assert.deepEqual(x.summary,{accounts:4,activeAccounts:4,blocks:2,jtm:2,rombels:1});assert(!JSON.stringify(x).includes("PRIVATE_IGNORED"));assert.equal(JSON.stringify(p.state),before);});
test("source revision and content changes invalidate snapshot",()=>{const p=input(),a=project(p);p.state.jadwalList[0].mapel="MTK";assert.notEqual(project(p).revision,a.revision);p.state.jadwalList[0].mapel="Fiqih";p.state.settings.kaldikLiburSelesai="2027-01-06";assert.notEqual(project(p).revision,a.revision);p.state.settings.kaldikLiburSelesai="2027-01-05";p.accountMetadata[1].active=false;assert.notEqual(project(p).revision,a.revision);});
test("stable ordering and capture time do not create false revisions",()=>{const p=input(),a=project(p);p.accountMetadata.reverse();p.state.jadwalList.reverse();p.capturedAt+=100;const b=project(p);assert.equal(a.revision,b.revision);assert.equal(verifyStable(a,b),b);});
test("changed or retrograde read blocks stable snapshot",()=>{const p=input(),a=project(p);p.state.jadwalRevision="OTHER";assert.throws(()=>verifyStable(a,project(p)));assert.throws(()=>verifyStable({...a,capturedAt:now+1},a));});
test("calendar must be present, coverage reviewed, range pairs valid",()=>{for(const m of [p=>delete p.state.settings,p=>delete p.state.settings.kaldikLiburSelesai,p=>p.state.settings.kaldikLiburMulai="2027-02-31",p=>delete p.confirmedCoverage,p=>p.confirmedCoverage.to="2027-01-01"]){const p=input();m(p);assert.throws(()=>project(p));}});
test("wrong source blob, absent data, invalid capture fail closed",()=>{for(const m of [p=>p.sourceCodeBlob="other",p=>delete p.state.jadwalRevision,p=>p.state.jadwalList=[],p=>p.capturedAt=-1]){const p=input();m(p);assert.throws(()=>project(p));}});
test("role or identity mismatch and missing accounts fail closed",()=>{for(const m of [p=>p.accountMetadata.pop(),p=>p.accountMetadata.push(p.accountMetadata[0]),p=>p.accountMetadata[0].role="guru",p=>p.accountMetadata[0].active=false,p=>p.state.guruList.push(p.state.guruList[0])]){const p=input();m(p);assert.throws(()=>project(p));}});
test("timetable conflict and stale jamStr fail closed",()=>{for(const m of [p=>p.state.jadwalList[0].jamStr="08:00 - 08:35",p=>p.state.jadwalList[1].pengampuId="GR-99",p=>p.state.jadwalList[1].pengampuId="TK-01",p=>p.state.jadwalList.push(row("J3","GR-08","2A","MTK",1,1,"07:50 - 08:25")),p=>p.state.jadwalList.push(row("J3","KM-01","1A","MTK",1,1,"07:50 - 08:25"))]){const p=input();m(p);assert.throws(()=>project(p));}});
test("audited plan uses actual source and approved calendar",()=>{const snapshot=project(input()),state={...initialState(),enabled:true};const x=planAuditedDay({state,snapshot,now,date:"2027-01-04",makeSource});assert.equal(x.filter(e=>e.kind==="general").length,28);assert.deepEqual(x.filter(e=>e.kind==="transition").map(e=>[e.recipientId,e.change]),[["GR-01","start"],["GR-08","end"]]);assert.deepEqual(planAuditedDay({state,snapshot,now,date:"2027-01-05",makeSource}),[]);});
test("outside reviewed coverage and mutation blocked",()=>{const snapshot=project(input()),state={...initialState(),enabled:true};assert.throws(()=>planAuditedDay({state,snapshot,now,date:"2027-01-11",makeSource}));snapshot.calendar.kaldikStatus="LIBUR_SEMESTER";assert.throws(()=>planAuditedDay({state,snapshot,now,date:"2027-01-04",makeSource}));});
