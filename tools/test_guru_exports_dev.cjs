const fs=require('fs'),vm=require('vm'),assert=require('assert'),path=require('path');
const root=path.resolve(__dirname,'..'),html=fs.readFileSync(path.join(root,'index.html'),'utf8');
const start=html.indexOf('      (function initGuruDocumentExports_() {'),end=html.indexOf('\n      })();',start)+12;
assert(start>html.indexOf('var state = loadState();')&&end<html.indexOf('function safeBootPortalApp()'),'export must read boot state, not fallback globals');
const src=html.slice(start,end).replace('window.openUnduhanGuruModal=renderModal;', 'window.openUnduhanGuruModal=renderModal; window.__test={buildGuruDocument,makeDocx,makeXlsx,makePdf,renderPrint,preview,downloadOffice};');
const logo=html.match(/var LOGO_KEMENAG_URI = "(data:image\/png;base64,[^"]+)";/)[1];
const g={id:'GR-TEST',nama:'ABDULLAH MUAZ, S.Pd (UJI)',nip:'000123456789012345',waliKelas:'4A'};
const other={id:'GR-LAIN',nama:'GURU LAIN',nip:'000000000000000001'};
const day=['Senin','Selasa','Rabu','Kamis','Jumat'];
const schedule=[];let i=0;
for(const d of day){
 const blocks=d==='Jumat'?3:5;
 for(let b=0;b<blocks;b++)schedule.push({id:'J-'+(++i),pengampuId:g.id,hari:d,kelas:'4A',mapel:['Matematika','Bahasa Indonesia','Pendidikan Pancasila','IPAS','Seni Budaya'][b],jamKeMulai:b*2+1,jtm:b===4?1:2,jamStr:'07:15 - 08:25'});
}
schedule.push({id:'J-OTHER',pengampuId:other.id,hari:'Senin',kelas:'4A',mapel:'Bahasa Arab',jtm:3,jamKeMulai:11,jamStr:'12:40 - 13:40'});
schedule.reverse();
const state={activePtkId:g.id,guruList:[g,other],tendikList:[],settings:{namaMadrasah:'MIN 4 Batang Hari',alamatMadrasah:'Jalan. Jendral Sudirman RT. 25 RW. 07 Kelurahan Muara Bulian • Email: contoh@example.invalid',namaKepala:'RAMLINA, S.Pd.I (UJI)',nipKepala:'000111222333444555',tahunPelajaran:'2026/2027',semester:'Genap'},jadwalList:schedule,
  siswaList:[{id:'S1',kelas:'4A',nama:'Siswa dengan nama panjang untuk memeriksa tata letak',nisn:'0001234567',jk:'L'},{id:'S2',kelas:'4A',nama:'Siswa Uji Kedua',nisn:'0000000019',jk:'P'}],
  absensiSiswa:{'2026-12-23':{S1:'S'}},
  absensiGuruPertemuan:{r:{pengampuId:g.id,tanggal:'2026-12-16',kelas:'4A',mapel:'Matematika',jamStr:'07:15–09:00',status:'Hadir',materi:'Materi uji: '+('Pembelajaran berbasis penalaran dan diskusi. '.repeat(9)),waktu:'07:15'},other:{pengampuId:other.id,tanggal:'2026-12-16',status:'Hadir',waktu:'07:15'}},
  jurnalKbc:[{guruId:g.id,tanggal:'2026-12-16',kelas:'4A',mapel:'Matematika',materi:'Materi panjang. '.repeat(25),pilar:['Cinta ilmu','Cinta diri dan sesama'],refleksi:'Refleksi untuk pengujian.'},{guruId:other.id,kelas:'4A',materi:'TIDAK BOLEH MASUK'}]};
