"use strict";
const {readFile}=require("node:fs/promises"),path=require("node:path");
const {createHash,createHmac,randomBytes,timingSafeEqual}=require("node:crypto");
const {updatePolicy,previewSpecial}=require("./control.cjs");
const {CODE_BLOB}=require("./snapshot.cjs");
const PREFIX="/smart-bell",MAX_BODY=16000;
const sha=x=>createHash("sha256").update(JSON.stringify(x)).digest("hex");
const eq=(a,b)=>typeof a==="string"&&typeof b==="string"&&/^[a-f0-9]{64}$/.test(a)&&/^[a-f0-9]{64}$/.test(b)&&timingSafeEqual(Buffer.from(a),Buffer.from(b));
const validDate=s=>typeof s==="string"&&/^\d{4}-\d{2}-\d{2}$/.test(s)&&Number.isFinite(Date.parse(s+"T00:00:00Z"))&&new Date(s+"T00:00:00Z").toISOString().slice(0,10)===s;
const isoWib=t=>new Date(t+7*3600000).toISOString().slice(0,10);
function admin(s,now){return s?.account?.ptkId==="GR-08"&&s.account.role==="wakakur"&&s.account.active===true&&s.account.mustChange===false&&typeof s.expiresAt==="string"&&Date.parse(s.expiresAt)>now&&typeof s.binding==="string"&&s.binding.length>=16}
function verifySnapshot(s,now){
  if(!s||s.sourceCodeBlob!==CODE_BLOB||!Number.isSafeInteger(s.capturedAt)||s.capturedAt>now||now-s.capturedAt>120000||!Array.isArray(s.accounts)||!Array.isArray(s.rows)||!s.calendar||!s.coverage||!validDate(s.coverage.from)||!validDate(s.coverage.to)||s.coverage.from>isoWib(now)||s.coverage.to<isoWib(now))throw Error("SOURCE_NOT_READY");
  const data={sourceCodeBlob:s.sourceCodeBlob,sourceScheduleRevision:s.sourceScheduleRevision,coverage:s.coverage,calendar:s.calendar,accounts:s.accounts,rows:s.rows};
  if(sha(data)!==s.revision||!s.accounts.some(a=>a.ptkId==="GR-08"&&a.role==="wakakur"&&a.active===true))throw Error("SOURCE_NOT_READY");
  return s;
}
const respond=(res,status,data)=>{res.writeHead(status,{"Content-Type":"application/json; charset=utf-8","Cache-Control":"no-store","X-Content-Type-Options":"nosniff"});res.end(JSON.stringify(data))};
async function body(req){
  if(!/^application\/json(?:;|$)/i.test(req.headers["content-type"]||""))throw Error("INVALID_BODY");
  let chunks=[],size=0;for await(const ch of req){size+=ch.length;if(size>MAX_BODY)throw Error("INVALID_BODY");chunks.push(ch)}
  try{return JSON.parse(Buffer.concat(chunks).toString("utf8"))}catch(e){throw Error("INVALID_BODY")}
}
// No default identity or snapshot, no production calls, no dispatch route.
// resolveSession MUST validate server-side session without changing production;
// readSnapshot MUST return a fresh authoritative projection, never client data.
function createSmartBellHandler({resolveSession,readSnapshot,store,origin,clock=Date.now}){
  if(typeof resolveSession!=="function"||typeof readSnapshot!=="function"||!store||typeof store.read!=="function"||typeof store.transact!=="function")throw Error("TRUSTED_ADAPTERS_REQUIRED");
  const parsed=new URL(origin);
  if(parsed.origin!==origin||!(parsed.protocol==="https:"||parsed.hostname==="127.0.0.1"&&parsed.protocol==="http:"))throw Error("EXPLICIT_SECURE_ORIGIN_REQUIRED");
  const key=randomBytes(32);
  const csrf=s=>createHmac("sha256",key).update(s.binding+"|"+s.expiresAt).digest("hex");
  const snapshot=async()=>{try{return verifySnapshot(await readSnapshot(),clock())}catch(_){return null}};
  const checkWrite=(req,s)=>req.headers.origin===origin&&eq(req.headers["x-smart-bell-csrf"],csrf(s));
  const api=async(req,res,pathname,s)=>{
    if(req.method==="GET"&&pathname===PREFIX+"/api/status"){
      const state=await store.read(),source=await snapshot();
      if(!admin(s,clock()))return respond(res,401,{error:"WAKAKUR_REQUIRED"});
      const accounts=source?.accounts.map(a=>({ptkId:a.ptkId,name:a.name,role:a.role,active:a.active,rangkapMengajar:a.rangkapMengajar===true}))||[];
      return respond(res,200,{state,csrf:csrf(s),source:source?{revision:source.revision,scheduleRevision:source.sourceScheduleRevision,capturedAt:source.capturedAt,coverage:source.coverage,calendarStatus:source.calendar.kaldikStatus,summary:{blocks:source.rows.length,jtm:source.rows.reduce((sum,r)=>sum+r.jtm,0),rombels:new Set(source.rows.map(r=>r.kelas)).size,accounts:accounts.length,activeAccounts:accounts.filter(a=>a.active).length}}:null,accounts,dispatchEnabled:false});
    }
    if(req.method!=="POST")return respond(res,405,{error:"METHOD_NOT_ALLOWED"});
    if(!checkWrite(req,s))return respond(res,403,{error:"ORIGIN_OR_CSRF_INVALID"});
    const data=await body(req);
    if(!data||typeof data!=="object"||Array.isArray(data))throw Error("INVALID_BODY");
    if(pathname===PREFIX+"/api/policy"){
      const emergency=data.patch?.global?.enabled===false&&Object.keys(data.patch).length===1&&Object.keys(data.patch.global).length===1;
      const next=await store.transact(data.expectedVersion,async current=>{
        if(!admin(s,clock()))throw Error("WAKAKUR_REQUIRED");
        let accounts;
        if(emergency){accounts=[{ptkId:"GR-08",role:"wakakur",active:true}]}
        else{
          const latest=await snapshot();
          if(!latest||data.expectedSnapshotRevision!==latest.revision)throw Error("SOURCE_NOT_READY");
          accounts=latest.accounts;
        }
        return updatePolicy({state:current,session:s,now:clock(),expectedVersion:data.expectedVersion,patch:data.patch,accounts});
      });
      return respond(res,200,{state:next,dispatchEnabled:false});
    }
    if(pathname===PREFIX+"/api/preview"){
      const state=await store.read(),source=await snapshot();
      if(!source||data.expectedSnapshotRevision!==source.revision)throw Error("SOURCE_NOT_READY");
      if(data.expectedVersion!==state.version)throw Error("STALE_POLICY");
      const p=previewSpecial({state,snapshot:source,session:s,now:clock(),request:{...data.request,eventId:randomBytes(16).toString("hex")}});
      return respond(res,200,{preview:{title:p.title,message:p.message,tone:p.tone,recipientIds:p.recipientIds},dispatchEnabled:false});
    }
    return respond(res,404,{error:"NOT_FOUND"});
  };
  return async(req,res)=>{
    try{
      const pathname=new URL(req.url,origin).pathname;
      if(!(pathname===PREFIX||pathname.startsWith(PREFIX+"/")))return respond(res,404,{error:"NOT_FOUND"});
      const s=await resolveSession(req);
      if(!admin(s,clock()))return respond(res,401,{error:"WAKAKUR_REQUIRED"});
      if(pathname.startsWith(PREFIX+"/api/"))return await api(req,res,pathname,s);
      const asset=pathname===PREFIX||pathname===PREFIX+"/"?["menu.html","text/html"]:pathname===PREFIX+"/menu.css"?["menu.css","text/css"]:pathname===PREFIX+"/menu.js"?["menu.js","text/javascript"]:null;
      if(req.method!=="GET"||!asset)return respond(res,404,{error:"NOT_FOUND"});
      const content=await readFile(path.join(__dirname,asset[0]));
      res.writeHead(200,{"Content-Type":asset[1]+"; charset=utf-8","Cache-Control":"no-store","Content-Security-Policy":"default-src 'none'; script-src 'self'; style-src 'self'; connect-src 'self'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer"});res.end(content);
    }catch(e){
      const publicErrors={WAKAKUR_REQUIRED:401,STALE_POLICY:409,POLICY_BUSY:409,SOURCE_NOT_READY:409,INVALID_BODY:400};
      const status=publicErrors[e.message]||400;
      // Never expose source rows, secrets, or filesystem paths in errors.
      if(!res.headersSent)respond(res,status,{error:publicErrors[e.message]?e.message:"ACTION_REJECTED"});else res.end();
    }
  };
}
module.exports={createSmartBellHandler};
