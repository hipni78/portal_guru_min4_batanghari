const fs=require('fs'),vm=require('vm'),assert=require('assert'),crypto=require('crypto');
let s=fs.readFileSync(require('path').resolve(__dirname,'../backend/Code.gs'),'utf8');
const start=s.indexOf('var SPECIAL_BELL_PROJECT_ =');assert(start>=0);
let db={},sent=[],now=Date.now();
const props={getProperty:k=>db[k]||null,setProperty:(k,v)=>{db[k]=v},deleteProperty:k=>delete db[k],getProperties:()=>({...db})};
const wk={ptkId:'GR-08',role:'wakakur',active:true,mustChange:false},teacher={ptkId:'GR-01',role:'guru',active:true,mustChange:false},tendik={ptkId:'TK-01',role:'tendik',active:true,mustChange:false};
const sessions=[wk,teacher,tendik].map((a,i)=>({account:a,tokenHash:'hash'+i,expiresAt:new Date(now+86400000).toISOString()}));
let revoked=[];
const ctx={Date,PropertiesService:{getScriptProperties:()=>props},LockService:{getScriptLock:()=>({waitLock:()=>{},releaseLock:()=>{}})},authTokenHash_:v=>crypto.createHash('sha256').update(v).digest('hex'),authRows_:()=>[wk,teacher,tendik],authSessionSheet_:()=>({getLastRow:()=>sessions.length+1,getRange:()=>({getValues:()=>sessions.map((a,i)=>[a.tokenHash,a.account.ptkId,a.account.role,new Date(now-1000),new Date(now+86400000),revoked.includes(i)?new Date():null,new Date()])})}),ScriptApp:{getOAuthToken:()=>'mock-oauth'},UrlFetchApp:{fetchAll:reqs=>{sent.push(...reqs.map(x=>JSON.parse(x.payload)));return reqs.map(()=>({getResponseCode:()=>200}));}}};
vm.createContext(ctx);vm.runInContext(s.slice(start),ctx);
let id=i=>String(i).repeat(32),proof=i=>String(i).repeat(64),event=(audience,eventId=id(9))=>({eventId,title:'Tes bel uji',message:'Ini pengujian.',tone:'PENTING',audience,confirm:true});
for(let i=0;i<3;i++){let r=ctx.handleSpecialBell_('auth_special_bell_register',sessions[i],{deviceId:id(i+1),proof:proof(i+1),fcmToken:('token_'+i+'_').repeat(12)});assert.equal(r.ok,true)}
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[1],event('all')).ok,false,'guru cannot send');
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('all')).ok,false,'default disabled');
db.PORTAL_BEL_FCM_ENABLED='true';
assert.equal(ctx.handleSpecialBell_('auth_special_bell_status',sessions[0],{}).broadcastEnabled,false);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('all')).ok,false,'all blocked by default even with FCM ready');
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('guru')).ok,false,'guru blocked in test mode');
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('tendik')).ok,false,'tendik blocked in test mode');
assert.equal(sent.length,0);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],{...event('self'),message:'A'.repeat(3001)}).ok,false,'3001 characters rejected');
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],{...event('self'),message:'界'.repeat(2000)}).ok,false,'oversized UTF-8 payload rejected');
assert.equal(sent.length,0);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],{...event('all'),confirm:false}).ok,false,'confirmation required');
let longMessage='A'.repeat(2980)+' Wassalamualaikum.';
let test=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],{...event('self'),tone:'UMUM',message:longMessage});assert.equal(test.accepted,1);assert.equal(sent.length,1);assert.equal(sent[0].message.data.recipientPtk,'GR-08');assert.equal(sent[0].message.data.tone,'UMUM');assert.equal(sent[0].message.data.message,longMessage);
let dupe=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('self'));assert.equal(dupe.duplicate,true);assert.equal(sent.length,1);
assert.equal(ctx.specialBellAck_({eventId:id(9),deviceId:id(1),proof:proof(3)}).ok,false);
assert.equal(ctx.specialBellAck_({eventId:id(9),deviceId:id(1),proof:proof(1)}).ok,true);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_history',sessions[0],{}).events[0].received,1);
delete db.MIN4_BELL_LAST_SEND;revoked.push(2);db.PORTAL_BEL_FCM_BROADCAST_ENABLED='true';
let all=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('all',id(8)));assert.equal(all.accepted,2);assert.equal(sent.length,3);assert(!sent.some(x=>x.message.data.recipientPtk==='TK-01'));
assert.equal(ctx.handleSpecialBell_('auth_special_bell_history',sessions[1],{}).ok,false);

