const fs=require('fs'),vm=require('vm'),assert=require('assert'),path=require('path');
const html=fs.readFileSync(path.resolve(__dirname,'../index.html'),'utf8');
const start=html.indexOf('      (function initGuruDocumentExports_() {'),end=html.indexOf('\n      })();',start)+12;
const src=html.slice(start,end).replace('window.openUnduhanGuruModal=renderModal;', 'window.openUnduhanGuruModal=renderModal; window.__test={buildAdminF4,newAdminFilters,setAttendanceSemester,makeDocx,makeXlsx,makePdf,renderPrint};');
const cls=['1A','1B','1C','2A','2B','2C','3A','3B','3C','4A','4B','4C','5A','5B','5C','6A','6B'];
const g=[{id:'GR-08',nama:'WAKAKUR UJI',jenisGuru:'Guru Mata Pelajaran',mapel:['Fiqih'],nip:'000000000000000001'},{id:'GR-01',nama:'WALI KELAS UJI',jenisGuru:'Guru Kelas',waliKelas:'4A',mapel:['Matematika'],nip:'000000000000000002'},{id:'GR-02',nama:'GURU MAPEL UJI',jenisGuru:'Guru Mata Pelajaran',mapel:['Bahasa Arab'],nip:'000000000000000003'}];
const state={activePtkId:'GR-08',settings:{namaMadrasah:'MIN 4 Batang Hari',alamatMadrasah:'Jalan Jenderal Sudirman • Email: contoh@example.invalid',tahunPelajaran:'2026/2027',semester:'Genap',namaKepala:'KEPALA UJI',nipKepala:'000000000000000004',kaldikGanjilMulai:'2026-07-13',kaldikGanjilSelesai:'2026-12-19',kaldikGenapMulai:'2027-01-04',kaldikGenapSelesai:'2027-06-19'},guruList:g,tendikList:[],jadwalList:[
{id:'J1',hari:'Senin',kelas:'4A',jamKeMulai:1,jamStr:'07:50 - 09:00',jtm:2,mapel:'Matematika',pengampuId:'GR-01',pengampuType:'guru'},
{id:'J2',hari:'Selasa',kelas:'4A',jamKeMulai:1,jamStr:'07:15 - 08:25',jtm:2,mapel:'Bahasa Arab',pengampuId:'GR-02',pengampuType:'guru'},
{id:'J3',hari:'Rabu',kelas:'5A',jamKeMulai:3,jamStr:'08:25 - 09:00',jtm:1,mapel:'Fiqih',pengampuId:'GR-08',pengampuType:'guru'}],
siswaList:[{id:'S1',kelas:'4A',nama:'SISWA UJI 4A',nisn:'0000000001',jk:'L'},{id:'S2',kelas:'5A',nama:'SISWA UJI 5A',nisn:'0000000002',jk:'P'},{id:'S3',kelas:'4A',nama:'SISWA UJI BELUM DIABSEN',nisn:'0000000003',jk:'L'}],
absensiSiswa:{'2026-12-16':{S2:'H'},'2026-12-17':{S1:'S'},'2026-12-23':{S1:'H',S2:'H'}},
absensiGuruPertemuan:{'2026-12-23_J1':{tanggal:'2026-12-23',nama:g[1].nama,pengampuId:'GR-01',kelas:'4A',status:'Hadir',mapel:'Matematika',jamStr:'07:15 - 09:00',waktu:'07:15',materi:'CATATAN LIBUR UJI'},'2026-12-16_J3':{tanggal:'2026-12-16',nama:g[0].nama,pengampuId:'GR-08',kelas:'5A',status:'Hadir',mapel:'Fiqih',jamStr:'08:25 - 09:00',waktu:'08:25',materi:'CATATAN AKTIF UJI'}},
nilaiRdm:{'4A_Matematika_S1':{sum1:80,sum2:90,sas:95}},rdmMateri:{'4A_Matematika_sum2':{materi:'Pecahan',kktp:75}},jurnalKbc:[{guruId:'GR-08',guru:g[0].nama,tanggal:'2026-12-16',kelas:'5A',mapel:'Fiqih',materi:'MATERI WAKAKUR UJI',pilar:[]},{guruId:'GR-02',guru:g[2].nama,tanggal:'2026-12-16',kelas:'4A',mapel:'Bahasa Arab',materi:'MATERI GURU LAIN UJI',pilar:[]},{guruId:'GR-01',guru:g[1].nama,tanggal:'2026-12-17',kelas:'4A',mapel:'Matematika',materi:'MATERI GURU KELAS UJI',pilar:[]}]};
for(let i=0;i<17;i++)if(!state.siswaList.some(s=>s.kelas===cls[i]))state.siswaList.push({id:'S'+(i+10),kelas:cls[i],nama:'SISWA UJI '+cls[i],nisn:'00000000'+String(i+10),jk:'P'});
const uiState={rdmKelas:'4A',rdmMapel:'Matematika',rdmSubTab:'sum2'};
const context=vm.createContext({state,uiState,document:{addEventListener(){},getElementById(){return null;}},window:{},TextEncoder,Uint8Array,Uint32Array,DataView,atob,console,Date,ROMBEL_LIST:cls,MAPEL_LIST:['Fiqih','Bahasa Arab','Matematika'],getTodayISO:()=> '2026-12-24',isMenuAllowedForRole:(m,p)=>p.data.id==='GR-08',getRoleKeyOfPtk:()=> 'WAKAKUR',findPtkById:id=>({data:g.find(p=>p.id===id)}),isValidGuruAbsRecord:r=>r&&r.waktu&&['Hadir','Tugas','Izin','Sakit'].includes(r.status),isTeachingAttendanceHolidayDate:d=>d>='2026-12-21'&&d<='2027-01-02',formatMonthIndo:m=>new Intl.DateTimeFormat('id-ID',{year:'numeric',month:'long',timeZone:'UTC'}).format(new Date(m+'-01T00:00:00Z')),getMaxJamForDay:d=>d==='Jumat'?5:d==='Senin'?8:9,computeJamStrByDay:()=> '07:15 - 07:50',buildPtkCodeAndColorMap:()=>({byId:Object.fromEntries(g.map((p,i)=>[p.id,{code:'G'+i,nama:p.nama,bg:['#fde68a','#bae6fd','#bbf7d0'][i]}]))}),getMapelShortCodeMatrix:m=>({Matematika:'MTK','Bahasa Arab':'B.ARAB',Fiqih:'FIKIH'})[m]});
vm.runInContext(src,context);const api=context.window.__test;
const report=(type,over={})=>api.buildAdminF4({...api.newAdminFilters(type),...over});
const before=JSON.stringify(state),uiBefore=JSON.stringify(uiState);
const ganjil={semester:'Ganjil',month:'2026-12',date:'2026-12-19'};
for(const type of ['presensiGuru','presensiSiswa']){
 const f=api.newAdminFilters(type);assert.equal(f.semester,'Genap');assert.equal(f.month,'2027-01');assert.equal(f.date,'2027-01-04');
 const d=report(type);assert(d.meta.some(x=>x[0]==='Semester'&&x[1]==='Genap'));assert(d.meta.some(x=>x[0]==='Periode'&&x[1]==='Januari 2027'));assert(d.meta.some(x=>x[0]==='Status Kaldik'&&x[1].includes('belum dimulai')));
 assert(d.meta.some(x=>x[0]==='Status Data'&&x[1].includes('Belum ada')));
 assert(!JSON.stringify(d.rows).includes('CATATAN AKTIF UJI'));
 const switched=api.setAttendanceSemester(f,'Ganjil');assert.equal(switched.month,'2026-12');assert.equal(switched.date,'2026-12-19');
 assert.throws(()=>report(type,{semester:'Genap',month:'2026-12'}),/Bulan di luar semester/);
 assert.throws(()=>report(type,{semester:'Ganjil',period:'day',date:'2027-01-04'}),/Tanggal di luar semester/);
 assert(report(type,{...ganjil,period:'semester'}).meta.some(x=>x[0]==='Periode'&&x[1]==='13 Juli 2026 s.d. 19 Desember 2026'));
}
let p=report('presensiGuru');assert.equal(p.rows.length,0);
p=report('presensiGuru',ganjil);assert.equal(p.rows.length,1);assert(!JSON.stringify(p.rows).includes('CATATAN LIBUR UJI'));assert(p.meta.some(x=>x[0]==='Semester'&&x[1]==='Ganjil'));
assert.equal(p.fileBase.includes('Ganjil'),true);
p=report('presensiGuru',{semester:'ALL',month:'2026-12'});assert.equal(p.rows.length,1);assert(p.summary.includes('dikecualikan (1)'));
p=report('presensiGuru',{...ganjil,guruMode:'rekap'});assert.equal(p.rows.length,1);assert.equal(p.rows[0][7],1);assert.equal(p.rows[0][1],g[0].nama);
p=report('presensiSiswa',ganjil);assert.equal(new Set(p.rows.map(r=>r[1])).size,17);
assert.equal(p.headers[10],'Jumlah Hari');assert(p.widths[10]>=9);
let s=p.rows.find(r=>r[2]==='0000000001');assert.deepEqual(Array.from(s.slice(5)),[0,1,0,0,0,1]);
s=p.rows.find(r=>r[2]==='0000000003');assert.equal(s[9],1);assert.equal(s[10],1);
p=report('presensiSiswa',{semester:'ALL',period:'day',date:'2026-12-23'});assert(p.rows.every(r=>r[5]==='Libur'));
p=report('presensiSiswa',{month:'2027-02'});assert(p.rows.every(r=>r[10]===0));
p=report('presensiSiswa',{semester:'ALL',period:'all'});assert(p.meta.some(x=>x[0]==='Semester'&&x[1].includes('Lintas')));
state.absensiSiswa['2027-01-04']={S1:'H'};
state.absensiSiswa['2027-01-05']={S1:'I'};
state.absensiGuruPertemuan['2027-01-04_J1']={...state.absensiGuruPertemuan['2026-12-16_J3'],tanggal:'2027-01-04',materi:'CATATAN GENAP UJI'};
p=report('presensiGuru',{period:'semester'});assert.equal(p.rows.length,1);assert(JSON.stringify(p.rows).includes('CATATAN GENAP UJI'));
p=report('presensiGuru',{...ganjil,period:'semester'});assert(!JSON.stringify(p.rows).includes('CATATAN GENAP UJI'));
p=report('presensiSiswa',{period:'semester'});s=p.rows.find(r=>r[2]==='0000000001');assert.deepEqual(Array.from(s.slice(5)),[1,0,1,0,0,2]);
p=report('presensiSiswa',{...ganjil,period:'semester'});s=p.rows.find(r=>r[2]==='0000000001');assert.deepEqual(Array.from(s.slice(5)),[0,1,0,0,0,1]);
delete state.absensiSiswa['2027-01-04'];delete state.absensiSiswa['2027-01-05'];delete state.absensiGuruPertemuan['2027-01-04_J1'];
p=report('nilaiRdm',{nilai:'sum2'});assert(p.title.includes('SUM2'));assert(p.rows.some(r=>r[3]===90));assert.equal(p.guru,g[1].nama);
p=report('nilaiRdm');assert(p.rows.some(r=>r[15]===89)); // average 85*60% + SAT 95*40%
p=report('jurnalKbc');assert.equal(p.rows.length,3);assert.equal(new Set(p.rows.map(r=>r[2])).size,3);assert(p.rows.some(r=>r[7].includes('BA:')));
p=report('jurnalKbc',{jurnal:'kelas'});assert.equal(p.rows.length,1);assert.equal(p.rows[0][2],g[1].nama);
p=report('jadwalGuruKelas',{kelas:'4A',guru:'GR-01'});assert.equal(p.rows.length,1);assert.equal(p.rows[0][5],'Matematika');
p=report('jadwalGuruMapel');assert.equal(p.rows.length,2);
p=report('jadwalPerKelas',{kelas:'4A'});assert.equal(p.rows.length,2);assert.equal(p.guru,g[1].nama);assert.equal(p.signerRole,'Wali Kelas 4A');
p=report('jadwalKeseluruhan');assert.equal(p.headers.length,20);assert.equal(p.rows.filter(r=>r[1]!=="*").length,40);assert(p.summary.includes('5 JTM'));assert(p.rows.some(r=>r.includes('MTK\nG1')));
const colorByCode={G0:'FDE68A',G1:'BAE6FD',G2:'BBF7D0'};
assert.equal(p.legend.length,3);
for(const e of p.legend){assert.equal(e.bg,colorByCode[e.code]);assert.equal(e.name,g[Number(e.code.slice(1))].nama);}
for(const [i,r] of p.rows.entries())for(const [j,v] of r.entries()){
 const code=String(v).split('\n')[1];
 if(colorByCode[code])assert.equal(p.cellPaint[i][j],colorByCode[code]);
}
assert(!p.cellPaint[p.rows.findIndex(r=>r[1]==='*')]);
const single=report('jadwalKeseluruhan',{kelas:'4A'});assert.equal(single.legend.length,2);
assert.equal(single.headers.length,4);
assert(single.legend.every(e=>e.code==='G1'||e.code==='G2'));

