"use strict";
const {test}=require("node:test"), assert=require("node:assert/strict"), vm=require("node:vm"), fs=require("node:fs"), path=require("node:path");
const {planDay}=require("./policy.cjs");
const html=fs.readFileSync(process.env.SMART_BELL_SOURCE||path.resolve(__dirname,"../../../index.html"),"utf8");
function slice(a,b){const i=html.indexOf(a),j=html.indexOf(b,i+1);assert(i>=0&&j>i,a);return html.slice(i,j);}
const settings={kaldikStatus:"KBM_AKTIF",kaldikLiburMulai:"2027-01-05",kaldikLiburSelesai:"2027-01-05",kaldikSatGenapMulai:"2027-01-06",kaldikSatGenapSelesai:"2027-01-06"};
const ctx=vm.createContext({state:{settings},HARI_LIST:["Senin","Selasa","Rabu","Kamis","Jumat"]});
vm.runInContext([
 slice("      function getDailyBellTimeline(dayName)","            function buildChimeWavDataUri"),
 slice("      function computeJamStrByDay(","      // Selaraskan jamStr"),
 slice("      function getMaxJamForDay(","      function scanAllJadwalConflicts("),
 slice("      var KALDIK_MODE_MAP = {","      function buildPortalJsonExportPayload"),
 slice("      function getKaldikStatusForDate(","      function renderKaldikNoticeHtml(")
].join("\n"),ctx);
const source=Object.fromEntries(["getDailyBellBaseTimeline_","computeJamStrByDay","getMaxJamForDay","isKaldikKbmActiveForDate"].map(k=>[k,ctx[k]]));
const row=(id,kelas,mapel,start,jtm,hari="Senin")=>({pengampuId:id,kelas,mapel,jamKeMulai:start,jtm,hari});
const accounts=[1,2,3,4].map(i=>({id:"G"+i,role:"guru",active:true})).concat({id:"T1",role:"tendik",active:true});
const rows=[row("G1","1A","Fiqih",1,2),row("G2","2A","MTK",1,1),row("G2","2B","Bahasa Arab",2,1),row("G3","3A","Fiqih",2,1)];
const input=()=>({date:"2027-01-04",revision:"fixture-1",accounts:structuredClone(accounts),rows:structuredClone(rows),policy:{enabled:true,mode:"auto",general:true,transition:true,perAccount:{}},source});
const general=x=>x.filter(e=>e.kind==="general"),transition=x=>x.filter(e=>e.kind==="transition");
test("actual portal general times and all enabled GTK",()=>{const x=planDay(input());assert.equal(general(x).length,35);assert.equal(general(x).filter(e=>e.time==="12:40").length,5);assert(general(x).every(e=>e.narration.startsWith("Assalamualaikum")));});
test("actual Monday times, only switch/start not continuing teacher or tendik",()=>{const x=transition(planDay(input()));assert.deepEqual(x.map(e=>[e.recipientId,e.time,e.change]),[["G2","08:25","switch"],["G3","08:25","start"]]);});
test("teacher finishes and no new assignment",()=>{const p=input();p.rows=[row("G1","1A","Fiqih",1,1)];assert.deepEqual(transition(planDay(p)).map(e=>e.change),["end"]);});
test("adjacent same class and mapel do not notify",()=>{const p=input();p.rows=[row("G1","1A","Fiqih",1,1),row("G1","1A","Fiqih",2,1)];assert.equal(transition(planDay(p)).length,0);});
test("global disable and manual mode",()=>{const p=input();p.policy.enabled=false;assert.deepEqual(planDay(p),[]);p.policy.enabled=true;p.policy.mode="manual";assert.deepEqual(planDay(p),[]);});
test("all-bell opt-out for one account survives master off/on",()=>{const p=input();p.policy.perAccount.G2={enabled:false};p.policy.enabled=false;assert.deepEqual(planDay(p),[]);p.policy.enabled=true;assert(!planDay(p).some(e=>e.recipientId==="G2"));assert(planDay(p).some(e=>e.recipientId==="G3"));});
test("individual types independent",()=>{const p=input();p.policy.perAccount.G2={general:false};assert(!general(planDay(p)).some(e=>e.recipientId==="G2"));assert(transition(planDay(p)).some(e=>e.recipientId==="G2"));p.policy.perAccount.G2={transition:false};assert(general(planDay(p)).some(e=>e.recipientId==="G2"));assert(!transition(planDay(p)).some(e=>e.recipientId==="G2"));});
test("global types independent",()=>{const p=input();p.policy.general=false;assert.equal(general(planDay(p)).length,0);assert.equal(transition(planDay(p)).length,2);p.policy.general=true;p.policy.transition=false;assert.equal(general(planDay(p)).length,35);assert.equal(transition(planDay(p)).length,0);});
test("exact portal calendar holidays, exam, weekend block",()=>{for(const date of ["2027-01-05","2027-01-06","2027-01-09","2027-01-10"]){const p=input();p.date=date;assert.deepEqual(planDay(p),[]);}});
test("Friday recess ends 09:30 and all general events only",()=>{const p=input();p.date="2027-01-08";p.rows=[];const x=planDay(p);assert.equal(general(x).length,25);assert.equal(general(x).filter(e=>e.time==="09:30").length,5);});
test("schedule changes reflected without mutating source",()=>{const p=input();let old=JSON.stringify(p.rows);const x=planDay(p);assert.equal(JSON.stringify(p.rows),old);p.rows=p.rows.filter(r=>r.pengampuId!=="G3");p.revision="fixture-2";const y=planDay(p);assert(!transition(y).some(e=>e.recipientId==="G3"));assert(y.every(e=>e.revision==="fixture-2"));assert(x.every(e=>e.revision==="fixture-1"));});
test("WIB instant and unique receiver-time",()=>{const x=planDay(input());assert.equal(x.find(e=>e.time==="08:25").at,Date.parse("2027-01-04T08:25:00+07:00"));assert.equal(new Set(x.map(e=>e.recipientId+"|"+e.at)).size,x.length);});
test("missing or invalid settings and timetable fail closed",()=>{for(const edit of [p=>delete p.policy.enabled,p=>delete p.policy.perAccount,p=>p.policy.perAccount.UNKNOWN={enabled:false},p=>p.rows.push(row("UNKNOWN","1A","Fiqih",1,1)),p=>p.rows.push(row("G1","2A","Fiqih",1,1)),p=>p.rows.push(row("G4","2A","Fiqih",9,1)),p=>p.date="2027-02-31",p=>p.revision=""]){const p=input();edit(p);assert.throws(()=>planDay(p));}});
test("inactive account excluded from all events",()=>{const p=input();p.accounts.find(a=>a.id==="G2").active=false;assert(!planDay(p).some(e=>e.recipientId==="G2"));});