// Delete is role-gated, confirmed and never sends; remove message data while preserving idempotency.
const deleteHistory=(session,scope,eventId,confirm=true)=>ctx.handleSpecialBell_('auth_special_bell_delete_history',session,{scope,eventId,confirm});
const history=()=>ctx.handleSpecialBell_('auth_special_bell_history',sessions[0],{}).events;
const prop=id=>ctx.SPECIAL_BELL_EVENT_PREFIX_+id;
const devicesBefore=Object.fromEntries(Object.entries(db).filter(([k])=>k.startsWith(ctx.SPECIAL_BELL_DEVICE_PREFIX_)));
assert.equal(deleteHistory(sessions[1],'all').ok,false);
assert.equal(deleteHistory(sessions[0],'all','',false).ok,false);
assert.equal(deleteHistory(sessions[0],'invalid').ok,false);
assert.equal(deleteHistory(sessions[0],'one','invalid').ok,false);
assert.equal(history().length,2);
assert.equal(deleteHistory(sessions[0],'self').removed,1);
assert.equal(history().length,1);assert.equal(history()[0].audience,'all');
assert.equal(JSON.parse(db[prop(id(9))]).message,undefined);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('self')).duplicate,true);
assert.equal(ctx.specialBellAck_({eventId:id(9),deviceId:id(1),proof:proof(1)}).ok,true);
assert.equal(deleteHistory(sessions[0],'one',id(8)).removed,1);
assert.equal(history().length,0);
db[prop(id(7))]=JSON.stringify({id:id(7),at:now,title:'active',message:'pending',audience:'all',status:'PROCESSING',targets:[]});
assert.equal(deleteHistory(sessions[0],'all').skipped,1);
assert.equal(history().length,1);
const completed=JSON.parse(db[prop(id(7))]);completed.status='COMPLETE';db[prop(id(7))]=JSON.stringify(completed);
assert.equal(deleteHistory(sessions[0],'all').removed,1);
assert.equal(history().length,0);
assert.deepEqual(Object.fromEntries(Object.entries(db).filter(([k])=>k.startsWith(ctx.SPECIAL_BELL_DEVICE_PREFIX_))),devicesBefore);
assert.equal(db.PORTAL_BEL_FCM_ENABLED,'true');assert.equal(db.PORTAL_BEL_FCM_BROADCAST_ENABLED,'true');
assert.equal(sent.length,3);
console.log('PASS: confirmed Wakakur-only selected/test/all history deletion, processing protection, receipt and idempotency retained, no real send');
// Simulate actual audience routing exclusively with the mocked FCM transport.
revoked.pop();
for(const [aud,expected,ev] of [['guru',['GR-08','GR-01'],id(6)],['tendik',['TK-01'],id(5)],['all',['GR-08','GR-01','TK-01'],id(4)]]){
  delete db.MIN4_BELL_LAST_SEND;
  const before=sent.length,r=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event(aud,ev));
  assert.equal(r.ok,true);assert.equal(r.accepted,expected.length);
  assert.deepEqual(sent.slice(before).map(x=>x.message.data.recipientPtk).sort(),expected.slice().sort());
}
console.log('PASS: guru, tendik and all audience routing using mock FCM');
console.log('PASS: server role gate, disabled-by-default, self only, duplicate guard, authenticated receipt, revoked session exclusion, confirmation');