const types=['presensiGuru','presensiSiswa','nilaiRdm','jurnalKbc','jadwalGuruMapel','jadwalPerKelas','jadwalGuruKelas','jadwalKeseluruhan'];
for(const type of types){
 p=report(type,type==='presensiGuru'||type==='presensiSiswa'?ganjil:{});assert(p.rows.length);assert(Math.abs(p.widths.reduce((a,b)=>a+b,0)-100)<1e-6);
 const pdf=api.makePdf(p),doc=api.makeDocx(p),xls=api.makeXlsx(p),print=api.renderPrint(p);
 const dayCol=type==="jadwalKeseluruhan"?0:type.startsWith("jadwal")?1:-1;
 const starts=dayCol<0?[]:p.rows.map((row,i)=>i===0||row[dayCol]!==p.rows[i-1][dayCol]?i:-1).filter(i=>i>=0);
 assert.equal((print.match(/data-day-start="true"/g)||[]).length,starts.length);
 assert.equal((Buffer.from(pdf).toString('latin1').match(/0 0 0 RG 1\.7 w /g)||[]).length,starts.length);
 assert.equal((Buffer.from(doc).toString('utf8').match(/<w:top w:val="single" w:sz="14" w:color="253B36"\/>/g)||[]).length,starts.length*p.headers.length);
 const rawSheet=Buffer.from(xls).toString('utf8');
 const xfs=Array.from(rawSheet.match(/<cellXfs[^>]*>(.*?)<\/cellXfs>/s)[1].matchAll(/<xf [^>]+>/g),m=>m[0]);
 const firstDayCells=Array.from(rawSheet.matchAll(/<c r="[A-Z]+[0-9]+" s="(\d+)"/g)).filter(m=>xfs[Number(m[1])].includes('borderId="3"')).length;
 if(type==='jadwalKeseluruhan'){
   assert(print.includes('KETERANGAN KODE &amp; WARNA GURU')||print.includes('KETERANGAN KODE & WARNA GURU'));
   for(const color of Object.values(colorByCode)){
     assert(print.includes('background:#'+color));
     assert(Buffer.from(doc).includes(Buffer.from('w:fill="'+color+'"')));
     assert(rawSheet.includes('rgb="FF'+color+'"'));
     const rgb=color.match(/../g).map(v=>String(Math.round(parseInt(v,16)/255*100)/100)).join(' ');
     assert(Buffer.from(pdf).includes(Buffer.from(rgb+' rg ')));
   }
 }
 assert.equal(firstDayCells,starts.length*p.headers.length);
  assert(Buffer.from(pdf).subarray(0,8).toString()==='%PDF-1.4');assert(Buffer.from(doc).subarray(0,2).toString()==='PK');assert(Buffer.from(xls).subarray(0,2).toString()==='PK');assert(print.includes('KEMENTERIAN AGAMA REPUBLIK INDONESIA'));assert(print.includes(p.signerRole));
 const dir=process.argv[2];if(dir){fs.mkdirSync(dir,{recursive:true});fs.writeFileSync(path.join(dir,type+'.pdf'),pdf);fs.writeFileSync(path.join(dir,type+'.docx'),doc);fs.writeFileSync(path.join(dir,type+'.xlsx'),xls);}
}
// Teacher paints must not suppress the thick boundary if a day starts directly at a lesson.
context.computeJamStrByDay=()=> '07:00 - 07:35';
p=report('jadwalKeseluruhan');
const raw=Buffer.from(api.makeXlsx(p)).toString('utf8');
const paintXfs=Array.from(raw.match(/<cellXfs[^>]*>(.*?)<\/cellXfs>/s)[1].matchAll(/<xf [^>]+>/g),m=>m[0]);
assert(paintXfs.some(x=>x.includes('borderId="3"')&&Number(x.match(/fillId="(\d+)"/)[1])>=6));
context.computeJamStrByDay=()=> '07:15 - 07:50';
p=report('jadwalPerKelas',{paper:'A4'});assert(Buffer.from(api.makePdf(p)).includes(Buffer.from('/MediaBox [0 0 595.28 841.89]')));
assert.equal(JSON.stringify(state),before);assert.equal(JSON.stringify(uiState),uiBefore);
state.activePtkId='GR-01';assert.throws(()=>report('presensiGuru'),/khusus Wakakur/);
console.log('PASS: 8 report types, 17 rombels, semester default, term isolation, holiday filtering without mutations, filter scope, RDM calculation, journal identity, grid, teacher color legend, day boundaries, file signatures, PDF size, admin access.');
