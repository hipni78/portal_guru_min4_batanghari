'use strict';
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {clock}=require('./clock-web.json');
const DATE='2027-01-04', at=t=>Date.parse(DATE+'T'+t+':00+07:00');
const ids=['TEST-WAKA','TEST-GR-A','TEST-GR-B','TEST-GR-C','TEST-GR-D','TEST-TK-E'];
const rows=[
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:1,jtm:1,kelas:'1A',mapel:'Fiqih'},
 {pengampuId:ids[2],hari:'Senin',jamKeMulai:2,jtm:1,kelas:'1A',mapel:'Fiqih'},
 {pengampuId:ids[3],hari:'Senin',jamKeMulai:1,jtm:2,kelas:'4A',mapel:'Fiqih'},
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:3,jtm:1,kelas:'2A',mapel:'Fiqih'},
 {pengampuId:ids[1],hari:'Senin',jamKeMulai:4,jtm:1,kelas:'3A',mapel:'Fiqih'}
];
const exact=(o,ks)=>o&&typeof o==='object'&&!Array.isArray(o)&&Object.keys(o).length===ks.length&&ks.every(k=>Object.hasOwn(o,k));
function fixture({kbmActive=true,revision='1',date=DATE,validUntil=at('23:59'),assignments=rows}={}){return {scope:'TEST_ONLY',date,sourceRevision:revision,validUntil,kbmActive,rows:assignments};}
// Normalize only validated TEST_ONLY fixtures. Stable across JSON format/key/row order.
function normalizeFixture(x,expectedDate,now){
 const d=new Date(expectedDate+'T00:00:00Z');
 if(!Number.isFinite(+d)||d.toISOString().slice(0,10)!==expectedDate)throw Error('Fixture date refused');
 const day=['Minggu','Senin','Selasa','Rabu','Kamis','Jumat','Sabtu'][d.getUTCDay()];
 if(!exact(x,['scope','date','sourceRevision','validUntil','kbmActive','rows'])||x.scope!=='TEST_ONLY'||x.date!==expectedDate||
  typeof x.sourceRevision!=='string'||!/^[-a-zA-Z0-9_]{1,60}$/.test(x.sourceRevision)||typeof x.kbmActive!=='boolean'||
  !Number.isSafeInteger(x.validUntil)||!Number.isSafeInteger(now)||x.validUntil<=now||x.validUntil>Date.parse(expectedDate+'T23:59:59+07:00')||
  !Array.isArray(x.rows)||x.rows.length>1000||(!clock[day]&&(x.kbmActive||x.rows.length)))throw Error('Fixture envelope refused');
 const per=new Map(),out=[];
 for(const r of x.rows){
  if(!exact(r,['pengampuId','hari','jamKeMulai','jtm','kelas','mapel'])||!ids.includes(r.pengampuId)||r.pengampuId==='TEST-TK-E'||r.hari!==day||
   !Number.isSafeInteger(r.jamKeMulai)||!Number.isSafeInteger(r.jtm)||r.jamKeMulai<1||r.jtm<1||r.jamKeMulai+r.jtm-1>clock[day].slots.length||
   ![r.kelas,r.mapel].every(y=>typeof y==='string'&&y.trim()===y&&y.length>0&&y.length<=128))throw Error('Fixture row refused');
  for(let i=r.jamKeMulai;i<r.jamKeMulai+r.jtm;i++){const k=r.pengampuId+'|'+i;if(per.has(k))throw Error('Overlapping teacher assignment');per.set(k,true);}
  out.push({pengampuId:r.pengampuId,hari:r.hari,jamKeMulai:r.jamKeMulai,jtm:r.jtm,kelas:r.kelas,mapel:r.mapel});
 }
 out.sort((a,b)=>{const x=JSON.stringify(a),y=JSON.stringify(b);return x<y?-1:x>y?1:0;});
 return {scope:'TEST_ONLY',date:x.date,sourceRevision:x.sourceRevision,validUntil:x.validUntil,kbmActive:x.kbmActive,rows:out};
}
function readFixture(pilot,filename,expectedDate,now){
 // Read-only staging test export. Does not reach a cloud, HTTP URL or portal.
 if(!path.isAbsolute(filename)||path.basename(filename)!=='bell-snapshot-test.json'||fs.lstatSync(filename).isSymbolicLink())throw Error('Fixture path refused');
 const st=fs.statSync(filename);if(!st.isFile()||st.size>256000)throw Error('Fixture size refused');
 const x=normalizeFixture(JSON.parse(fs.readFileSync(filename)),expectedDate,now);
 // Source revision is part of the hash, so a genuine update invalidates pending tickets.
 const revision='test-'+createHash('sha256').update(JSON.stringify(x)).digest('hex');
 return pilot.seedSnapshot({date:x.date,revision,validUntil:x.validUntil,kbmActive:x.kbmActive,verified:true,rows:x.rows,sourceKind:'LOCAL_FIXTURE'});
}
function importFixture(pilot,filename,expectedDate,now){try{return readFixture(pilot,filename,expectedDate,now);}catch(e){pilot.invalidateSnapshot(expectedDate);throw e;}}
module.exports={DATE,at,ids,rows,fixture,normalizeFixture,importFixture};