// UI regression: each announcement loads its own title, text and tone; editing tone is independent.
{
  const index = fs.readFileSync(require('path').resolve(__dirname,'../index.html'),'utf8');
  const start = index.indexOf('      function openSpecialBell_(){');
  const end = index.indexOf('      function formatRecTimeSuffix',start);
  assert(start>=0 && end>start);
  const elements=Object.fromEntries(['sBellType','sBellTone','sBellToneHint','sBellCount','sBellTitle','sBellText','sBellAudience','sBellSend','sBellStatus','sBellHistory','sBellPreview','sBellRefresh','sBellDeleteTest','sBellDeleteAll'].map(id=>[id,{value:'',disabled:false,isConnected:true,options:[],listeners:{},addEventListener(type,fn){this.listeners[type]=fn;},appendChild(){}}]));
  const type=elements.sBellType, tone=elements.sBellTone, title=elements.sBellTitle, body=elements.sBellText, aud=elements.sBellAudience;
  type.value='PULANG';aud.options=[{value:'self',text:'Tes ke HP saya'},{value:'all',text:'Semua guru dan tendik'}];aud.value='self';
  let markup='', lastPreview=null, confirmed=false, deleted=[], rendered=[]; elements.sBellHistory.appendChild=node=>rendered.push(node);
  const sandbox={canSendSpecialBell_:()=>true,showToast:()=>{},esc:s=>s,openSubModal:(_title,_sub,html)=>{markup=html;},document:{getElementById:id=>elements[id],createElement:()=>({})},window:{Min4SpecialBellNative:{},confirm:()=>confirmed,portalAuthAdminCall:(action,p,done)=>{if(action.endsWith('delete_history')){deleted.push(p);return done({ok:true,removed:1,skipped:0});}done(action.endsWith('status')?{ok:true,enabled:false,registered:0,self:0}:{ok:true,events:[{id:'abc',at:now,title:'test',status:'COMPLETE',audience:'self',accepted:1,total:1,received:1,message:'text'}]});}},specialBellNative_:(op,data,done)=>{assert.equal(op,'preview');lastPreview=data;done({ok:true});}};
  vm.createContext(sandbox);vm.runInContext(index.slice(start,end),sandbox);sandbox.openSpecialBell_();
  assert(markup.includes('Jenis pengumuman') && markup.includes('id="sBellType"') && markup.includes('id="sBellTone"'));
  assert(markup.includes('Hapus riwayat tes')&&markup.includes('Hapus semua riwayat'));
  elements.sBellDeleteTest.onclick();assert.equal(deleted.length,0);
  confirmed=true;elements.sBellDeleteTest.onclick();assert.equal(deleted[0].scope,'self');assert.equal(deleted[0].confirm,true);
  elements.sBellDeleteAll.onclick();assert.equal(deleted[1].scope,'all');
  rendered.find(node=>node.textContent==='Hapus riwayat ini').onclick();
  assert.equal(deleted[2].scope,'one');assert.equal(deleted[2].eventId,'abc');
  const expected={PULANG:['Pulang lebih awal','dipulangkan lebih awal'],RAPAT:['Panggilan rapat','rapat madrasah'],PENTING:['Pengumuman penting','pengumuman dari madrasah'],KHUSUS:['Kegiatan khusus','kegiatan khusus madrasah']};
  const unique=new Set();
  for(const [key,[heading,phrase]] of Object.entries(expected)){
    type.value=key;type.listeners.change();
    assert.equal(title.value,heading);assert(body.value.includes(phrase));assert.equal(tone.value,'AUTO');assert(elements.sBellToneHint.textContent.includes('(otomatis)'));unique.add(body.value);
    elements.sBellPreview.onclick();assert.equal(lastPreview.title,heading);assert.equal(lastPreview.message,body.value);assert.equal(lastPreview.tone,key);
  }
  assert.equal(unique.size,4);assert.equal(elements.sBellSend.disabled,true);assert.equal(aud.options[1].disabled,true);
  type.value='BEBAS';type.listeners.change();assert.equal(body.value,'');assert.equal(title.value,'Pengumuman umum');
  const sentences=[
    ['Mohon Bapak Ibu guru hadir rapat setelah pulang sekolah.','RAPAT'],
    ['Hari ini siswa dipulangkan lebih cepat.','PULANG'],
    ['Besok seluruh kelas mengikuti upacara dan senam.','KHUSUS'],
    ['Darurat, segera lakukan evakuasi.','PENTING'],
    ['Mohon membawa dokumen masing-masing besok.','UMUM'],
    ['Panggilan rapat!','RAPAT'],
    ['Mohon bersiap untuk kegiatan gotong royong.','KHUSUS']
  ];
  for(const [message,expectedTone] of sentences){
    title.value='Judul bebas';body.value=message;body.listeners.input();
    assert.equal(tone.value,'AUTO');assert(elements.sBellToneHint.textContent.includes('(otomatis)'));
    elements.sBellPreview.onclick();assert.equal(lastPreview.title,'Judul bebas');assert.equal(lastPreview.message,message);assert.equal(lastPreview.tone,expectedTone);
  }
  tone.value='RAPAT';tone.listeners.change();body.value='Peserta didik dipulangkan lebih awal.';body.listeners.input();
  elements.sBellPreview.onclick();assert.equal(lastPreview.tone,'RAPAT');assert(elements.sBellToneHint.textContent.includes('(manual)'));
  tone.value='AUTO';tone.listeners.change();elements.sBellPreview.onclick();assert.equal(lastPreview.tone,'PULANG');
  assert.equal(body.value,'Peserta didik dipulangkan lebih awal.');
  assert.equal(elements.sBellSend.disabled,true);assert.equal(aud.options[1].disabled,true);
  console.log('PASS: five presets, real-time keyword-based tone selection, manual override, exact edited local narration, broadcast lock');
  body.value='X'.repeat(2980)+' Wassalamualaikum.';body.listeners.input();assert(elements.sBellCount.textContent.includes('3000 karakter'));elements.sBellPreview.onclick();assert.equal(lastPreview.message,body.value);
  const priorPreview=lastPreview;body.value='X'.repeat(3001);body.listeners.input();assert(elements.sBellCount.textContent.includes('Melebihi batas'));elements.sBellPreview.onclick();assert.equal(lastPreview,priorPreview);assert.equal(body.value.length,3001);
  body.value='界'.repeat(2000);body.listeners.input();assert(elements.sBellCount.textContent.includes('Melebihi ukuran pengiriman Firebase'));
  // Browser-only preview uses its own note sequence and exact spoken message.
  delete sandbox.window.Min4SpecialBellNative;
  let browserNotes=[],browserSpeech=[];
  sandbox.window.AudioContext=function(){this.currentTime=0;this.destination={};this.resume=()=>Promise.resolve();this.close=()=>Promise.resolve();this.createOscillator=()=>({frequency:{value:0},connect(){},start(){browserNotes.push(this.frequency.value);},stop(){}});this.createGain=()=>({gain:{setValueAtTime(){},exponentialRampToValueAtTime(){}},connect(){}});};
  sandbox.window.SpeechSynthesisUtterance=function(message){this.text=message;};
  sandbox.window.speechSynthesis={speaking:false,getVoices:()=>[],speak:u=>{browserSpeech.push(u.text);u.onend();}};
  sandbox.setTimeout=(fn,delay)=>{if(delay<90000)fn();return 1;};sandbox.clearTimeout=()=>{};
  type.value='BEBAS';type.listeners.change();body.value='Bapak Ibu guru diundang menghadiri rapat. '.repeat(24)+'Wassalamualaikum.';body.listeners.input();const browserOriginal=body.value;elements.sBellPreview.onclick();
  setImmediate(()=>{assert.deepEqual(browserNotes,[659,659,880]);assert(browserSpeech.length>1);assert.equal(browserSpeech.join(''),browserOriginal);console.log('PASS: long browser preview tone and all narration chunks');});

}

