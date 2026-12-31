"use strict";
const {createHash}=require("node:crypto");
const {planOnlineDay}=require("./control.cjs");
// Source schema audit: pure read-only projection. Only trusted, server-selected
// roster metadata and portal state fields enter this adapter. No DB/API calls.
const CODE_BLOB="54509a1c35854a044d27c6e1b9494bad1de60508";
const DAYS=["Senin","Selasa","Rabu","Kamis","Jumat"];
const RANGES=["kaldikGenap","kaldikSatGenap","kaldikSasGanjil","kaldikLibur","kaldikLiburGanjil","kaldikLiburGenap"];
const MODES=["KBM_AKTIF","UJIAN_SAS","PASCA_SAS","LIBUR_SEMESTER"];
const check=(x,m)=>{if(!x)throw new Error(m)};
const iso=s=>typeof s==="string"&&/^\d{4}-\d{2}-\d{2}$/.test(s)&&Number.isFinite(Date.parse(s+"T00:00:00Z"))&&new Date(s+"T00:00:00Z").toISOString().slice(0,10)===s;
const id=s=>typeof s==="string"&&/^(?:GR|TK|KM)-[A-Za-z0-9_-]{1,20}$/.test(s);
const nonempty=s=>typeof s==="string"&&s.trim().length>0;
const hash=x=>createHash("sha256").update(JSON.stringify(x)).digest("hex");
function project({state,accountMetadata,capturedAt,confirmedCoverage,sourceCodeBlob,computeJamStrByDay,getMaxJamForDay}){
  check(sourceCodeBlob===CODE_BLOB,"SOURCE_CODE_VERSION_UNVERIFIED");
  check(Number.isSafeInteger(capturedAt)&&capturedAt>=0,"INVALID_CAPTURE_TIME");
  check(state&&nonempty(state.jadwalRevision)&&Array.isArray(state.jadwalList)&&state.jadwalList.length>0&&Array.isArray(state.guruList)&&Array.isArray(state.tendikList),"INCOMPLETE_PORTAL_STATE");
  check(state.settings&&MODES.includes(state.settings.kaldikStatus),"MISSING_CALENDAR_STATUS");
  // Coverage is an explicit operator/authority-reviewed window, not guessed.
  check(confirmedCoverage&&iso(confirmedCoverage.from)&&iso(confirmedCoverage.to)&&confirmedCoverage.from<=confirmedCoverage.to,"CALENDAR_COVERAGE_UNCONFIRMED");
  const calendar={kaldikStatus:state.settings.kaldikStatus};
  for(const prefix of RANGES){
    const a=state.settings[prefix+"Mulai"],b=state.settings[prefix+"Selesai"];
    if((a===undefined||a==="")&&(b===undefined||b===""))continue;
    check(iso(a)&&iso(b)&&a<=b,"INVALID_CALENDAR_RANGE_"+prefix);
    calendar[prefix+"Mulai"]=a;calendar[prefix+"Selesai"]=b;
  }
  // The portal identifies GR-08 and KM-01 via auth roles; map safely.
  const people=new Map();
  for(const [items,role] of [[state.guruList,"guru"],[state.tendikList,"tendik"]]){
    for(const p of items){
      check(p&&id(p.id)&&nonempty(p.nama)&&!people.has(p.id),"INVALID_OR_DUPLICATE_GTK");
      // Teaching eligibility is sourced from the roster, not from caller-provided auth metadata.
      if(role==="tendik")check(p.rangkapMengajar===undefined||typeof p.rangkapMengajar==="boolean","INVALID_RANGKAP_MENGAJAR_FLAG");
      people.set(p.id,{ptkId:p.id,name:p.nama.trim(),role:p.id==="GR-08"?"wakakur":p.id==="KM-01"?"kepala":role,rangkapMengajar:role==="tendik"&&p.rangkapMengajar===true});
    }
  }
  check(Array.isArray(accountMetadata)&&accountMetadata.length>0,"MISSING_ACCOUNT_METADATA");
  const accounts=[],seen=new Set();
  for(const a of accountMetadata){
    check(a&&id(a.ptkId)&&people.has(a.ptkId)&&!seen.has(a.ptkId)&&typeof a.active==="boolean","UNMATCHED_OR_DUPLICATE_ACCOUNT");
    const p=people.get(a.ptkId);check(a.role===p.role,"ACCOUNT_ROLE_MISMATCH");
    seen.add(a.ptkId);accounts.push({ptkId:p.ptkId,role:p.role,active:a.active,name:p.name,rangkapMengajar:p.rangkapMengajar});
  }
  check(seen.size===people.size,"GTK_WITHOUT_ACCOUNT_METADATA");
  accounts.sort((a,b)=>a.ptkId.localeCompare(b.ptkId));
  check(accounts.some(a=>a.ptkId==="GR-08"&&a.role==="wakakur"&&a.active),"WAKAKUR_NOT_ACTIVE");
  check(typeof computeJamStrByDay==="function"&&typeof getMaxJamForDay==="function","MISSING_PORTAL_TIME_FUNCTIONS");
  const rows=[],rowIds=new Set(),occupiedTeachers=new Set(),occupiedClasses=new Set();
  for(const r of state.jadwalList){
    check(r&&nonempty(r.id)&&!rowIds.has(r.id)&&DAYS.includes(r.hari)&&nonempty(r.kelas)&&nonempty(r.mapel),"INVALID_JADWAL_ROW");
    rowIds.add(r.id);
    const person=people.get(r.pengampuId);
    check(person&&seen.has(r.pengampuId),"JADWAL_PENGAMPU_UNMATCHED");
    check(person.role!=="tendik"||person.rangkapMengajar===true,"TENDIK_TEACHING_ASSIGNMENT_UNVERIFIED");
    const start=Number(r.jamKeMulai),duration=Number(r.jtm),max=getMaxJamForDay(r.hari);
    check(Number.isInteger(start)&&start>=1&&Number.isInteger(duration)&&duration>=1&&start+duration-1<=max,"INVALID_JADWAL_SLOT");
    // Canonical time is derived from the actual portal function, not guessed.
    const canonical=computeJamStrByDay(r.hari,start,duration);
    check(typeof r.jamStr==="string"&&r.jamStr.trim().replace(/\s*[–—-]\s*/g," - ")===canonical,"JADWAL_WAKTU_MISMATCH");
    for(let i=start;i<start+duration;i++){
      const a=[r.hari,r.pengampuId,i].join("|"),b=[r.hari,r.kelas.trim(),i].join("|");
      check(!occupiedTeachers.has(a),"JADWAL_GURU_BENTROK");check(!occupiedClasses.has(b),"JADWAL_KELAS_BENTROK");
      occupiedTeachers.add(a);occupiedClasses.add(b);
    }
    rows.push({id:r.id,hari:r.hari,kelas:r.kelas.trim(),mapel:r.mapel.trim(),pengampuId:r.pengampuId,jamKeMulai:start,jtm:duration,jamStr:canonical});
  }
  rows.sort((a,b)=>a.id.localeCompare(b.id));
  const coverage={from:confirmedCoverage.from,to:confirmedCoverage.to};
  const data={sourceCodeBlob,sourceScheduleRevision:state.jadwalRevision,coverage,calendar,accounts,rows};
  const summary={accounts:accounts.length,activeAccounts:accounts.filter(a=>a.active).length,blocks:rows.length,jtm:rows.reduce((n,r)=>n+r.jtm,0),rombels:new Set(rows.map(r=>r.kelas)).size};
  return {...data,revision:hash(data),capturedAt,summary};
}
function verifyStable(first,second){
  check(first&&second&&first.revision===second.revision&&second.capturedAt>=first.capturedAt,"SNAPSHOT_CHANGED_BETWEEN_READS");
  return second;
}
// Bind existing portal functions to the SAME projected settings without writing
// to portal global state. The caller supplies factory built from audited source.
function planAuditedDay({state,snapshot,now,date,makeSource}){
  check(snapshot&&iso(date)&&date>=snapshot.coverage?.from&&date<=snapshot.coverage?.to,"DATE_OUTSIDE_REVIEWED_CALENDAR");
  const data={sourceCodeBlob:snapshot.sourceCodeBlob,sourceScheduleRevision:snapshot.sourceScheduleRevision,coverage:snapshot.coverage,calendar:snapshot.calendar,accounts:snapshot.accounts,rows:snapshot.rows};
  check(snapshot.sourceCodeBlob===CODE_BLOB&&hash(data)===snapshot.revision,"SNAPSHOT_CONTENT_MISMATCH");
  check(typeof makeSource==="function","MISSING_SOURCE_FACTORY");
  const source=makeSource(structuredClone(snapshot.calendar));
  return planOnlineDay({state,snapshot,now,date,source});
}
module.exports={CODE_BLOB,project,verifyStable,planAuditedDay};
