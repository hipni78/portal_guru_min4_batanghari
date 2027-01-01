const fs = require('fs'), vm = require('vm'), assert = require('assert'), path = require('path');
const root = path.resolve(__dirname,'..');
const html = fs.readFileSync(path.join(root,'index.html'),'utf8');
function slice(a,b) {
  const start=html.indexOf(a), end=html.indexOf(b,start+1);
  assert(start>=0 && end>start, 'missing expected source: '+a);
  return html.slice(start,end);
}
const days=['Senin','Selasa','Rabu','Kamis','Jumat'];
const state={jadwalList:[], pengingatWaktu:{enabled:true,soundEnabled:true,voiceEnabled:true},
  settings:{kaldikStatus:'KBM_AKTIF',kaldikLiburMulai:'2027-01-05',kaldikLiburSelesai:'2027-01-05',kaldikSatGenapMulai:'2027-01-06',kaldikSatGenapSelesai:'2027-01-06'}};
for(const day of days) {
  const count=day==='Jumat'?5:day==='Senin'?8:9;
  for(let rombel=1;rombel<=17;rombel++) state.jadwalList.push({hari:day,kelas:'R'+rombel,jamKeMulai:1,jtm:count,pengampuId:'GR-'+rombel});
}
const fixed=Date.parse('2027-01-04T07:01:00+07:00');
class Clock extends Date {static now(){return fixed}}
let sent=[], cancels=0;
const ctx=vm.createContext({state,HARI_LIST:days,Date:Clock,console,getTodayISO:()=> '2027-01-04',getDayNameIndo:()=> 'Senin',getNowHHMM:()=> '07:01',
  window:{AndroidBell:{replaceSchedule:json=>sent.push(JSON.parse(json)),cancelSchedule:()=>cancels++}},
  setTimeout:()=>{},setInterval:()=>{},document:{addEventListener:()=>{}}});
vm.runInContext([
  slice('      function getDailyBellTimeline(dayName)', '            function buildChimeWavDataUri'),
  slice('      function computeJamStrByDay(', '      // Selaraskan jamStr'),
  slice('      function getMaxJamForDay(', '      function scanAllJadwalConflicts('),
  slice('      var KALDIK_MODE_MAP = {', '      function buildPortalJsonExportPayload'),
  slice('      function getKaldikStatusForDate(', '      function renderKaldikNoticeHtml('),
  slice('      var __min4NativeBellLastSync', '      // === Bel khusus:')
].join('\n'),ctx);
const asJSON=x=>JSON.parse(JSON.stringify(x));
const transitions=day=>asJSON(ctx.getDailyBellTimeline(day).events).filter(e=>e.id.startsWith('PERGANTIAN_JAM_'));
const expected={
  Senin:['08:25','10:05','10:40','11:15','13:10'],
  Selasa:['07:50','08:25','10:05','10:40','11:15','13:10'],
  Rabu:['07:50','08:25','10:05','10:40','11:15','13:10'],
  Kamis:['07:50','08:25','10:05','10:40','11:15','13:10'],
  Jumat:['08:25','10:00','10:30']};
const before=JSON.stringify(state.jadwalList);
for (const day of days) {
  const timeline=asJSON(ctx.getDailyBellTimeline(day)), base=asJSON(ctx.getDailyBellBaseTimeline_(day));
  assert.deepStrictEqual(transitions(day).map(e=>e.timeStr),expected[day],day);
  assert.deepStrictEqual(timeline.events.filter(e=>!e.id.startsWith('PERGANTIAN_JAM_')),base.events, 'existing bells unchanged');
  assert.equal(new Set(timeline.events.map(e=>e.timeStr)).size,timeline.events.length,'one bell per time');
  assert.deepStrictEqual(timeline.events.map(e=>e.timeStr),timeline.events.map(e=>e.timeStr).sort());
}
assert.equal(JSON.stringify(state.jadwalList),before,'no change to timetable');
assert.equal(ctx.getDailyBellTimeline('Sabtu').events.length,0);
assert.equal(ctx.getDailyBellTimeline('Minggu').events.length,0);
assert.equal(ctx.getDailyBellTimeline('Jumat').istirahat1SelesaiStr,'09:30');
assert.equal(ctx.getDailyBellTimeline('Senin').events.find(e=>e.id==='SELESAI_ISOMA').timeStr,'12:40');
// Local state is the complete schedule, so PTK selection must never change school-wide bells.
state.activePtkId='TK-01';assert.deepStrictEqual(transitions('Senin').map(e=>e.timeStr),expected.Senin);
ctx.syncNativeBellSchedule();assert.equal(sent.length,1);
let items=sent[0];assert(items.length>35,'multi-day stored window');
assert(items.every(x=>x.at>fixed&&x.soundEnabled&&x.voiceEnabled));
assert.equal(new Set(items.map(x=>x.id)).size,items.length);
assert.equal(new Set(items.map(x=>x.at)).size,items.length);
assert(items.every((x,i)=>i===0||items[i-1].at<x.at),'ascending order for 35 armed alarms');
assert(!items.some(x=>x.id.startsWith('school-2027-01-05-')||x.id.startsWith('school-2027-01-06-')),'holidays and assessment excluded');
assert(items.some(x=>x.id==='school-2027-01-04-PERGANTIAN_JAM_2'&&x.at===Date.parse('2027-01-04T08:25:00+07:00')));
ctx.syncNativeBellSchedule();assert.equal(sent.length,1,'same signature should not rearm');
state.jadwalList=[{hari:'Senin',jamKeMulai:1,jtm:2},{hari:'Senin',jamKeMulai:4,jtm:2},{hari:'Senin',jamKeMulai:1,jtm:100},{hari:'Senin',jamKeMulai:'x',jtm:1}];
assert.deepStrictEqual(transitions('Senin').map(e=>e.timeStr),['08:25','10:40']);
ctx.syncNativeBellSchedule();assert.equal(sent.length,2);assert(!sent[1].some(x=>x.id==='school-2027-01-04-PERGANTIAN_JAM_7'));
state.pengingatWaktu.enabled=false;ctx.syncNativeBellSchedule();assert.equal(cancels,1);
const java=fs.readFileSync(path.join(root,'android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal/BellAlarmReceiver.java'),'utf8');
assert(java.includes('if (id.contains("PERGANTIAN")) return new int[][]{{ToneGenerator.TONE_PROP_BEEP2,240},{ToneGenerator.TONE_PROP_BEEP2,240}};'));
assert(java.includes('case "PERGANTIAN_JAM":'));
assert(java.includes('Assalamualaikum warahmatullahi wabarakatuh.'));
assert(java.includes('Waalaikumsalam warahmatullahi wabarakatuh.'));
assert(html.includes('data-action="tes-bunyi-pergantian-jam"'));
assert(html.includes('checkDailyBellReminders("PERGANTIAN_JAM_TEST")'));
console.log('PASS: 17 rombel deduplicated; Mon-Fri JP, breaks/ISOMA, weekend/Kaldik, all PTK, schedule updates, WIB, native IDs and two short tones, local test action.');