// Verify Android-specific generic announcement support never modifies scheduled bell patterns.
{
 const root=require('path').resolve(__dirname,'../android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal');
 for(const file of ['SpecialBellBridge.java','SpecialBellMessagingService.java'])assert(fs.readFileSync(require('path').join(root,file),'utf8').includes('PULANG|RAPAT|PENTING|KHUSUS|UMUM'));
 assert(fs.readFileSync(require('path').join(root,'BellAlarmReceiver.java'),'utf8').includes('id.startsWith("SPECIAL_UMUM_")'));
 console.log('PASS: Android preview and FCM receiver support general announcement tone');
}

// Check the extended Android-only watchdog and stop only after the last queued narration.
{
 const root=require('path').resolve(__dirname,'../android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal');
 for(const file of ['SpecialBellBridge.java','SpecialBellMessagingService.java'])assert(/length\(\)>3000/.test(fs.readFileSync(require('path').join(root,file),'utf8')));
 const audio=fs.readFileSync(require('path').join(root,'BellAudioService.java'),'utf8');
 assert(audio.includes('600000L : 90000L'));assert(audio.includes('TextToSpeech.QUEUE_ADD'));assert(audio.includes('lastUtterance.equals(utteranceId)'));
 console.log('PASS: extended Android narration and preserved regular bell timer');
}

