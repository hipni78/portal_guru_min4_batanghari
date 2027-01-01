// Run: node tests/lckh.test.js
const fs=require("node:fs");
const vm=require("node:vm");
const path=require("node:path");
const html=fs.readFileSync(path.join(__dirname,"..","index.html"),"utf8");
const start=html.indexOf("      // LCKH DEV: rekap");
const end=html.indexOf("      function renderModalContent(modalId)",start);
if(start<0||end<0)throw Error("LCKH module missing");
vm.runInThisContext(html.slice(start,end));

const assert=require("node:assert/strict");
const today="2026-12-22", owner="GR-08";
const base={guruId:owner,tanggal:"2026-12-21",kelas:"3A",mapel:"Fiqih",jamKe:"1-2",materi:"Wudu"};
const a={ "2026-12-21_J1": {tanggal:"2026-12-21",pengampuId:owner,status:"Hadir"}, "2026-12-21_J2":{tanggal:"2026-12-21",pengampuId:owner,status:"Izin"} };
const linked={...base,sourceLinkKey:"J1_2026-12-21"};
assert.equal(lckhRows_([base,linked,{...base,jamKe:"1 – 2"}],a,owner,today).length,1);
assert.equal(lckhRows_([base,linked],a,owner,today)[0].verified,true);
assert.equal(lckhRows_([linked],{},owner,today).length,0);
assert.equal(lckhRows_([{...base,sourceLinkKey:"J2_2026-12-21"},base],a,owner,today).length,0);
assert.equal(lckhRows_([{...base,guruId:"GR-03"},{...base,tanggal:"2026-12-23"},{...base,materi:"-"}],a,owner,today).length,0);
assert.equal(lckhRows_([base,{...base,jamKe:"3-4"}],a,owner,today).length,2);
assert.equal(lckhRows_([base],a,owner,today)[0].jp,2);
assert.equal(lckhJam_("5-2").jp,0);
assert.equal(lckhDateValid_("2026-02-30"),false);
assert.equal(lckhPeriodMatch_("2026-10-05","2026-12","triwulan"),true);
assert.equal(lckhPeriodMatch_("2026-09-30","2026-12","triwulan"),false);
assert.equal(lckhPeriodMatch_("2025-12-22","2026-12","tahun"),false);
assert.equal(lckhPeriodMatch_("2026-11-04","2026-12","bulan"),false);
console.log("13 LCKH assertions passed");
