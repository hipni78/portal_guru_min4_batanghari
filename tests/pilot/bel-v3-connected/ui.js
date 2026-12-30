'use strict';
(() => {
const $=id=>document.getElementById(id), p=(id,v)=>{$(id).textContent=v;};
const fields=['enabled','breakStart','breakEnd','transition','notifySubjectChangeSameClass'];
const defaults={enabled:false,breakStart:true,breakEnd:true,transition:true,notifySubjectChangeSameClass:false};
function setTimes(times){if(!Array.isArray(times)||times.some(t=>!/^\d{2}:\d{2}$/.test(t)))throw Error('INVALID_RESPONSE');const prev=$('time').value;const opts=times.map(t=>{const o=document.createElement('option');o.value=t;o.textContent=t+' WIB';return o;});$('time').replaceChildren(...opts);$('time').value=times.includes(prev)?prev:times.includes('08:25')?'08:25':times[0]||'';}
let token=new URLSearchParams(location.hash.slice(1)).get('session')||'';
// Only fixture harness supplies token in URL fragment; remove it immediately.
// No local/session storage; on reload the harness must create a test session link again.
history.replaceState(null,'',location.pathname);
let me=null,config=null,draft=null,busy=false,blocked=true,personal=null;
const same=(a,b)=>!!a&&!!b&&fields.every(k=>a[k]===b[k]);
const errorText={SESSION_INVALID:'Sesi uji berakhir. Buka sesi uji baru.',WAKAKUR_ONLY:'Hanya Wakakur yang dapat mengatur.',STALE_CONFIG:'Pengaturan telah berubah pada sesi lain. Muat ulang dari server sebelum menyimpan.',PASSWORD_CHANGE_REQUIRED:'Akun uji harus mengganti sandi.',NETWORK:'Koneksi server uji gagal. Muat ulang saat tersedia.',INVALID_RESPONSE:'Respons server tidak valid.'};
async function api(path,method='GET',payload){
 if(!/^\/(v3)\//.test(path)||!token)throw Error('SESSION_INVALID');
 try{
 const r=await fetch(path,{method,credentials:'omit',cache:'no-store',redirect:'error',headers:{Authorization:'Bearer '+token,...(payload?{'Content-Type':'application/json'}:{})},...(payload?{body:JSON.stringify(payload)}:{})});
 const v=await r.json();
 if(!r.ok)throw Error(v.error||'INVALID_RESPONSE');
 return v;
 }catch(e){if(e instanceof TypeError)throw Error('NETWORK');throw e;}
}
function controls(){
 const can=!!(me?.canAdmin&&config&&draft&&!blocked&&!busy);
 const teacher=!!(me&&!me.canAdmin);
 for(const id of ['settingFields','settingActions','settingNote'])$(id).hidden=teacher;
 p('settings-title',teacher?'Akses pengaturan':'Pengaturan bel rutin');
 $('settingFields').disabled=!can;
 for(const k of fields){$(k).disabled=!can;$(k).checked=!!draft?.[k];}
 $('apply').disabled=!can||same(config.settings,draft);$('reset').disabled=!can;
 $('time').disabled=busy||blocked||!me;
 $('reload').disabled=busy||!token;$('logout').disabled=busy||!token;
}
function clearPreview(msg){p('sent','—');p('quiet','—');$('roster').replaceChildren();p('previewHint',msg);}
function fail(e){
 blocked=true;config=null;draft=null;personal=null;
 clearPreview('Pratinjau diblokir; tidak memakai hasil lama.');
 p('mode','Belum terverifikasi');$('mode').className='pill warn';
 if(e.message==='SESSION_INVALID'||e.message==='PASSWORD_CHANGE_REQUIRED'){token='';me=null;p('who','Sesi uji tidak aktif');p('context','Tidak ada sesi yang dapat digunakan.');}
 p('status',errorText[e.message]||'Pengujian tidak dapat dilanjutkan. Muat ulang dari server.');
}
function showRoster(items){
 const trs=items.map(i=>{const tr=document.createElement('tr'),a=document.createElement('td'),b=document.createElement('td'),c=document.createElement('td'),tag=document.createElement('span');
 a.textContent=i.label;tag.textContent=i.recipient?'Calon penerima':'Senyap';tag.className=i.recipient?'receive':'silent';b.appendChild(tag);c.textContent=({TIDAK_ADA_PERGANTIAN:'Tidak ada pergantian yang perlu bel',FITUR_NONAKTIF:'Mode bel nonaktif',BUKAN_KBM:'Bukan hari KBM',NO_VALID_SESSION:'Tidak ada sesi valid',SNAPSHOT_TIDAK_TERVERIFIKASI:'Jadwal belum valid',PERGANTIAN_JAM:'Pergantian jam',ISTIRAHAT_1:'Masuk istirahat',SELESAI_ISTIRAHAT_1:'Selesai istirahat',ISTIRAHAT_2_ISOMA:'Masuk ISOMA',SELESAI_ISOMA:'Selesai ISOMA'})[i.reason]||i.reason;tr.append(a,b,c);return tr;});
 $('roster').replaceChildren(...trs);p('sent',String(items.filter(i=>i.recipient).length));p('quiet',String(items.filter(i=>!i.recipient).length));
}
const validConfig=c=>Number.isSafeInteger(c?.revision)&&fields.every(k=>typeof c?.settings?.[k]==='boolean');
async function refreshPreview(){
 if(!me)throw Error('SESSION_INVALID');
 clearPreview('Memuat pratinjau terbaru dari server…');
 if(!$('time').value){showRoster([]);p('previewHint','Tidak ada waktu bel pada hari ini.');return;}
 if(me.canAdmin){
  const v=await api('/v3/preview?time='+encodeURIComponent($('time').value));
  if(v.scope!=='TEST_ONLY'||!Array.isArray(v.recipients))throw Error('INVALID_RESPONSE');
  if(v.configRevision!==config.revision||v.snapshotRevision!==me.snapshotRevision||v.snapshotVerified!==me.snapshotValid)throw Error('STALE_CONFIG');
  showRoster(v.recipients);
 }else{
  personal=await api('/v3/plan');
  if(!Array.isArray(personal.events))throw Error('INVALID_RESPONSE');
  if(personal.configRevision!==me.configRevision||personal.snapshotRevision!==me.snapshotRevision||personal.snapshotVerified!==me.snapshotValid)throw Error('STALE_CONFIG');
  const e=personal.events.find(e=>e.timeStr===$('time').value);
  showRoster([{label:me.label,recipient:!!e,reason:e?.kind??(personal.reason==='OK'?'TIDAK_ADA_PERGANTIAN':personal.reason)}]);
 }
 p('previewHint','Hasil server uji pada revisi saat dibaca. Tidak mengirim bel; perubahan lain memerlukan muat ulang.');
}
async function reload(){
 me=await api('/v3/me');
 if(me.scope!=='TEST_ONLY'||typeof me.canAdmin!=='boolean')throw Error('INVALID_RESPONSE');
 setTimes(me.times);
 p('who',me.label+' • '+(me.canAdmin?'Wakakur uji':'Akun uji — jadwal pribadi'));
 p('context',me.date+' • '+(!me.snapshotValid?'Jadwal belum valid':me.kbmActive?'KBM contoh':'Non-KBM contoh'));
 if(me.canAdmin){config=await api('/v3/config');if(!validConfig(config)||config.revision!==me.configRevision)throw Error('STALE_CONFIG');draft={...config.settings};}
 else{config=null;draft=null;}
 p('mode',!me.snapshotValid?'Jadwal tidak valid':!me.kbmActive?'Non-KBM':me.canAdmin?(config.settings.enabled?'Mode aktif':'Nonaktif'):'Jadwal pribadi');
 $('mode').className='pill'+(me.snapshotValid&&me.kbmActive&&config?.settings?.enabled?'':' warn');
 await refreshPreview();blocked=false;
 p('status',me.canAdmin?'Revisi server '+config.revision+' • tersimpan di database uji.':'Hanya jadwal akun sendiri. Pengaturan admin tidak tersedia.');
}
async function run(action){
 if(busy)return;
 busy=true;controls();
 try{await action();}catch(e){fail(e);}finally{busy=false;controls();}
}
for(const k of fields)$(k).addEventListener('change',()=>{if(busy||blocked||!me?.canAdmin||!draft)return;draft[k]=$(k).checked;p('status',same(config.settings,draft)?'Tidak ada perubahan.':'Perubahan belum disimpan; pratinjau tetap hasil server.');controls();});
$('apply').addEventListener('click',()=>run(async()=>{if(!me?.canAdmin||blocked||!config||same(config.settings,draft))return;const updated=await api('/v3/config','PUT',{expectedRevision:config.revision,settings:draft});if(!validConfig(updated))throw Error('INVALID_RESPONSE');await reload();p('status','Pengaturan uji tersimpan • revisi server '+config.revision);}));
$('reset').addEventListener('click',()=>{if(!me?.canAdmin||blocked||busy)return;draft={...defaults};p('status','Reset disiapkan. Tekan Simpan untuk mengubah pengaturan uji.');controls();});
$('reload').addEventListener('click',()=>run(reload));
$('time').addEventListener('change',()=>run(refreshPreview));
$('logout').addEventListener('click',()=>run(async()=>{await api('/v3/logout','POST');fail(Error('SESSION_INVALID'));}));
clearPreview('Menunggu server uji.');controls();run(reload);
})();
