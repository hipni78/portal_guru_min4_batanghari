"use strict";
// Stage 6: build an exact-recipient FCM data-only envelope, never send it.
// This is deliberately not a transport, queue, timer, or authentication API.
const {createHash}=require("node:crypto");
const {allowDelivery}=require("./control.cjs");
const {CODE_BLOB}=require("./snapshot.cjs");
const check=(ok,message)=>{if(!ok)throw new Error(message)};
const hash=value=>createHash("sha256").update(JSON.stringify(value)).digest("hex");
const PILOT_ACCOUNT="GR-08";
const MAX_LATE_MS=10000;
function preparePilotEnvelope({event,state,snapshot,now,makeSource}){
  check(event&&event.status===undefined&&["general","transition"].includes(event.kind),"SCHEDULED_EVENT_REQUIRED");
  check(event.recipientId===PILOT_ACCOUNT,"PILOT_OTHER_RECIPIENT_LOCKED");
  check(Number.isSafeInteger(now)&&Number.isSafeInteger(event.at)&&now>=event.at,"EVENT_NOT_DUE");
  check(snapshot&&snapshot.sourceCodeBlob===CODE_BLOB,"UNVERIFIED_PORTAL_SOURCE");
  const projected={sourceCodeBlob:snapshot.sourceCodeBlob,sourceScheduleRevision:snapshot.sourceScheduleRevision,coverage:snapshot.coverage,calendar:snapshot.calendar,accounts:snapshot.accounts,rows:snapshot.rows};
  check(hash(projected)===snapshot.revision,"SNAPSHOT_CONTENT_MISMATCH");
  check(typeof event.date==="string"&&event.date>=snapshot.coverage?.from&&event.date<=snapshot.coverage?.to,"DATE_OUTSIDE_REVIEWED_CALENDAR");
  check(snapshot.accounts.some(a=>a.ptkId===PILOT_ACCOUNT&&a.role==="wakakur"&&a.active===true),"PILOT_ACCOUNT_INVALID");
  check(typeof makeSource==="function","MISSING_SOURCE_FACTORY");
  const source=makeSource(structuredClone(snapshot.calendar));
  check(allowDelivery({event,state,snapshot,now,recipientId:PILOT_ACCOUNT,source}),"POLICY_OR_EVENT_REJECTED");
  const expires=event.at+MAX_LATE_MS,seconds=Math.floor((expires-now)/1000);
  check(seconds>=1,"EVENT_TOO_LATE");
  // Stable across retries and revisions. Same school event/recipient never gets
  // a new playback key solely because settings or schedule revision changed.
  const id=hash(["SMART_BELL_MIN4_AUTO_V1",event.eventId,PILOT_ACCOUNT]).slice(0,32);
  const title=event.title,message=event.narration;
  check(typeof title==="string"&&title.trim()&&title.length<=80&&typeof message==="string"&&message.trim()&&message.length<=3000,"INVALID_APK_PAYLOAD");
  // Existing APK supports these tones; a dedicated KBM tone is not in its contract.
  const data={kind:"MIN4_SPECIAL_BELL",eventId:id,title,message,tone:event.kind==="general"?"UMUM":"KHUSUS",recipientPtk:PILOT_ACCOUNT,expiresAt:String(expires)};
  check(Buffer.byteLength(JSON.stringify(data),"utf8")<=3500,"FCM_DATA_TOO_LARGE");
  return {status:"LOCKED_PREVIEW_ONLY",delivery:false,recipientId:PILOT_ACCOUNT,ledgerKey:id,policyVersion:state.version,snapshotRevision:snapshot.revision,dueAt:event.at,expiresAt:expires,message:{android:{priority:"HIGH",ttl:seconds+"s"},data}};
}
module.exports={preparePilotEnvelope};
