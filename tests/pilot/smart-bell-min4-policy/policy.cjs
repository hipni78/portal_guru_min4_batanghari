"use strict";
// SMART BELL MIN4 policy pilot. Pure planner; never writes settings, sends push,
// schedules an alarm, or reads cloud. Call only with a validated current snapshot.
const DAYS=["Minggu","Senin","Selasa","Rabu","Kamis","Jumat","Sabtu"];
const requireOk=(ok,msg)=>{if(!ok)throw new Error(msg)};
const timeOk=s=>typeof s==="string"&&/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(s);
const flag=(value,label)=>{requireOk(typeof value==="boolean",label);return value};
function planDay({date,revision,accounts,rows,policy,source}) {
  requireOk(typeof date==="string"&&/^\d{4}-\d{2}-\d{2}$/.test(date),"invalid date");
  const d=new Date(date+"T00:00:00Z");
  requireOk(Number.isFinite(+d)&&d.toISOString().slice(0,10)===date,"invalid date");
  requireOk(typeof revision==="string"&&revision.trim(),"missing snapshot revision");
  requireOk(Array.isArray(accounts)&&Array.isArray(rows),"missing snapshot");
  requireOk(policy&&policy.perAccount&&typeof policy.perAccount==="object","missing policy");
  flag(policy.enabled,"missing master setting");
  flag(policy.general,"missing general setting");
  flag(policy.transition,"missing transition setting");
  requireOk(["auto","manual"].includes(policy.mode),"invalid mode");
  requireOk(source&&["isKaldikKbmActiveForDate","getDailyBellBaseTimeline_","getMaxJamForDay","computeJamStrByDay"].every(k=>typeof source[k]==="function"),"missing portal sources");
  const registry=new Map();
  for(const a of accounts){
    requireOk(a&&typeof a.id==="string"&&a.id&&["guru","tendik"].includes(a.role)&&!registry.has(a.id),"invalid account registry");
    flag(a.active,"missing account state");
    requireOk(a.rangkapMengajar===undefined||typeof a.rangkapMengajar==="boolean","invalid teaching eligibility");
    registry.set(a.id,a);
  }
  for(const [id,p] of Object.entries(policy.perAccount)){
    requireOk(registry.has(id)&&p&&typeof p==="object","invalid account setting");
    for(const k of ["enabled","general","transition"])if(Object.hasOwn(p,k))flag(p[k],"invalid per-account setting");
  }
  const allowed=(id,type)=>{
    const a=registry.get(id),p=Object.hasOwn(policy.perAccount,id)?policy.perAccount[id]:{};
    return a.active&&p.enabled!==false&&policy[type]&&p[type]!==false;
  };
  const day=DAYS[d.getUTCDay()];
  if(!policy.enabled||policy.mode!=="auto"||day==="Sabtu"||day==="Minggu")return [];
  // Respect the existing portal calendar's policy (including exams and holidays).
  if(source.isKaldikKbmActiveForDate(date)!==true)return [];
  const base=source.getDailyBellBaseTimeline_(day);
  requireOk(base&&base.isKbm===true&&Array.isArray(base.events),"invalid base timeline");
  const max=source.getMaxJamForDay(day);
  requireOk(Number.isInteger(max)&&max>0&&max<=30,"invalid slot count");
  const slots=[];
  for(let i=1;i<=max;i++){
    const value=source.computeJamStrByDay(day,i,1);
    const times=typeof value==="string"?value.split(" - "):[];
    requireOk(times.length===2&&times.every(timeOk)&&times[0]<times[1],"invalid slot");
    if(i>1)requireOk(slots[i-2][1]<=times[0],"overlapping slots");
    slots.push(times);
  }
  const atSlot=Array.from({length:max},()=>new Map());
  for(const r of rows){
    if(!r||r.hari!==day)continue;
    const assignee=registry.get(r.pengampuId);
    requireOk(typeof r.pengampuId==="string"&&assignee&&(assignee.role==="guru"||(assignee.role==="tendik"&&assignee.rangkapMengajar===true)),"unknown or unauthorized teaching assignment");
    requireOk(typeof r.kelas==="string"&&r.kelas.trim()&&typeof r.mapel==="string"&&r.mapel.trim(),"missing class/subject");
    const start=Number(r.jamKeMulai),count=Number(r.jtm);
    requireOk(Number.isInteger(start)&&Number.isInteger(count)&&start>=1&&count>=1&&start+count-1<=max,"invalid timetable block");
    for(let i=start-1;i<start+count-1;i++){
      const m=atSlot[i];
      requireOk(!m.has(r.pengampuId),"overlapping teacher assignment");
      m.set(r.pengampuId,{kelas:r.kelas,mapel:r.mapel});
    }
  }
  const output=[],generalTimes=new Set();
  for(const e of base.events){
    requireOk(e&&typeof e.id==="string"&&e.id&&!e.id.startsWith("PERGANTIAN_JAM_")&&timeOk(e.timeStr)&&!generalTimes.has(e.timeStr),"invalid or duplicate general event");
    generalTimes.add(e.timeStr);
    for(const id of registry.keys())if(allowed(id,"general"))output.push({
      eventId:"school-"+date+"-"+e.id,revision,date,time:e.timeStr,at:Date.parse(date+"T"+e.timeStr+":00+07:00"),
      recipientId:id,kind:"general",title:e.title||"",narration:"Assalamualaikum warahmatullahi wabarakatuh. "+(e.narration||e.desc||e.title||"") +" Wassalamualaikum warahmatullahi wabarakatuh."
    });
  }
  for(let i=1;i<max;i++){
    const time=slots[i][0];
    // Breaks and general bell times are not ordinary lesson transitions.
    if(slots[i-1][1]!==time||generalTimes.has(time))continue;
    for(const id of new Set([...atSlot[i-1].keys(),...atSlot[i].keys()])){
      if(!allowed(id,"transition"))continue;
      const before=atSlot[i-1].get(id)||null,after=atSlot[i].get(id)||null;
      if(before&&after&&before.kelas===after.kelas&&before.mapel===after.mapel)continue;
      const change=before&&after?"switch":after?"start":"end";
      const title=change==="switch"?"Pergantian pembelajaran":change==="start"?"Mulai mengajar":"Selesai mengajar";
      const detail=after?after.mapel+" di kelas "+after.kelas:before.mapel+" di kelas "+before.kelas;
      const action=change==="end"?" telah selesai.":" sesuai jadwal.";
      const narration="Assalamualaikum warahmatullahi wabarakatuh. "+title+". "+detail+action+" Wassalamualaikum warahmatullahi wabarakatuh.";
      output.push({eventId:"school-"+date+"-PERGANTIAN_JAM_"+(i+1),revision,date,time,
        at:Date.parse(date+"T"+time+":00+07:00"),recipientId:id,kind:"transition",change,before,after,title,narration});
    }
  }
  output.sort((a,b)=>a.at-b.at||a.recipientId.localeCompare(b.recipientId));
  requireOk(new Set(output.map(e=>e.recipientId+"|"+e.at)).size===output.length,"multiple audio events at same time");
  return output;
}
module.exports={planDay};
