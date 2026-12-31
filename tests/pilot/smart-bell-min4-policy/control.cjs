"use strict";
const {createHash}=require("node:crypto");
const {planDay}=require("./policy.cjs");
// Pure, isolated control layer. A future server must supply verified session,
// clock, snapshot and persisted revision under a real lock. No API or I/O.
const check=(ok,msg)=>{if(!ok)throw new Error(msg)};
const plain=x=>x!==null&&typeof x==="object"&&!Array.isArray(x)&&[Object.prototype,null].includes(Object.getPrototypeOf(x));
const own=(x,k)=>Object.hasOwn(x,k);
const flag=(v,k)=>{check(typeof v==="boolean","invalid "+k);return v};
const epoch=(n,k)=>{check(Number.isSafeInteger(n)&&n>=0,"invalid "+k);return n};
const idOk=s=>typeof s==="string"&&/^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$/.test(s)&&!["constructor","prototype","__proto__"].includes(s);
const types=["enabled","general","transition","special"];
const tones=["PULANG","RAPAT","PENTING","KHUSUS","UMUM"];
const digest=x=>createHash("sha256").update(JSON.stringify(x)).digest("hex");
const clone=x=>structuredClone(x);
function assertAdmin(session,now){
  epoch(now,"server time");
  check(session&&session.account?.ptkId==="GR-08"&&session.account.role==="wakakur"&&
    session.account.active===true&&session.account.mustChange===false&&
    typeof session.expiresAt==="string"&&Date.parse(session.expiresAt)>now,"Wakakur session required");
}
function roster(raw){
  check(Array.isArray(raw)&&raw.length>0,"missing roster");
  const map=new Map();
  for(const r of raw){
    check(r&&idOk(r.ptkId)&&["guru","tendik","wakakur","kepala"].includes(r.role)&&!map.has(r.ptkId),"invalid roster");
    check(r.rangkapMengajar===undefined||typeof r.rangkapMengajar==="boolean","invalid teaching eligibility");
    map.set(r.ptkId,{id:r.ptkId,role:r.role==="tendik"?"tendik":"guru",active:flag(r.active,"active"),rangkapMengajar:r.role==="tendik"&&r.rangkapMengajar===true});
  }
  return map;
}
function validateState(state){
  check(plain(state)&&Number.isSafeInteger(state.version)&&state.version>=0&&plain(state.perAccount),"invalid policy state");
  for(const k of types)flag(state[k],k);
  check(["auto","manual"].includes(state.mode),"invalid mode");
  for(const [id,p] of Object.entries(state.perAccount)){
    check(idOk(id)&&plain(p),"invalid account policy");
    for(const [k,v] of Object.entries(p)){
      if(types.includes(k))flag(v,k);
      else if(k==="mutedUntil")epoch(v,k);
      else throw new Error("unknown account setting");
    }
  }
}
function initialState(){return {version:0,enabled:false,mode:"auto",general:true,transition:true,special:true,perAccount:{}};}
function resolveIds(selector,map){
  check(plain(selector),"invalid audience");
  if(selector.kind==="selected"){
    check(Array.isArray(selector.ids)&&selector.ids.length>0&&new Set(selector.ids).size===selector.ids.length&&selector.ids.every(id=>map.has(id)),"unknown or duplicate account");
    return [...selector.ids].sort();
  }
  check(["all","guru","tendik","self"].includes(selector.kind),"invalid audience");
  return [...map.values()].filter(a=>selector.kind==="all"||selector.kind==="self"&&a.id==="GR-08"||a.role===selector.kind).map(a=>a.id).sort();
}
function updatePolicy({state,session,now,expectedVersion,patch,accounts}){
  assertAdmin(session,now);validateState(state);
  check(expectedVersion===state.version,"stale settings revision");
  check(plain(patch)&&Object.keys(patch).length>0&&Object.keys(patch).every(k=>["global","account"].includes(k)),"invalid patch");
  const map=roster(accounts),next=clone(state);
  if(own(patch,"global")){
    check(plain(patch.global)&&Object.keys(patch.global).length>0,"invalid global patch");
    for(const [k,v] of Object.entries(patch.global)){
      if(types.includes(k))next[k]=flag(v,k);
      else if(k==="mode"){check(["auto","manual"].includes(v),"invalid mode");next.mode=v;}
      else throw new Error("unknown global setting");
    }
  }
  if(own(patch,"account")){
    const a=patch.account;
    check(plain(a)&&plain(a.settings)&&Object.keys(a.settings).length>0,"invalid account patch");
    const ids=resolveIds(a.audience,map);
    check(ids.length>0,"empty audience");
    for(const id of ids){
      const p={...(own(next.perAccount,id)?next.perAccount[id]:{})};
      for(const [k,v] of Object.entries(a.settings)){
        if(types.includes(k))p[k]=flag(v,k);
        else if(k==="mutedUntil"){
          epoch(v,k);check(v===0||v>now,"mute must end in future or be cleared");p[k]=v;
        }else throw new Error("unknown account setting");
      }
      next.perAccount[id]=p;
    }
  }
  next.version++;
  validateState(next);return next;
}
function snapshotRegistry(snapshot,now){
  epoch(now,"server time");
  check(snapshot&&typeof snapshot.revision==="string"&&snapshot.revision.trim()&&
    Number.isSafeInteger(snapshot.capturedAt)&&snapshot.capturedAt<=now&&now-snapshot.capturedAt<=120000,"missing/stale online snapshot");
  return roster(snapshot.accounts);
}
function allowed(state,a,kind,at){
  const p=own(state.perAccount,a.id)?state.perAccount[a.id]:{};
  return state.enabled&&state[kind]&&a.active&&p.enabled!==false&&p[kind]!==false&&!(p.mutedUntil>at);
}
function planOnlineDay({state,snapshot,now,date,source}){
  validateState(state);
  const map=snapshotRegistry(snapshot,now);
  // Stale policy IDs for removed accounts are retained but not planned.
  const perAccount={};
  for(const id of map.keys())if(own(state.perAccount,id)){
    const {mutedUntil,...permanent}=state.perAccount[id];
    perAccount[id]=permanent;
  }
  const events=planDay({date,revision:snapshot.revision,accounts:[...map.values()],rows:snapshot.rows,
    policy:{enabled:state.enabled,mode:state.mode,general:state.general,transition:state.transition,perAccount},source});
  return events.filter(e=>e.at>now&&allowed(state,map.get(e.recipientId),e.kind,e.at)).map(e=>({...e,policyVersion:state.version}));
}
function previewSpecial({state,snapshot,session,now,request}){
  assertAdmin(session,now);validateState(state);
  const map=snapshotRegistry(snapshot,now);
  check(state.enabled&&state.special,"special bell disabled");
  check(plain(request)&&/^[a-f0-9]{32}$/.test(request.eventId)&&tones.includes(request.tone)&&
    typeof request.title==="string"&&request.title.trim()&&request.title.trim().length<=80&&
    typeof request.message==="string"&&request.message.trim()&&request.message.trim().length<=3000,"invalid manual command");
  const ids=resolveIds(request.audience,map).filter(id=>allowed(state,map.get(id),"special",now));
  check(ids.length>0,"no eligible recipients");
  const data={eventId:request.eventId,title:request.title.trim(),message:request.message.trim(),tone:request.tone,recipientIds:ids,policyVersion:state.version,snapshotRevision:snapshot.revision};
  check(Buffer.byteLength(JSON.stringify({...data,recipientIds:[],kind:"MIN4_SPECIAL_BELL",expiresAt:"0000000000000"}),"utf8")<=3500,"manual payload too large");
  return {...data,confirmationDigest:digest(data),expiresAt:now+30000};
}
// This returns a delivery INTENT, never sends or claims delivery. Preview must
// come from trusted server-side pending storage; actual ledger must be atomic.
function confirmSpecial({state,snapshot,session,now,request,preview,confirmationDigest,usedEventIds,broadcastEnabled=false}){
  assertAdmin(session,now);
  check(preview&&preview.confirmationDigest===confirmationDigest&&now<preview.expiresAt,"confirmation missing or expired");
  const current=previewSpecial({state,snapshot,session,now,request});
  check(current.confirmationDigest===confirmationDigest,"settings, recipients or command changed");
  check(request.audience.kind==="self"||broadcastEnabled===true,"broadcast remains locked in pilot");
  check(usedEventIds instanceof Set&&!usedEventIds.has(current.eventId),"duplicate command");
  usedEventIds.add(current.eventId);
  return {...current,expiresAt:now+30000,status:"INTENT_ONLY"};
}
// Before a future worker hands an intent to the actual player, re-check
// current online snapshot and policy. An old revision never replays.
function allowDelivery({event,state,snapshot,now,recipientId,source}){
  try{
    validateState(state);const map=snapshotRegistry(snapshot,now);
    const a=map.get(recipientId);
    if(!event||!a||event.policyVersion!==state.version)return false;
    if(event.status==="INTENT_ONLY"){
      return event.snapshotRevision===snapshot.revision&&event.recipientIds.includes(recipientId)&&now<event.expiresAt&&allowed(state,a,"special",now);
    }
    if(!["general","transition"].includes(event.kind)||event.recipientId!==recipientId||event.revision!==snapshot.revision||
       state.mode!=="auto"||!Number.isSafeInteger(event.at)||now<event.at||now-event.at>10000||!allowed(state,a,event.kind,now))return false;
    // Recompute from authoritative functions at delivery; an altered event,
    // day switched to holiday, or changed teacher assignment is rejected.
    const perAccount={};for(const id of map.keys())if(own(state.perAccount,id))perAccount[id]=state.perAccount[id];
    const fresh=planDay({date:event.date,revision:snapshot.revision,accounts:[...map.values()],rows:snapshot.rows,
      policy:{enabled:state.enabled,mode:state.mode,general:state.general,transition:state.transition,perAccount},source});
    return fresh.some(e=>e.recipientId===recipientId&&e.eventId===event.eventId&&e.at===event.at&&e.kind===event.kind&&e.title===event.title&&e.narration===event.narration);
  }catch(_){return false;}
}
module.exports={initialState,updatePolicy,planOnlineDay,previewSpecial,confirmSpecial,allowDelivery};
