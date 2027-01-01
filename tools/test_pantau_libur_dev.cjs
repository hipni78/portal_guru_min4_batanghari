const fs = require('fs'), vm = require('vm'), assert = require('assert'), path = require('path');
const html = fs.readFileSync(path.join(__dirname,'..','index.html'),'utf8');
function part(a,b) {
  const i=html.indexOf(a), j=html.indexOf(b,i+a.length);
  assert(i>=0&&j>i,a);return html.slice(i,j);
}
let today='2026-12-23', restricted=true, writes=0, toasts=0, opened=[];
const jadwal=[{id:'J-1',hari:'Rabu',kelas:'4A',mapel:'Matematika',jtm:3,jamKeMulai:1,jamStr:'07:15–09:00',pengampuId:'GR-01'},
{id:'J-2',hari:'Rabu',kelas:'4A',mapel:'Bahasa Indonesia',jtm:2,jamKeMulai:4,jamStr:'09:30–10:40',pengampuId:'GR-01'}];
const ptk={id:'GR-01',nama:'Guru Uji',waliKelas:'4A'};
const state={settings:{kaldikStatus:'LIBUR_SEMESTER',kaldikLiburGanjilMulai:'2026-12-21',kaldikLiburGanjilSelesai:'2027-01-02',kaldikGenapMulai:'2027-01-04',kaldikGenapSelesai:'2027-06-19',toleransiMenit:10},
 activePtkId:'GR-01',jadwalList:jadwal,guruList:[ptk],siswaList:Array.from({length:23},(_,i)=>({id:'S-'+i,nama:'Siswa '+i,kelas:'4A'})),absensiGuruPertemuan:{},absensiSiswa:{'2026-12-16':{'S-0':'S'}},absensiSiswaVerified:{}};
const uiState={pantauDate:today,siswaDate:today,siswaKelas:'4A',pantauKelas:'ALL',pantauTab:'siswa',siswaMode:'collective'};
let target;
const ctx=vm.createContext({state,uiState,esc:String,getTodayISO:()=>today,getDayNameIndo:()=> 'Rabu',
  getTeacherRombelScope:()=>({isRestricted:restricted,rombels:['4A'],daySessions:jadwal,allSessions:jadwal,label:'Wali Kelas 4A',waliKelas:'4A'}),
  findPtkById:()=>({data:ptk}),getValidGuruAbsRecord:k=>state.absensiGuruPertemuan[k],
  getScheduleTimingStatus:()=>({isLate:false,phase:'TOLERANSI'}),isSiswaKelasVerified:()=>false,
  getInitials:()=> 'SU',getNowHHMM:()=> '08:00',showToast:()=>toasts++,saveState:()=>writes++,
  sendTeacherDataPatch:()=>writes++,enqueueSyncEvent:()=>writes++,markSiswaKelasVerified:()=>writes++,
  renderDashboard:()=>{},renderModalContent:()=>{},openModal:(...args)=>opened.push(args),getAllPtk:()=>[{data:ptk}],
  ROMBEL_LIST:['4A'],formatRecTimeSuffix:()=>'',HARI_LIST:['Senin','Selasa','Rabu','Kamis','Jumat']});
const wrapModal=(name,end)=> 'function '+name+'(){var modalId="'+(name==='studentModal'?'presensiSiswa':'pantauAbsen')+'",titleEl={},subEl={},bodyEl={};'+part(
  name==='studentModal'?'        if (modalId === "presensiSiswa") {\n          var sDate':'        if (modalId === "pantauAbsen") {\n          var pDate', end).replace(/bodyEl.innerHTML = ([^;]+);\n\s*return;/g,'bodyEl.innerHTML = $1; return bodyEl.innerHTML;')+'}';
vm.runInContext([
part('      var KALDIK_MODE_MAP = {','      function buildPortalJsonExportPayload'),
part('      function getKaldikStatusForDate(','      function renderKaldikNoticeHtml('),
wrapModal('studentModal','        if (modalId === "pantauAbsen") {\n          var pDate'),
wrapModal('monitorModal','        if (modalId === "jamMengajar") {'),
'function setSiswa(target){'+part('        var setSiswaAttBtn = target.closest("[data-set-siswa-att]");','        var pantauTabBtn')+'}',
'function jumpSiswa(target){'+part('        var jumpPresSiswaBtn = target.closest("[data-jump-presensi-siswa]");','        var pantauKelasBtn')+'}',
'function sessionSiswa(target){'+part('        var openSiswaKelasBtn = target.closest("[data-open-siswa-kelas]");','        var menuPresetBtn')+'}',
'function bulkSiswa(act){if(false){}'+part('          } else if (act === "verify-siswa-kelas") {','          } else if (act === "jadwal-isi-contoh") {').replace(/^\s*\}/,'')+'}}'
].join('\n').replace('if(false){} else if','if(false){} else if'),ctx);
const fake=(attrs)=>({closest:()=>({getAttribute:k=>attrs[k]||''})});
for(const date of ['2026-12-21','2026-12-23','2027-01-02']) {
  uiState.pantauDate=uiState.siswaDate=date;
  for(restricted of [true,false]){
    for(const [render,id] of [[ctx.monitorModal,'inputPantauDate'],[ctx.studentModal,'inputSiswaDate']]){
      const out=render();
      assert(out.includes('Tidak ada kewajiban presensi guru dan siswa'));
      assert(out.includes('0 Sesi')&&out.includes('0 JTM')&&out.includes(id)&&out.includes('Cetak Riwayat F4'));
      assert(!/Belum Absen Guru|Default Hadir|H:23|data-jump-presensi-siswa|data-set-siswa-att|siswa-semua-hadir|verify-siswa-kelas|Belum:23/.test(out));
    }
  }
  const data=JSON.stringify(state);
  ctx.setSiswa(fake({'data-set-siswa-att':'S-0','data-att-val':'H'}));
  ctx.jumpSiswa(fake({'data-jump-presensi-siswa':'4A'}));
  ctx.sessionSiswa(fake({'data-open-siswa-kelas':'4A','data-siswa-tgl':date}));
  ctx.bulkSiswa('verify-siswa-kelas');ctx.bulkSiswa('siswa-semua-hadir');
  assert.equal(JSON.stringify(state),data,'holiday data unchanged');
  assert.equal(writes,0);assert.equal(opened.length,0);
}
assert(toasts>=15);
today='2027-01-04'; uiState.pantauDate=uiState.siswaDate=today; restricted=true;uiState.pantauTab='siswa';
assert(ctx.studentModal().includes('data-set-siswa-att'));
assert(ctx.monitorModal().includes('Jadwal Tatap Muka Hari'));
ctx.setSiswa(fake({'data-set-siswa-att':'S-0','data-att-val':'H'}));
assert.equal(state.absensiSiswa[today]['S-0'],'H');assert(writes>0);
uiState.pantauDate='2026-12-16';ctx.jumpSiswa(fake({'data-jump-presensi-siswa':'4A'}));
assert.equal(opened.at(-1)[1],'2026-12-16');
assert.equal(state.absensiSiswa['2026-12-16']['S-0'],'S');
assert(html.includes('uiState.siswaDate = selectedAttendanceDate || getTodayISO();'));
console.log('PASS: student monitoring and input holiday gate, teacher/admin, zero session/JTM, no fabricated default attendance, individual and bulk writes blocked, selected date preserved, active date and existing records retained.');