const mockDoc={addEventListener(){},getElementById(){return null;}};
class FixedDate extends Date {static now(){return Date.parse("2026-12-23T17:15:00Z");}}
const ctx=vm.createContext({Date:FixedDate,state,uiState:{},window:{},document:mockDoc,TextEncoder,Uint8Array,Uint32Array,DataView,atob,console,LOGO_KEMENAG_URI:logo,getTodayISO:()=> '2026-12-24',
findPtkById:id=>({data:state.guruList.find(x=>x.id===id)}),isMenuAllowedForRole:()=>true,getTeacherRombelScope:()=>({isRestricted:true,rombels:['4A','6B'],waliKelas:'4A',allSessions:state.jadwalList.filter(x=>x.pengampuId===g.id)}),
isValidGuruAbsRecord:r=>!!r.waktu,isTeachingAttendanceHolidayDate:date=>date>='2026-12-21'&&date<='2027-01-02',showToast(){}});
vm.runInContext(src,ctx);const api=ctx.window.__test;
function unzipStore(bytes){
 const files={},b=Buffer.from(bytes);let off=0;
 while(b.readUInt32LE(off)===0x04034b50){
  assert.equal(b.readUInt16LE(off+8),0);let len=b.readUInt32LE(off+18),n=b.readUInt16LE(off+26),extra=b.readUInt16LE(off+28);
  let name=b.subarray(off+30,off+30+n).toString(),dataStart=off+30+n+extra;files[name]=b.subarray(dataStart,dataStart+len);off=dataStart+len;
 }
 assert.equal(b.readUInt32LE(off),0x02014b50);assert.equal(b.readUInt32LE(b.length-22),0x06054b50);return files;
}
assert(html.includes('if (modalId === "unduhanGuru") return ["GURU","GURU_PENGAMPU","WAKAKUR","KEPALA"]'));
const before=JSON.stringify(state);
assert(api.buildGuruDocument('jadwalKelas','6B').title.endsWith('4A'),'unassigned class cannot be exported');
const ids=['jadwalGuru','jadwalKelas','absensiGuru','absensiKelas','jurnalKbc'];
for(const id of ids){
 const p=api.buildGuruDocument(id,'4A','2026-12-23');
 assert(p.meta.some(m=>m[0]==='Semester'&&m[1]==='Genap'));assert.equal(p.nip,g.nip);assert.equal(p.signingDate,'24 Desember 2026');
 assert.equal(p.rows.length,id==='jadwalGuru'?23:id==='jadwalKelas'?24:id==='absensiGuru'?1:id==='absensiKelas'?2:1);
 assert.equal(p.widths.reduce((a,b)=>a+b,0),100);
 if(id==='jadwalGuru'){assert.equal(p.rows[0][1],'Senin');assert.equal(p.rows.at(-1)[1],'Jumat');assert(p.summary.includes('42 JTM'));}
 if(id==='absensiKelas'){assert(p.rows.every(r=>r[5].startsWith('Libur')));assert(p.rows.some(r=>r[1]==='0001234567'));}
 if(id==='jurnalKbc')assert(!JSON.stringify(p.rows).includes('TIDAK BOLEH MASUK'));
 const doc=api.makeDocx(p),xls=api.makeXlsx(p),pdf=api.makePdf(p),print=api.renderPrint(p),zd=unzipStore(doc),zx=unzipStore(xls);
 assert(zd['[Content_Types].xml']&&zd['word/document.xml']&&zd['word/media/logo.png']);
 assert(zd['word/document.xml'].toString().includes('w:tblHeader'));assert(zd['word/document.xml'].toString().includes(g.nip));
 assert(zx['xl/worksheets/sheet1.xml'].toString().includes('inlineStr'));assert(!/<pane\b/.test(zx['xl/worksheets/sheet1.xml'].toString()),"No frozen or split panes; the signatures must be reachable on small screens");assert(zx['xl/worksheets/sheet1.xml'].toString().includes('activeCell="A1" sqref="A1"'));
 assert(zd['word/document.xml'].toString().includes('<w:gridCol w:w="1860"/>'));
 assert(zx['xl/drawings/drawing1.xml']&&zx['xl/media/logo.png']&&zx['xl/drawings/_rels/drawing1.xml.rels']);
 assert(zx['xl/worksheets/sheet1.xml'].toString().includes('rIdLogoDrawing'));
 const signature="Muara Bulian, 24 Desember 2026";
 assert(zd['word/document.xml'].toString().includes(signature));
 const sheet=zx['xl/worksheets/sheet1.xml'].toString(),last=String.fromCharCode(64+p.headers.length);
 assert(sheet.includes(signature)&&print.includes(signature));
 assert(sheet.includes('mergeCell ref="A1:'+last+'1"'),'Excel kop centered across full table');
 for(let r=1;r<=5;r++)assert(sheet.includes('mergeCell ref="A'+r+':'+last+r+'"'));
 const kopHeights=[15,15,18,13,13];
 for(let r=1;r<=5;r++)assert(sheet.includes('<row r="'+r+'" ht="'+kopHeights[r-1]+'" customHeight="1">'),'Compact Excel letterhead row '+r);
 assert(zx['xl/drawings/drawing1.xml'].toString().includes('<xdr:rowOff>93124</xdr:rowOff>'),'Logo vertically centered in compact header');

 let line=sheet.match(/<row r="6"[^>]*>(.*?)<\/row>/)[1];
 for(let c=0;c<p.headers.length;c++)assert(line.includes('<c r="'+String.fromCharCode(65+c)+'6" s="8"'),"Full-width border in Excel");
 assert(!sheet.includes('mergeCell ref="A6:'+last+'6"'),'border cells are explicitly separate');
 assert(Buffer.from(pdf).includes(Buffer.from('<'+Buffer.from(signature).toString('hex')+'>')));

 assert(Buffer.from(pdf).subarray(0,8).toString()==='%PDF-1.4');
 assert(Buffer.from(pdf).includes(Buffer.from('/MediaBox [0 0 '+(p.landscape?'935.43 609.45':'609.45 935.43')+']')));
 assert(Buffer.from(pdf).includes(Buffer.from('/PrintScaling /None')));
 assert(print.includes('<colgroup>')&&print.includes('ug-meta')&&print.includes('KEMENTERIAN AGAMA REPUBLIK INDONESIA'));
 if(process.argv[2]){fs.mkdirSync(process.argv[2],{recursive:true});fs.writeFileSync(path.join(process.argv[2],id+'.docx'),doc);fs.writeFileSync(path.join(process.argv[2],id+'.xlsx'),xls);fs.writeFileSync(path.join(process.argv[2],id+'.pdf'),pdf);fs.writeFileSync(path.join(process.argv[2],id+'.html'),'<html><head><meta charset="utf-8"><style>@page{size:'+(p.landscape?'330mm 215mm':'215mm 330mm')+';margin:15mm}table{border-collapse:collapse}th,td{border:1px solid #222}thead{display:table-header-group}tr{break-inside:avoid}</style></head><body>'+print+'</body></html>');}
}
// A long report must paginate rather than clip or silently omit rows.
const stress=api.buildGuruDocument('jurnalKbc','4A');
stress.rows=Array.from({length:80},(_,i)=>[i+1,'2026-12-16','4A','Matematika','Isi materi '+i+' '+('Data pembelajaran. '.repeat(i===5?300:4)),'Cinta ilmu','Refleksi '+i]);
const stressPdf=api.makePdf(stress), stressText=Buffer.from(stressPdf).toString('latin1');
assert(Number(stressText.match(/\/Type \/Pages \/Count (\d+)/)[1])>2);
if(process.argv[2])fs.writeFileSync(path.join(process.argv[2],'stress.pdf'),stressPdf);
assert.equal(JSON.stringify(state),before,'export must not modify live state');
state.activePtkId='MISSING';assert.throws(()=>api.buildGuruDocument('jadwalGuru','4A'),/Akun/);
state.activePtkId=g.id;state.jadwalList=[];const empty=api.buildGuruDocument('jadwalGuru','4A');assert(api.renderPrint(empty).includes('Belum ada data'));
assert(!html.includes('application/msword;charset=utf-8'));
console.log('PASS: actual active account, 5 types, sorted schedule, same identity, holiday attendance, data isolation, true DOCX/XLSX with fixed tables and F4 print, no state mutation.');
