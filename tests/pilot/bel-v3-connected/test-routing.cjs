'use strict';
const assert=require('node:assert/strict');
const {DEFAULTS,planDay,admitDelivery}=require('./route.cjs');
const web=require('./clock-web.json'),apk=require('./clock-apk.json');
const clock=web.clock;
assert.deepEqual(clock,apk.clock,'web and APK source snapshots agree');
const iso='2027-01-04', at=(hm,d=iso)=>Date.parse(d+'T'+hm+':00+07:00');
const ids=['TEST-GR-A','TEST-GR-B','TEST-GR-C','TEST-GR-D','TEST-TK-E'];
const row=(id,first,count,kelas,mapel='Fiqih',hari='Senin')=>({pengampuId:id,hari,jamKeMulai:first,jtm:count,kelas,mapel});
const rows=[row(ids[0],1,1,'1A'),row(ids[0],3,1,'2A'),row(ids[0],4,1,'3A'),
  row(ids[1],2,1,'1A'),row(ids[2],1,1,'4A'),row(ids[2],2,1,'4A')];
const settings={...DEFAULTS,enabled:true};
const base=(id=ids[0],date=iso)=>({snapshot:{verified:true,revision:'dummy-r1',date,kbmActive:true,
  validUntil:at('23:59',date),staff:ids.map(id=>({id,active:true,type:id.includes('TK')?'tendik':'guru'})),rows:structuredClone(rows)},
  session:{verified:true,accountId:id,sessionId:'dummy-session-'+id,expiresAt:at('23:59',date)},
  settings:{...settings},clock,now:at('06:50',date)});
