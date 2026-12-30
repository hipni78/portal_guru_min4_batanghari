'use strict';

/*
 * MIN4 candidate V3: pure routing and last-moment safety checks, offline only.
 * No access to portal state, storage, authentication, network, audio or Android.
 * "verified" inputs are placeholders for an authenticated trusted adapter;
 * never accept these flags directly from a browser/client in production.
 */
const DAYS=['Minggu','Senin','Selasa','Rabu','Kamis','Jumat','Sabtu'];
const WORKDAYS=DAYS.slice(1,6);
const DEFAULTS=Object.freeze({
  enabled:false, breakStart:true, breakEnd:true, transition:true,
  notifySubjectChangeSameClass:false, maxLateMs:10000
});
const BREAK_IDS=Object.freeze({ISTIRAHAT_1:'breakStart',SELESAI_ISTIRAHAT_1:'breakEnd',
  ISTIRAHAT_2_ISOMA:'breakStart',SELESAI_ISOMA:'breakEnd'});
const expectedSlots={Senin:8,Selasa:9,Rabu:9,Kamis:9,Jumat:5};
const isTime=x=>typeof x==='string'&&/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(x);
function dateDay(iso){
  if(typeof iso!=='string'||!/^\d{4}-\d{2}-\d{2}$/.test(iso))return null;
  const d=new Date(iso+'T00:00:00Z');
  if(!Number.isFinite(+d)||d.toISOString().slice(0,10)!==iso)return null;
  return DAYS[d.getUTCDay()];
}
const stamp=(iso,hm)=>Date.parse(iso+'T'+hm+':00+07:00');
const str=x=>typeof x==='string'&&x.trim()!==''&&x.length<=128;
const live=(a,now)=>a&&a.verified===true&&str(a.accountId)&&str(a.sessionId)
  &&Number.isFinite(a.expiresAt)&&a.expiresAt>now;
const validSnapshot=(s,now)=>s&&s.verified===true&&str(s.revision)&&str(s.date)
  &&Number.isFinite(s.validUntil)&&s.validUntil>now&&Array.isArray(s.staff)&&Array.isArray(s.rows);