// The JDK is installed in the Android build workflow. Run the pure-Java splitter on that runner.
{
 const cp=require('child_process'),path=require('path'),os=require('os'),probe=cp.spawnSync('javac',['-version']);
 if(probe.error&&probe.error.code==='ENOENT'){if(process.env.CI)throw probe.error;console.log('Java test deferred to Android CI (javac unavailable locally)');}
 else{
  assert.equal(probe.status,0);
  const out=fs.mkdtempSync(path.join(os.tmpdir(),'min4-narration-'));
  try{cp.execFileSync('javac',['-d',out,path.resolve(__dirname,'../android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal/SpecialBellNarration.java'),path.resolve(__dirname,'LongNarrationCheck.java')],{stdio:'inherit'});cp.execFileSync('java',['-cp',out,'id.kemenag.min4batanghari.portal.LongNarrationCheck'],{stdio:'inherit'});}finally{fs.rmSync(out,{recursive:true,force:true});}
 }
}

// Readiness is a user-consented Android-only flow; no server send or broadcast change.
{
  const path=require('path'),root=path.resolve(__dirname,'../android-webview-app/app/src/main/java/id/kemenag/min4batanghari/portal');
  const main=fs.readFileSync(path.join(root,'MainActivity.java'),'utf8');
  const bridge=fs.readFileSync(path.join(root,'SpecialBellBridge.java'),'utf8');
  const receiver=fs.readFileSync(path.join(root,'SpecialBellMessagingService.java'),'utf8');
  const manifest=fs.readFileSync(path.resolve(__dirname,'../android-webview-app/app/src/main/AndroidManifest.xml'),'utf8');
  assert(main.includes('isIgnoringBatteryOptimizations(getPackageName())'));
  assert(main.includes('ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS'));
  assert(main.includes('setNeutralButton("Kesiapan notifikasi"'));
  assert(main.includes('getBoolean(KEY_READINESS_PROMPT, false)'));
  assert(main.includes('setNegativeButton(automatic ? "Nanti" : "Tutup"'));
  assert(bridge.includes('((MainActivity)c).onSpecialBellBound()'));
  assert(receiver.includes('now - (expires - 300000L)'));
  assert(receiver.includes('expires<=now'));
  assert(manifest.includes('android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS'));
  console.log('PASS: readiness checks, user-initiated settings, one-time prompt and local timing, expiry preserved');
}
