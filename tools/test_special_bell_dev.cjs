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
assert.equal(ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],{...event('all'),confirm:false}).ok,false,'confirmation required');
let test=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('self'));assert.equal(test.accepted,1);assert.equal(sent.length,1);assert.equal(sent[0].message.data.recipientPtk,'GR-08');
let dupe=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('self'));assert.equal(dupe.duplicate,true);assert.equal(sent.length,1);
assert.equal(ctx.specialBellAck_({eventId:id(9),deviceId:id(1),proof:proof(3)}).ok,false);
assert.equal(ctx.specialBellAck_({eventId:id(9),deviceId:id(1),proof:proof(1)}).ok,true);
assert.equal(ctx.handleSpecialBell_('auth_special_bell_history',sessions[0],{}).events[0].received,1);
delete db.MIN4_BELL_LAST_SEND;revoked.push(2);db.PORTAL_BEL_FCM_BROADCAST_ENABLED='true';
let all=ctx.handleSpecialBell_('auth_special_bell_send',sessions[0],event('all',id(8)));assert.equal(all.accepted,2);assert.equal(sent.length,3);assert(!sent.some(x=>x.message.data.recipientPtk==='TK-01'));
assert.equal(ctx.handleSpecialBell_('auth_special_bell_history',sessions[1],{}).ok,false);
console.log('PASS: server role gate, disabled-by-default, self only, duplicate guard, authenticated receipt, revoked session exclusion, confirmation');


// UI regression: each announcement loads its own title, text and tone; editing tone is independent.
{
  const index = fs.readFileSync(require('path').resolve(__dirname,'../index.html'),'utf8');
  const start = index.indexOf('      function openSpecialBell_(){');
  const end = index.indexOf('      function formatRecTimeSuffix',start);
  assert(start>=0 && end>start);
  const elements=Object.fromEntries(['sBellType','sBellTone','sBellTitle','sBellText','sBellAudience','sBellSend','sBellStatus','sBellHistory','sBellPreview','sBellRefresh'].map(id=>[id,{value:'',disabled:false,isConnected:true,options:[],listeners:{},addEventListener(type,fn){this.listeners[type]=fn;},appendChild(){}}]));
  const type=elements.sBellType, tone=elements.sBellTone, title=elements.sBellTitle, body=elements.sBellText, aud=elements.sBellAudience;
  type.value='PULANG';aud.options=[{value:'self',text:'Tes ke HP saya'},{value:'all',text:'Semua guru dan tendik'}];aud.value='self';
  let markup='', lastPreview=null;
  const sandbox={canSendSpecialBell_:()=>true,showToast:()=>{},esc:s=>s,openSubModal:(_title,_sub,html)=>{markup=html;},document:{getElementById:id=>elements[id],createElement:()=>({})},window:{Min4SpecialBellNative:{},portalAuthAdminCall:(action,p,done)=>done(action.endsWith('status')?{ok:true,enabled:false,registered:0,self:0}:{ok:true,events:[]})},specialBellNative_:(op,data,done)=>{assert.equal(op,'preview');lastPreview=data;done({ok:true});}};
  vm.createContext(sandbox);vm.runInContext(index.slice(start,end),sandbox);sandbox.openSpecialBell_();
  assert(markup.includes('Jenis pengumuman') && markup.includes('id="sBellType"') && markup.includes('id="sBellTone"'));
  const expected={PULANG:['Pulang lebih awal','dipulangkan lebih awal'],RAPAT:['Panggilan rapat','rapat madrasah'],PENTING:['Pengumuman penting','pengumuman dari madrasah'],KHUSUS:['Kegiatan khusus','kegiatan khusus madrasah']};
  const unique=new Set();
  for(const [key,[heading,phrase]] of Object.entries(expected)){
    type.value=key;type.listeners.change();
    assert.equal(title.value,heading);assert(body.value.includes(phrase));assert.equal(tone.value,key);unique.add(body.value);
    elements.sBellPreview.onclick();assert.equal(lastPreview.title,heading);assert.equal(lastPreview.message,body.value);assert.equal(lastPreview.tone,key);
  }
  assert.equal(unique.size,4);assert.equal(elements.sBellSend.disabled,true);assert.equal(aud.options[1].disabled,true);
  title.value='Judul bebas';body.value='Narasi bebas';tone.value='RAPAT';if(tone.listeners.change)tone.listeners.change();
  elements.sBellPreview.onclick();assert.equal(lastPreview.title,'Judul bebas');assert.equal(lastPreview.message,'Narasi bebas');assert.equal(lastPreview.tone,'RAPAT');
  console.log('PASS: four announcement presets, independent tone/text editing, native local preview, broadcast lock');
}