const general=x=>x.events.filter(e=>e.kind!=='PERGANTIAN_JAM');
const personal=x=>x.events.filter(e=>e.kind==='PERGANTIAN_JAM');
const inspect=(id,hm)=>planDay(base(id)).events.find(e=>e.timeStr===hm);
let count=0;
const test=(name,fn)=>{fn();console.log('PASS '+name);count++;};
test('V2 web/APK clock snapshots identical',()=>assert.deepEqual(clock,apk.clock));
test('Feature is OFF by default',()=>assert.equal(planDay({...base(),settings:DEFAULTS}).events.length,0));
test('All five active dummy staff receive four general Monday break events',()=>{
 for(const id of ids)assert.deepEqual(general(planDay(base(id))).map(e=>e.timeStr),['09:00','09:30','11:50','12:40']);
});
test('Friday only one break and ends at 09:30',()=>{
 assert.deepEqual(general(planDay(base(ids[4],'2027-01-08'))).map(e=>e.timeStr),['09:00','09:30']);
});
test('Selasa–Kamis end ISOMA at 12:40',()=>{
 for(const d of ['2027-01-05','2027-01-06','2027-01-07'])assert.equal(general(planDay(base(ids[4],d))).at(-1).timeStr,'12:40');
});
test('Outgoing teacher A receives one finish bell at 08:25',()=>assert.equal(inspect(ids[0],'08:25').detail.type,'SELESAI'));
test('Incoming teacher B receives one start bell at 08:25',()=>assert.equal(inspect(ids[1],'08:25').detail.type,'MULAI'));
test('Continuing same teacher/class across separate rows gets no 08:25 bell',()=>assert.equal(inspect(ids[2],'08:25'),undefined));
test('No schedule teacher gets no personal bell',()=>assert.equal(personal(planDay(base(ids[3]))).length,0));
test('Tendik without teaching assignment gets no personal bell',()=>assert.equal(personal(planDay(base(ids[4]))).length,0));
test('Class change produces one bell (not end plus start)',()=>{
 const e=planDay(base()).events.filter(e=>e.timeStr==='10:05');assert.equal(e.length,1);assert.equal(e[0].detail.type,'PINDAH_KELAS');
});
test('Class transition payload contains only current account schedule',()=>{
 const e=inspect(ids[0],'10:05');assert.equal(e.accountId,ids[0]);assert.equal(e.detail.previous.kelas,'2A');assert.equal(e.detail.next.kelas,'3A');
 assert(!JSON.stringify(e).includes(ids[1]));
});
test('Different subject in same class silent by default',()=>{
 const b=base();b.snapshot.rows=[row(ids[0],1,1,'1A'),row(ids[0],2,1,'1A','Bahasa Arab')];
 assert.equal(personal(planDay(b)).length,0);
});
test('Wakakur may opt in subject changes in same class',()=>{
 const b=base();b.snapshot.rows=[row(ids[0],1,1,'1A'),row(ids[0],2,1,'1A','Bahasa Arab')];
 b.settings.notifySubjectChangeSameClass=true;assert.equal(personal(planDay(b))[0].detail.type,'GANTI_MAPEL');
});
test('Multi-JP row does not cause per-JP bell for same class',()=>{
 const b=base();b.snapshot.rows=[row(ids[0],1,2,'1A')];assert.equal(personal(planDay(b)).length,0);
});
test('Duplicate identical assignment does not cause duplicate bell',()=>{
 const b=base();b.snapshot.rows.push({...rows[0]});assert.deepEqual(planDay(b).events,planDay(base()).events);
});
test('Slot row spanning a break is split and break is general only',()=>{
 const b=base();b.snapshot.rows=[row(ids[0],2,3,'1A')];
 const e=planDay(b).events.filter(e=>['09:00','09:30'].includes(e.timeStr));assert.equal(e.length,2);assert(e.every(x=>x.kind!=='PERGANTIAN_JAM'));
});
test('Break start can be independently turned off',()=>{
 const b=base();b.settings.breakStart=false;assert.deepEqual(general(planDay(b)).map(e=>e.timeStr),['09:30','12:40']);
});
test('Break end can be independently turned off',()=>{
 const b=base();b.settings.breakEnd=false;assert.deepEqual(general(planDay(b)).map(e=>e.timeStr),['09:00','11:50']);
});
test('Disabled break cannot fall back to personal bell',()=>{
 const b=base();b.settings.breakStart=false;b.settings.breakEnd=false;
 assert(!planDay(b).events.some(e=>['09:00','09:30','11:50','12:40'].includes(e.timeStr)));
});
test('Transition off keeps general breaks',()=>{
 const b=base();b.settings.transition=false;assert.equal(personal(planDay(b)).length,0);assert.equal(general(planDay(b)).length,4);
});
test('No extra routine bells at school entry/exit in proposed mode',()=>{
 assert(!planDay(base()).events.some(e=>['07:00','07:50','13:40'].includes(e.timeStr)));
});
test('Holiday, assessment or any non-KBM state suppresses all routine bells',()=>{
 const b=base();b.snapshot.kbmActive=false;assert.equal(planDay(b).events.length,0);
});
test('Unknown calendar state fails closed',()=>{
 const b=base();delete b.snapshot.kbmActive;assert.equal(planDay(b).events.length,0);
});
test('Saturday and Sunday silent',()=>{
 for(const d of ['2027-01-09','2027-01-10'])assert.equal(planDay(base(ids[0],d)).events.length,0);
});
test('Unverified snapshot rejects all',()=>{const b=base();b.snapshot.verified=false;assert.equal(planDay(b).events.length,0);});
test('Expired snapshot rejects all',()=>{const b=base();b.snapshot.validUntil=b.now;assert.equal(planDay(b).events.length,0);});
test('Account mismatch or unverified session rejects all',()=>{
 const b=base();b.session.accountId='TEST-UNKNOWN';assert.equal(planDay(b).events.length,0);
 b.session.accountId=ids[0];b.session.verified=false;assert.equal(planDay(b).events.length,0);
});
test('Inactive staff receives nothing',()=>{const b=base();b.snapshot.staff[0].active=false;assert.equal(planDay(b).events.length,0);});
test('Conflicting rows suppress personal alerts but preserve verified general breaks',()=>{
 const b=base();b.snapshot.rows.push(row(ids[0],1,1,'5B'));const x=planDay(b);
 assert.equal(personal(x).length,0);assert.equal(general(x).length,4);assert.equal(x.personalValid,false);
});
test('Invalid slot beyond day max suppresses personal alerts',()=>{
 const b=base();b.snapshot.rows.push(row(ids[0],8,2,'5B'));assert.equal(planDay(b).personalValid,false);
});
test('Incomplete required class/mapel suppresses personal alerts',()=>{
 const b=base();b.snapshot.rows[0].mapel='';assert.equal(planDay(b).personalValid,false);
});
test('Inconsistent break times stop all',()=>{
 const b=base();b.clock=structuredClone(clock);b.clock.Senin.breaks[0].timeStr='09:01';assert.equal(planDay(b).events.length,0);
});
test('Expired session time excludes future events',()=>{const b=base();b.session.expiresAt=at('08:20');assert.equal(planDay(b).events.length,0);});
test('Past events not rearmed',()=>{const b=base();b.now=at('10:06');assert(planDay(b).events.every(e=>e.at>b.now));});
test('One event per timestamp, no narrative for all test recipients',()=>{
 for(const id of ids){const e=planDay(base(id)).events;assert(e.every(x=>x.voice===false));assert.equal(new Set(e.map(x=>x.at)).size,e.length);}
});
test('Inputs unchanged after planning',()=>{const b=base(),before=JSON.stringify(b);planDay(b);assert.equal(JSON.stringify(b),before);});

