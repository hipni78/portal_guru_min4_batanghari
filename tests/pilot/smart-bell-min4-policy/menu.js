"use strict";
const $=id=>document.getElementById(id),base="/smart-bell/api/";
let status=null,busy=false,selected=new Set();
function message(text,kind=""){const el=$("message");el.textContent=text;el.className=kind}
function set(id,value){$(id).textContent=value}
function localTime(epoch){return new Intl.DateTimeFormat("id-ID",{timeZone:"Asia/Jakarta",dateStyle:"medium",timeStyle:"short"}).format(new Date(epoch))+" WIB"}
const labels={WAKAKUR_REQUIRED:"Sesi Wakakur tidak sah atau telah berakhir.",STALE_POLICY:"Pengaturan telah berubah. Muat ulang sebelum menyimpan.",SOURCE_NOT_READY:"Data cloud belum terverifikasi, kedaluwarsa, atau berubah. Muat ulang.",POLICY_BUSY:"Pengaturan sedang digunakan. Silakan ulangi sebentar lagi.",ORIGIN_OR_CSRF_INVALID:"Sesi halaman berubah. Muat ulang.",ACTION_REJECTED:"Perintah ditolak. Periksa pilihan.",INVALID_BODY:"Data perintah tidak valid."};
async function api(endpoint,payload){
  const opt=payload?{method:"POST",headers:{"Content-Type":"application/json","X-Smart-Bell-CSRF":status?.csrf||""},body:JSON.stringify(payload)}:{method:"GET"};
  const r=await fetch(base+endpoint,{...opt,credentials:"same-origin",cache:"no-store"});
  const out=await r.json();if(!r.ok)throw Error(labels[out.error]||"Permintaan tidak berhasil.");
  return out;
}
function lock(){
  const ready=!!status?.source&&!busy;
  document.querySelectorAll("#global-form input,#global-form select,#save-global,#account-form input,#account-form select,#account-form button,#preview-form input,#preview-form select,#preview-form textarea,#preview-button").forEach(el=>el.disabled=!ready);
  $("stop").disabled=!status||busy||!status.state.enabled;
  $("refresh").disabled=busy;
}
function renderRoster(){
  const body=$("roster");body.replaceChildren();
  let q=$("filter").value.trim().toLocaleLowerCase("id-ID");
  const state=status?.state;
  for(const a of status?.accounts||[]){
    if(q&&!((a.name||"")+" "+a.ptkId).toLocaleLowerCase("id-ID").includes(q))continue;
    const tr=document.createElement("tr"),p=state.perAccount[a.ptkId]||{};
    const td=()=>{const e=document.createElement("td");tr.append(e);return e};
    const cb=document.createElement("input");cb.type="checkbox";cb.checked=selected.has(a.ptkId);cb.setAttribute("aria-label","Pilih "+a.ptkId);
    cb.addEventListener("change",()=>{if(cb.checked)selected.add(a.ptkId);else selected.delete(a.ptkId);set("selection-count",selected.size+" akun dipilih")});td().append(cb);
    const name=document.createElement("div"),id=document.createElement("div");name.className="account-name";id.className="account-id";name.textContent=a.name||a.ptkId;id.textContent=a.ptkId;td().append(name,id);
    td().textContent=({guru:"Guru",wakakur:"Wakakur",kepala:"Kepala",tendik:a.rangkapMengajar?"Tendik · mengajar":"Tendik"})[a.role]||a.role;
    const active=td();active.textContent=a.active?"Aktif":"Nonaktif";active.className=a.active?"yes":"no";
    for(const k of ["general","transition","special"]){
      const cell=td(),eligible=k!=="transition"||a.role!=="tendik"||a.rangkapMengajar;
      const allowed=a.active&&p.enabled!==false&&p[k]!==false&&eligible;
      cell.textContent=!eligible?"—":allowed?"Diizinkan":"Nonaktif";cell.className=allowed?"yes":"no";
    }
    td().textContent=p.mutedUntil?localTime(p.mutedUntil):"—";body.append(tr);
  }
  set("selection-count",selected.size+" akun dipilih");lock();
}
function render(){
  const s=status.state,src=status.source,form=$("global-form");
  for(const k of ["enabled","general","transition","special"])form.elements[k].checked=s[k];
  form.elements.mode.value=s.mode;
  set("master-status",s.enabled?"Kebijakan hidup":"Kebijakan mati");
  set("source-status",src?"Snapshot terverifikasi":"Sumber belum siap");
  set("blocks",src?.summary.blocks??"—");set("jtm",src?.summary.jtm??"—");set("classes",src?.summary.rombels??"—");set("accounts",src?.summary.activeAccounts??"—");
  set("calendar",src?"Kalender: "+src.calendarStatus+" · cakupan "+src.coverage.from+" hingga "+src.coverage.to:"Perubahan selain penghentian master terkunci hingga snapshot terverifikasi.");
  set("revision",src?"Dibaca: "+localTime(src.capturedAt)+" · Revisi jadwal: "+src.scheduleRevision:"");
  const valid=new Set(status.accounts.map(a=>a.ptkId));selected=new Set([...selected].filter(id=>valid.has(id)));
  renderRoster();
}
async function refresh(){try{status=await api("status");render();set("preview-output","");message(status.source?"Data dan pengaturan berhasil dimuat.":"Sumber belum siap; pengiriman tetap terkunci.",status.source?"ok":"");return true}catch(e){status=null;lock();message(e.message,"error");return false}}
function payload(extra){return {expectedVersion:status.state.version,expectedSnapshotRevision:status.source?.revision,...extra}}
async function perform(endpoint,data){
  if(busy)return;
  busy=true;lock();message("Memproses…");
  try{const out=await api(endpoint,payload(data));if(endpoint==="preview"){
    const p=out.preview;set("preview-output",p.title+" · "+p.recipientIds.length+" penerima ("+p.recipientIds.join(", ")+"). Tidak dikirim.");message("Pratinjau berhasil.","ok");
  }else{if(await refresh())message("Pengaturan pilot disimpan. Tidak ada pengiriman bel.","ok");else message("Pengaturan disimpan, tetapi pembacaan ulang gagal. Muat ulang.","error");}}
  catch(e){message(e.message,"error")}finally{busy=false;lock()}
}
function audience(kind){return kind==="selected"?{kind,ids:[...selected].sort()}:{kind}}
function account(settings){const a=audience($("audience").value);if(a.kind==="selected"&&!a.ids.length)return message("Pilih minimal satu akun.","error");perform("policy",{patch:{account:{audience:a,settings}}})}
$("global-form").addEventListener("submit",e=>{e.preventDefault();const f=e.currentTarget;perform("policy",{patch:{global:{enabled:f.elements.enabled.checked,mode:f.elements.mode.value,general:f.elements.general.checked,transition:f.elements.transition.checked,special:f.elements.special.checked}}})});
$("stop").addEventListener("click",()=>perform("policy",{patch:{global:{enabled:false}}}));
$("account-form").addEventListener("submit",e=>{e.preventDefault();account({[$("setting").value]:$("flag").value==="true"})});
$("save-mute").addEventListener("click",()=>{const value=$("mute-time").value;const time=Date.parse(value+":00+07:00");if(!Number.isSafeInteger(time)||time<=Date.now())return message("Pilih waktu WIB yang akan datang.","error");account({mutedUntil:time})});
$("clear-mute").addEventListener("click",()=>account({mutedUntil:0}));
$("preview-form").addEventListener("submit",e=>{e.preventDefault();const a=audience($("preview-audience").value);set("preview-output","");if(a.kind==="selected"&&!a.ids.length)return message("Pilih minimal satu akun.","error");perform("preview",{request:{audience:a,tone:$("tone").value,title:$("title").value,message:$("narration").value}})});
$("refresh").addEventListener("click",refresh);$("filter").addEventListener("input",renderRoster);
lock();refresh();