function normalizeSettings(x){
  const s={...DEFAULTS,...x};
  if(!['enabled','breakStart','breakEnd','transition','notifySubjectChangeSameClass'].every(k=>typeof s[k]==='boolean')
     ||!Number.isInteger(s.maxLateMs)||s.maxLateMs<0||s.maxLateMs>30000) return null;
  return s;
}
function clockFor(clock,day){
  const c=clock&&clock[day]; if(!c||!Array.isArray(c.slots)||c.slots.length!==expectedSlots[day]
    ||!Array.isArray(c.breaks)) return null;
  let last=null; const gaps=[];
  for(const x of c.slots){
    if(!x||!isTime(x.start)||!isTime(x.end)||x.start>=x.end||(last&&last.end>x.start)) return null;
    if(last&&last.end<x.start) gaps.push(last.end,x.start);
    last=x;
  }
  const expected=day==='Jumat'?['ISTIRAHAT_1','SELESAI_ISTIRAHAT_1']:
    ['ISTIRAHAT_1','SELESAI_ISTIRAHAT_1','ISTIRAHAT_2_ISOMA','SELESAI_ISOMA'];
  if(gaps.length!==expected.length||c.breaks.length!==expected.length) return null;
  if(c.breaks.some((b,i)=>!b||b.id!==expected[i]||b.timeStr!==gaps[i]))return null;
  return c;
}
function ownSlots(rows,accountId,day,size){
  const result=Array(size).fill(null);
  for(const row of rows){
    if(!row||row.pengampuId!==accountId) continue;
    if(!WORKDAYS.includes(row.hari)) return null;
    if(row.hari!==day) continue;
    const first=Number(row.jamKeMulai), count=Number(row.jtm);
    if(!Number.isInteger(first)||!Number.isInteger(count)||first<1||count<1||
      first+count-1>size||!str(row.kelas)||!str(row.mapel))return null;
    const value={kelas:row.kelas.trim(),mapel:row.mapel.trim()};
    for(let i=first-1;i<first+count-1;i++){
      if(result[i]&&(result[i].kelas!==value.kelas||result[i].mapel!==value.mapel))return null;
      result[i]=value;
    }
  }
  return result;
}
function change(before,after,subjectChange){
  if(!before&&!after)return null;
  if(!before)return {type:'MULAI',next:after};
  if(!after)return {type:'SELESAI',previous:before};
  if(before.kelas!==after.kelas)return {type:'PINDAH_KELAS',previous:before,next:after};
  if(subjectChange&&before.mapel!==after.mapel)return {type:'GANTI_MAPEL',previous:before,next:after};
  return null;
}
function planDay({snapshot,session,settings,clock,now}){
  const reject=reason=>({events:[],reason,personalValid:false});
  if(!Number.isFinite(now))return reject('WAKTU_INVALID');
  const cfg=normalizeSettings(settings); if(!cfg||!cfg.enabled)return reject('FITUR_NONAKTIF');
  if(!live(session,now))return reject('SESI_INVALID');
  if(!validSnapshot(snapshot,now))return reject('SNAPSHOT_TIDAK_TERVERIFIKASI');
  const day=dateDay(snapshot.date);
  if(!WORKDAYS.includes(day)||snapshot.kbmActive!==true)return reject('BUKAN_KBM');
  const staff=snapshot.staff.filter(x=>x&&x.id===session.accountId);
  if(staff.length!==1||staff[0].active!==true||!['guru','tendik'].includes(staff[0].type))
    return reject('AKUN_TIDAK_AKTIF');
  const c=clockFor(clock,day); if(!c)return reject('JAM_ISTIRAHAT_TIDAK_VALID');
  const own=ownSlots(snapshot.rows,session.accountId,day,c.slots.length);
  const events=[];
  function add(hm,kind,detail){
    const at=stamp(snapshot.date,hm);
    if(!Number.isFinite(at)||at<=now||at>=snapshot.validUntil||at>=session.expiresAt)return;
    events.push({id:`${snapshot.date}|${hm}|${session.accountId}`,accountId:session.accountId,
      sessionId:session.sessionId,revision:snapshot.revision,date:snapshot.date,at,timeStr:hm,
      kind,detail,voice:false,tone:'SHORT_ONCE',deadline:Math.min(at+cfg.maxLateMs,snapshot.validUntil-1,session.expiresAt-1)});
  }
  // A break is reserved even when its toggle is off. No disguised personal
  // transition at the same boundary. Only general start/end of scheduled breaks.
  for(const b of c.breaks) if(cfg[BREAK_IDS[b.id]])add(b.timeStr,b.id,{scope:'SEMUA_AKUN_AKTIF'});
  // Only internal, adjacent JP boundaries: exclude school entry/exit and gaps.
  if(own&&cfg.transition){
    for(let i=1;i<c.slots.length;i++){
      if(c.slots[i-1].end!==c.slots[i].start)continue;
      const d=change(own[i-1],own[i],cfg.notifySubjectChangeSameClass);
      if(d)add(c.slots[i].start,'PERGANTIAN_JAM',{scope:'AKUN_SENDIRI',...d});
    }
  }
  events.sort((a,b)=>a.at-b.at);
  return {events,reason:own?'OK':'JADWAL_PRIBADI_BERMASALAH',personalValid:!!own};
}

// Prototype playback gate. "seen" is an in-memory test ledger, NOT durable
// deduplication. Production must claim atomically in persistent storage.
function admitDelivery({event,now,session,snapshot,settings,clock,seen,deviceSoundAllowed,personalSoundEnabled}){
  const reject=reason=>({deliver:false,sound:false,voice:false,reason});
  if(!event||!Number.isFinite(now)||!Number.isFinite(event.at)||now<event.at)return reject('BELUM_WAKTU');
  const cfg=normalizeSettings(settings);
  if(!cfg||!cfg.enabled)return reject('FITUR_NONAKTIF');
  if(!live(session,now)||event.accountId!==session.accountId||event.sessionId!==session.sessionId)return reject('SESI_BERUBAH');
  if(!validSnapshot(snapshot,now)||snapshot.revision!==event.revision||snapshot.date!==event.date)return reject('SNAPSHOT_BERUBAH');
  if(now>event.deadline||now-event.at>cfg.maxLateMs)return reject('TERLAMBAT');
  // Recompute exact candidate using current calendar, settings, and timetable.
  const valid=planDay({snapshot,session,settings:cfg,clock,now:event.at-1}).events.find(e=>e.id===event.id&&e.kind===event.kind&&e.at===event.at);
  if(!valid||now>valid.deadline||!seen||typeof seen.has!=='function'||typeof seen.add!=='function')return reject('TIDAK_VALID');
  if(seen.has(valid.id))return reject('DUPLIKAT');
  seen.add(valid.id);
  return {deliver:true,sound:deviceSoundAllowed===true&&personalSoundEnabled===true,voice:false,
    reason:'OK',tone:'SHORT_ONCE',kind:valid.kind,detail:valid.detail};
}
module.exports={DEFAULTS,planDay,admitDelivery};
