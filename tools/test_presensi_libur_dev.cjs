const fs = require('fs'), vm = require('vm'), assert = require('assert'), path = require('path');
const html = fs.readFileSync(path.join(__dirname, '..', 'index.html'), 'utf8');
const slice = (a,b) => {
  const i = html.indexOf(a), j = html.indexOf(b, i + a.length);
  assert(i >= 0 && j > i, a);
  return html.slice(i,j);
};
let today = '2026-12-23', writes = 0, alerts = [], principal = false;
const ptk = {id:'GR-01', nama:'Guru Uji', nip:'', noWa:''};
const schedule = {id:'J-1', pengampuId:'GR-01', hari:'Rabu', jamKeMulai:1, jamStr:'07:15 - 09:00', jtm:3, mapel:'Matematika', kelas:'4A'};
const state = {
  settings: {namaMadrasah:'MIN 4 Batang Hari',kaldikStatus:'LIBUR_SEMESTER',kaldikGanjilMulai:'2026-07-13',kaldikGanjilSelesai:'2026-12-19',kaldikGenapMulai:'2027-01-04',kaldikGenapSelesai:'2027-06-19',kaldikLiburGanjilMulai:'2026-12-21',kaldikLiburGanjilSelesai:'2027-01-02',kaldikLiburGenapMulai:'2027-06-21',kaldikLiburGenapSelesai:'2027-07-10',kaldikSatGenapMulai:'2027-05-24',kaldikSatGenapSelesai:'2027-06-05'},
  activePtkId:ptk.id, jadwalList:[schedule], siswaList:[{id:'S-01',kelas:'4A',nama:'Siswa Uji'}],
  absensiGuruPertemuan:{'2026-12-16_J-1':{status:'Hadir',materi:'Riwayat'}},
  absensiSiswa:{}, absensiSiswaSesi:{}, jurnalKbc:[]
};
const uiState={presensiDate:today,presensiDayFilter:'TODAY',presensiGuruFilter:'ALL',presensiMateriDraft:{}};
const ctx=vm.createContext({
  state,uiState,esc:String,getTodayISO:()=>today,getDayNameIndo:()=> 'Rabu',getNowHHMM:()=> '08:00',
  showToast:(...a)=>alerts.push(a),findPtkById:()=>({data:ptk}),isKepalaOrWakakur:()=>principal,
  isActiveGuruMengajar:()=>true,getAllPtk:()=>[{data:ptk}],getValidGuruAbsRecord:k=>state.absensiGuruPertemuan[k],
  HARI_LIST:['Senin','Selasa','Rabu','Kamis','Jumat'],renderKaldikNoticeHtml:()=>'',formatRecTimeSuffix:()=> '',
  renderSessionSiswaShortcut:()=>'',renderQuickStatusBtn:()=>'<button data-quick-presensi="J-1">Hadir</button>',
  saveState:()=>writes++,sendTeacherDataPatch:()=>writes++,enqueueSyncEvent:()=>writes++,
  sendSilentGasPayload:()=>writes++,renderDashboard:()=>{},normalizeWaNumber:x=>x,getSeedWaById:()=> '',
  syncMateriToJurnalKbc:()=>writes++,renderModalContent:()=>{}
});
vm.runInContext([
  slice('      var KALDIK_MODE_MAP = {','      function buildPortalJsonExportPayload'),
  slice('      function getKaldikStatusForDate(','      function renderKaldikNoticeHtml('),
  slice('      function recordTeacherSessionAttendance(', '      window.openModal = openModal;'),
  slice('      function commitMateriFromInput(', '      document.addEventListener("input", function (e) {'),
  'function presensiModal() { var modalId="presensiGuru", titleEl={}, subEl={}, bodyEl={}; var activePtk=findPtkById(state.activePtkId).data; '+
    slice('        if (modalId === "presensiGuru") {\n          var tgl = uiState.presensiDate', '        if (modalId === "jadwalKu") {').replace(/bodyEl.innerHTML = ([^;]+);\n\s*return;/g, 'bodyEl.innerHTML = $1; return bodyEl.innerHTML;')+'}'
].join('\n'), ctx);
for (const date of ['2026-12-21','2026-12-23','2027-01-02','2027-06-21','2027-07-10']) {
  assert(ctx.isTeachingAttendanceHolidayDate(date), date);
  uiState.presensiDate=date;
  for (principal of [false,true]) {
    const rendered=ctx.presensiModal();
    assert(rendered.includes('Tidak ada kewajiban presensi mengajar'));
    assert(rendered.includes('inputPresensiDate') && rendered.includes('data-print-f4="presensiGuru"'));
    assert(!/data-quick-presensi|hadir-semua-guru|Belum Diisi|data-materi-key|Atur Per Siswa/.test(rendered));
  }
  const snapshot=JSON.stringify({state,uiState});
  for(const status of ['Hadir','Tugas','Izin','Sakit']) ctx.recordTeacherSessionAttendance('J-1',date,status,'Libur');
  ctx.commitMateriFromInput({hasAttribute:()=>true,getAttribute:()=>date+'_J-1',value:'Materi libur'});
  assert.equal(writes,0,'no save, patch, journal, or send');
  assert.equal(JSON.stringify({state,uiState}),snapshot,'no data changes');
}
assert(alerts.length >= 25);
assert(!ctx.isTeachingAttendanceHolidayDate('2026-12-16'),'historical susulan remains available during current holiday');
uiState.presensiDate='2026-12-16';principal=false;
assert(ctx.presensiModal().includes('data-quick-presensi'),'historical date remains editable');
today='2027-01-04';uiState.presensiDate=today;
assert(!ctx.isTeachingAttendanceHolidayDate(today),'KBM auto resumes');
assert(ctx.presensiModal().includes('data-quick-presensi'));
ctx.recordTeacherSessionAttendance('J-1',today,'Hadir','Materi aktif');
assert.equal(state.absensiGuruPertemuan[today+'_J-1'].status,'Hadir');
assert.equal(state.absensiSiswa[today]['S-01'],'H');
assert(writes > 0);
assert.equal(state.absensiGuruPertemuan['2026-12-16_J-1'].materi,'Riwayat');
assert(!ctx.isTeachingAttendanceHolidayDate('2027-05-24'), 'assessment policy unchanged');
today='2027-12-01';
assert(ctx.isTeachingAttendanceHolidayDate(today),'manual holiday effective today');
assert(ctx.isTeachingAttendanceHolidayDate('2026-12-23'),'past explicit holiday remains locked');
for (const guard of ['tglAll','sTgl','aTgl','cTgl','dtVal']) {
  assert(html.includes('if (blockTeachingAttendanceOnHoliday('+guard+')) return;'),guard);
}
console.log('PASS: holiday UI/read-only, teacher and leadership, blocked saves/status/material and student auto-attendance; historical data unchanged, active KBM and retrospective entries available, bell/assessment policy unchanged.');