const deliverArgs=()=>{
 const b=base();const event=planDay(b).events.find(e=>e.timeStr==='08:25');
 return {...b,event,now:event.at+49,seen:new Set(),deviceSoundAllowed:true,personalSoundEnabled:true};
};
test('On-time event authorizes one short tone',()=>{const d=admitDelivery(deliverArgs());assert(d.deliver&&d.sound&&!d.voice);});
test('No duplicate from second dispatch',()=>{const b=deliverArgs();assert(admitDelivery(b).deliver);assert.equal(admitDelivery(b).reason,'DUPLIKAT');});
test('Prior 78.171-sec late alarm will not sound',()=>{const b=deliverArgs();b.now=b.event.at+78171;assert.equal(admitDelivery(b).reason,'TERLAMBAT');});
test('Candidate proposed deadline inclusive at 10 seconds; later rejects',()=>{
 const b=deliverArgs();b.now=b.event.at+10000;assert(admitDelivery(b).deliver);
 const c=deliverArgs();c.now=c.event.at+10001;assert.equal(admitDelivery(c).reason,'TERLAMBAT');
});
test('Early broadcast blocked',()=>{const b=deliverArgs();b.now=b.event.at-1;assert.equal(admitDelivery(b).reason,'BELUM_WAKTU');});
test('Logout or account switch after scheduling blocks delivery',()=>{
 const b=deliverArgs();b.session=null;assert.equal(admitDelivery(b).reason,'SESI_BERUBAH');
 const c=deliverArgs();c.session.accountId=ids[1];assert.equal(admitDelivery(c).reason,'SESI_BERUBAH');
});
test('New login session for same account blocks old pending event',()=>{
 const b=deliverArgs();b.session.sessionId='new-session';assert.equal(admitDelivery(b).reason,'SESI_BERUBAH');
});
test('Revision changes invalidate pending event',()=>{const b=deliverArgs();b.snapshot.revision='dummy-r2';assert.equal(admitDelivery(b).reason,'SNAPSHOT_BERUBAH');});
test('Fresh holiday state blocks pending bell even if revision accidentally unchanged',()=>{
 const b=deliverArgs();b.snapshot.kbmActive=false;assert(!admitDelivery(b).deliver);
});
test('Current schedule removes former transition even if revision accidentally unchanged',()=>{
 const b=deliverArgs();b.snapshot.rows.push(row(ids[0],2,1,'1A'));assert(!admitDelivery(b).deliver);
});
test('Transition toggle off after scheduling blocks pending event',()=>{
 const b=deliverArgs();b.settings.transition=false;assert(!admitDelivery(b).deliver);
});
test('Silent/DND policy input suppresses audio; no narrator',()=>{
 const b=deliverArgs();b.deviceSoundAllowed=false;const d=admitDelivery(b);assert(d.deliver&&!d.sound&&!d.voice);
});
test('Personal sound preference off suppresses audio',()=>{
 const b=deliverArgs();b.personalSoundEnabled=false;assert(!admitDelivery(b).sound);
});
test('Forged event for another staff ID rejected',()=>{
 const b=deliverArgs();b.event.accountId=ids[1];assert.equal(admitDelivery(b).reason,'SESI_BERUBAH');
});
test('No ledger, no playback',()=>{const b=deliverArgs();b.seen=null;assert(!admitDelivery(b).deliver);});
console.log('TOTAL '+count+' checks PASS (pure JS routing + synthetic runtime gate; not real Android or cloud)');
