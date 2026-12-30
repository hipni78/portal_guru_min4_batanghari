'use strict';
// Actual HTTP + SQLite staging harness, loopback only. TEST identities only.
// No production endpoints, credentials, portal session mutations, FCM or audio.
const {DatabaseSync}=require('node:sqlite');
const {randomBytes,randomUUID,createHash,createHmac,timingSafeEqual}=require('node:crypto');
const fs=require('node:fs'),path=require('node:path'),http=require('node:http');
const {DEFAULTS,planDay,admitDelivery}=require('./route.cjs');
const {clock}=require('./clock-web.json');
const {keypair,makeLease,publicFromPrivate}=require('./offline-issuer.cjs');
const WAKA='TEST-WAKA';
const fixtureStaff=[{id:WAKA,label:'Wakakur contoh',role:'wakakur',type:'guru'},
 {id:'TEST-GR-A',label:'Guru A',role:'guru',type:'guru'},
 {id:'TEST-GR-B',label:'Guru B',role:'guru',type:'guru'},
 {id:'TEST-GR-C',label:'Guru C',role:'guru',type:'guru'},
 {id:'TEST-GR-D',label:'Guru D',role:'guru',type:'guru'},
 {id:'TEST-TK-E',label:'Tendik E',role:'tendik',type:'tendik'}];
const FIELDS=['enabled','breakStart','breakEnd','transition','notifySubjectChangeSameClass'];
const configDefault=()=>Object.fromEntries(FIELDS.map(k=>[k,DEFAULTS[k]]));
const sha=x=>createHash('sha256').update(x).digest('hex');
const randomToken=()=>randomBytes(32).toString('base64url');
const iso=(ms)=>new Date(ms+7*3600000).toISOString().slice(0,10);
const integer=(x)=>Number.isSafeInteger(x);
const assertFixture=id=>/^TEST-(?:WAKA|GR-[A-D]|TK-E)$/.test(id);
const dateValid=d=>typeof d==='string'&&/^\d{4}-\d{2}-\d{2}$/.test(d)&&Number.isFinite(Date.parse(d+'T00:00:00Z'))&&new Date(d+'T00:00:00Z').toISOString().slice(0,10)===d;
const error=(status,reason)=>Object.assign(new Error(reason),{status,reason});
function strictObject(x,keys){return x&&typeof x==='object'&&!Array.isArray(x)&&Object.keys(x).length===keys.length&&keys.every(k=>Object.hasOwn(x,k));}
function openPilotStore(file){
 if(typeof file!=='string'||!path.isAbsolute(file)||path.basename(file)!=='bell-pilot-only.sqlite')throw Error('Dedicated pilot-only database path required');
 const existed=fs.existsSync(file);
 if(existed&&fs.lstatSync(file).isSymbolicLink())throw Error('No symlinks');
 const db=new DatabaseSync(file);
 try{
  if(existed){
   let row;try{row=db.prepare("SELECT value FROM metadata WHERE key='scope'").get();}catch{}
   if(row?.value!=='MIN4_BELL_V3_TEST_ONLY')throw Error('Refuse non-pilot database');
  }
  db.exec('PRAGMA foreign_keys=ON; PRAGMA busy_timeout=5000; PRAGMA journal_mode=WAL;');
  if(!existed){
   db.exec(`
    BEGIN IMMEDIATE;
    CREATE TABLE metadata(key TEXT PRIMARY KEY,value TEXT NOT NULL);
    CREATE TABLE accounts(id TEXT PRIMARY KEY CHECK(id GLOB 'TEST-*'),label TEXT NOT NULL,role TEXT NOT NULL,type TEXT NOT NULL,active INTEGER NOT NULL,must_change INTEGER NOT NULL DEFAULT 0);
    CREATE TABLE sessions(token_hash TEXT PRIMARY KEY,session_id TEXT NOT NULL UNIQUE,account_id TEXT NOT NULL REFERENCES accounts(id),role_at_issue TEXT NOT NULL,expires_at INTEGER NOT NULL,revoked INTEGER NOT NULL DEFAULT 0);
    CREATE TABLE config(singleton INTEGER PRIMARY KEY CHECK(singleton=1),revision INTEGER NOT NULL,settings TEXT NOT NULL);
    CREATE TABLE snapshots(date TEXT PRIMARY KEY,revision TEXT NOT NULL,valid_until INTEGER NOT NULL,kbm_active INTEGER NOT NULL CHECK(kbm_active IN(0,1)),verified INTEGER NOT NULL CHECK(verified IN(0,1)),rows_json TEXT NOT NULL);
    CREATE TABLE claims(event_id TEXT PRIMARY KEY,account_id TEXT NOT NULL REFERENCES accounts(id),claimed_at INTEGER NOT NULL,session_id TEXT NOT NULL,config_revision INTEGER NOT NULL,snapshot_revision TEXT NOT NULL);
    COMMIT;
   `);
   const meta=db.prepare('INSERT INTO metadata(key,value) VALUES (?,?)');
   meta.run('scope','MIN4_BELL_V3_TEST_ONLY');meta.run('hmac_key',randomBytes(32).toString('hex'));
   db.prepare('INSERT INTO config VALUES (1,1,?)').run(JSON.stringify(configDefault()));
   const insert=db.prepare('INSERT INTO accounts(id,label,role,type,active,must_change) VALUES (?,?,?,?,1,0)');
   for(const a of fixtureStaff)insert.run(a.id,a.label,a.role,a.type);
  }
  // Only the explicitly marked PILOT database is ever migrated.
  db.exec(`CREATE TABLE IF NOT EXISTS snapshot_ingest(
    date TEXT PRIMARY KEY REFERENCES snapshots(date),
    source_kind TEXT NOT NULL, source_revision TEXT NOT NULL, source_sequence INTEGER,
    digest TEXT NOT NULL
  );`);
  db.exec(`CREATE TABLE IF NOT EXISTS offline_test_device(
    account_id TEXT PRIMARY KEY REFERENCES accounts(id), device_id TEXT UNIQUE NOT NULL,
    generation INTEGER NOT NULL DEFAULT 0
  );`);
  if(!db.prepare("SELECT 1 FROM metadata WHERE key='offline_test_private'").get()){
   const kp=keypair();db.prepare('INSERT INTO metadata VALUES (?,?)').run('offline_test_private',kp.privateKey.toString('base64'));
  }
  return db;
 }catch(e){db.close();throw e;}
}
function openPilot({file,now=()=>Date.now(),uiHtml=null}){
 const db=openPilotStore(file);
 const key=Buffer.from(db.prepare("SELECT value FROM metadata WHERE key='hmac_key'").get().value,'hex');
 const cfg=()=>{const r=db.prepare('SELECT revision,settings FROM config WHERE singleton=1').get();return {revision:r.revision,settings:JSON.parse(r.settings)};};
 function txn(f){
  db.exec('BEGIN IMMEDIATE');
  try{const v=f();db.exec('COMMIT');return v;}catch(e){db.exec('ROLLBACK');throw e;}
 }
 function sessionFor(hash,t=now()){
  const x=db.prepare(`SELECT s.session_id,s.account_id,s.role_at_issue,s.expires_at,
    a.label,a.role,a.type,a.active,a.must_change FROM sessions s JOIN accounts a ON a.id=s.account_id
    WHERE s.token_hash=? AND s.revoked=0 AND s.expires_at>? AND a.active=1 AND a.role=s.role_at_issue`).get(hash,t);
  if(!x)return null;
  return {verified:true,accountId:x.account_id,sessionId:x.session_id,expiresAt:x.expires_at,role:x.role,type:x.type,label:x.label,mustChange:!!x.must_change};
 }
 function auth(req,t=now()){
  const m=/^Bearer ([A-Za-z0-9_-]{43})$/.exec(req.headers.authorization||'');
  if(!m)throw error(401,'SESSION_INVALID');
  const hash=sha(m[1]),s=sessionFor(hash,t);
  if(!s)throw error(401,'SESSION_INVALID');
  if(s.mustChange)throw error(403,'PASSWORD_CHANGE_REQUIRED');
  return {hash,s};
 }
 function admin(s){if(s.accountId!==WAKA||s.role!=='wakakur')throw error(403,'WAKAKUR_ONLY');}
 function snapshot(date){
  const r=db.prepare('SELECT * FROM snapshots WHERE date=?').get(date);
  if(!r)return null;
  const staff=db.prepare('SELECT id,type,active,must_change FROM accounts ORDER BY id').all().map(a=>({id:a.id,type:a.type,active:!!a.active&&!a.must_change}));
  return {verified:!!r.verified,revision:r.revision,date:r.date,validUntil:r.valid_until,kbmActive:!!r.kbm_active,rows:JSON.parse(r.rows_json),staff};
 }
 function issueSession(id,expiresAt){
  // Trusted test harness only, not an HTTP endpoint and not actual portal login.
  if(!assertFixture(id)||!integer(expiresAt)||expiresAt<=now())throw Error('Invalid test session');
  const a=db.prepare('SELECT role,active FROM accounts WHERE id=?').get(id);
  if(!a?.active)throw Error('Inactive test account');
  const token=randomToken();db.prepare('INSERT INTO sessions VALUES (?,?,?,?,?,0)').run(sha(token),randomUUID(),id,a.role,expiresAt);
  return token;
 }
 function seedSnapshot({date,revision,validUntil,kbmActive,verified=true,rows,sourceKind='TRUSTED_TEST',sourceSequence=null}){
  // Internal staging interface, never exposed by HTTP; only TEST records.
  const signed=sourceKind==='SIGNED_HTTP';
  if(!dateValid(date)||typeof revision!=='string'||!/^test-[-a-zA-Z0-9_]{1,100}$/.test(revision)||!integer(validUntil)||
   typeof kbmActive!=='boolean'||typeof verified!=='boolean'||!Array.isArray(rows)||rows.some(r=>!r||!assertFixture(r.pengampuId))||
   !['TRUSTED_TEST','LOCAL_FIXTURE','SIGNED_HTTP'].includes(sourceKind)||(signed?(!integer(sourceSequence)||sourceSequence<1):sourceSequence!==null))throw Error('Invalid test snapshot');
  // Every changed/restored decision gets a new UUID; do not resurrect an old ticket if A -> B -> A.
  const json=JSON.stringify(rows),digest=sha(JSON.stringify({validUntil,kbmActive,rows,verified}));
  return txn(()=>{
   const old=db.prepare('SELECT * FROM snapshots WHERE date=?').get(date);
   const meta=db.prepare('SELECT * FROM snapshot_ingest WHERE date=?').get(date);
   if(meta&&meta.source_kind!==sourceKind)throw Error('Snapshot source kind changed');
   if(signed&&meta&&sourceSequence<meta.source_sequence)throw Error('Snapshot source rollback');
   const sameSource=!!meta&&meta.source_revision===revision&&meta.source_sequence===sourceSequence;
   if(signed&&meta&&sourceSequence===meta.source_sequence&&(!sameSource||meta.digest!==digest))throw Error('Snapshot source revision conflict');
   if(sameSource&&meta.digest!==digest)throw Error('Snapshot source revision conflict');
   // Unmodified valid state: leave SQLite row and effective revision exactly unchanged.
   if(sameSource&&meta.digest===digest&&old&&!!old.verified===verified&&old.valid_until===validUntil&&
      !!old.kbm_active===kbmActive&&old.rows_json===json)
    return {status:'UNCHANGED',revision:old.revision,sourceRevision:revision};
   const effective='test-'+randomUUID();
   db.prepare(`INSERT INTO snapshots VALUES (?,?,?,?,?,?) ON CONFLICT(date) DO UPDATE SET
      revision=excluded.revision,valid_until=excluded.valid_until,kbm_active=excluded.kbm_active,verified=excluded.verified,rows_json=excluded.rows_json`)
     .run(date,effective,validUntil,kbmActive?1:0,verified?1:0,json);
   db.prepare(`INSERT INTO snapshot_ingest VALUES (?,?,?,?,?) ON CONFLICT(date) DO UPDATE SET
      source_kind=excluded.source_kind,source_revision=excluded.source_revision,source_sequence=excluded.source_sequence,digest=excluded.digest`)
     .run(date,sourceKind,revision,sourceSequence,digest);
   return {status:old&&!old.verified&&verified?'RESTORED':old?'UPDATED':'IMPORTED',revision:effective,sourceRevision:revision};
  });
 }
 function invalidateSnapshot(date){
  if(!dateValid(date))throw Error('Invalid test date');
  // Invalidate existing grants immediately; repeated bad reads do not churn revisions.
  db.prepare('UPDATE snapshots SET verified=0,revision=? WHERE date=? AND verified=1').run('test-'+randomUUID(),date);
 }
 function setFixtureAccount(id,{active,mustChange,role}){
  if(!assertFixture(id))throw Error('Test identity only');
  return txn(()=>{
   const a=db.prepare('SELECT * FROM accounts WHERE id=?').get(id);
   if(!a||!['guru','wakakur','tendik'].includes(role??a.role))throw Error('Invalid test identity');
   if(active!==undefined&&typeof active!=='boolean'||mustChange!==undefined&&typeof mustChange!=='boolean')throw Error('Invalid test account state');
   const next={active:active===undefined?a.active:+active,mustChange:mustChange===undefined?a.must_change:+mustChange,role:role??a.role};
   db.prepare('UPDATE accounts SET active=?,must_change=?,role=? WHERE id=?').run(next.active,next.mustChange,next.role,id);
   // Do not resurrect grants after reactivation, role reversal, or clearing forced password change.
   if(next.active!==a.active||next.role!==a.role||(a.must_change===1&&next.mustChange===0))
    db.prepare('UPDATE sessions SET revoked=1 WHERE account_id=?').run(id);
  });
 }
 function bindOfflineDevice(token,device){
  // Trusted test harness only. A single designated test device per account.
  // No transfer/reassignment in pilot; an unexpired signed offline lease cannot be remotely recalled.
  if(!/^TEST-DEVICE-[A-Za-z0-9_-]{1,45}$/.test(device)||typeof token!=='string')throw Error('Invalid test device');
  return txn(()=>{
   const session=sessionFor(sha(token));if(!session||session.mustChange)throw Error('Invalid test session');
   const row=db.prepare('SELECT * FROM offline_test_device WHERE account_id=?').get(session.accountId);
   if(row&&row.device_id!==device)throw Error('Another designated test device');
   if(!row)db.prepare('INSERT INTO offline_test_device(account_id,device_id) VALUES (?,?)').run(session.accountId,device);
   return {accountId:session.accountId,sessionId:session.sessionId,device};
  });
 }
 const privateOffline=Buffer.from(db.prepare("SELECT value FROM metadata WHERE key='offline_test_private'").get().value,'base64');
 function issueOfflineLease(token,device){
  // Called by harness; HTTP path intentionally absent in this prototype.
  if(typeof token!=='string')throw Error('Invalid test session');
  return txn(()=>{
   const t=now(),session=sessionFor(sha(token),t);if(!session||session.mustChange)throw Error('Invalid test session');
   const d=db.prepare('SELECT * FROM offline_test_device WHERE account_id=?').get(session.accountId);
   if(!d||d.device_id!==device)throw Error('Designated test device required');
   const c=cfg(),generation=d.generation+1;
   const lease=makeLease({device,session,snapshot:snapshot(iso(t)),settings:c.settings,configRevision:c.revision,generation,now:t,privateKey:privateOffline});
   db.prepare('UPDATE offline_test_device SET generation=? WHERE account_id=?').run(generation,session.accountId);
   return lease;
  });
 }
 function sign(payload){
  const data=Buffer.from(JSON.stringify(payload)).toString('base64url');
  return data+'.'+createHmac('sha256',key).update(data).digest('base64url');
 }
 function verify(ticket){
  if(typeof ticket!=='string'||ticket.length>8192||!/^[-\w]+\.[-\w]+$/.test(ticket))throw error(400,'INVALID_TICKET');
  const [data,sig]=ticket.split('.'),a=Buffer.from(sig,'base64url'),b=createHmac('sha256',key).update(data).digest();
  if(a.length!==b.length||!timingSafeEqual(a,b))throw error(400,'INVALID_TICKET');
  try{return JSON.parse(Buffer.from(data,'base64url').toString('utf8'));}catch{throw error(400,'INVALID_TICKET');}
 }
 function buildPlan(s,t,date=iso(t)){
  if(date!==iso(t))throw error(400,'TODAY_ONLY');
  const c=cfg(), snap=snapshot(date);
  const plan=planDay({snapshot:snap,session:s,settings:c.settings,clock,now:t});
  return {configRevision:c.revision,snapshotRevision:snap?.revision??null,snapshotVerified:!!(snap?.verified&&snap.validUntil>t),reason:plan.reason,
    events:plan.events.map(e=>({id:e.id,timeStr:e.timeStr,at:e.at,kind:e.kind,detail:e.detail,deadline:e.deadline,
      ticket:sign({scope:'TEST_ONLY',configRevision:c.revision,event:e})}))};
 }
 function preview(t,timeStr){
  if(!/^(?:[01]\d|2[0-3]):[0-5]\d$/.test(timeStr||''))throw error(400,'INVALID_TIME');
  const date=iso(t),c=cfg(),snap=snapshot(date);
  const list=db.prepare('SELECT id,label,active,must_change FROM accounts ORDER BY id').all();
  return list.map(a=>{
   const valid=db.prepare(`SELECT token_hash FROM sessions WHERE account_id=? AND revoked=0 AND expires_at>?
       ORDER BY expires_at DESC`).all(a.id,t).map(x=>sessionFor(x.token_hash,t)).find(s=>s&&!s.mustChange);
   if(!valid)return {id:a.id,label:a.label,recipient:false,reason:'NO_VALID_SESSION'};
   const plan=planDay({snapshot:snap,session:valid,settings:c.settings,clock,now:t});
   const e=plan.events.find(x=>x.timeStr===timeStr);
   return {id:a.id,label:a.label,recipient:!!e,reason:e?.kind??(plan.reason==='OK'?'TIDAK_ADA_PERGANTIAN':plan.reason)};
  });
 }
 function claim(authenticated,t,ticket){
  const p=verify(ticket);
  if(p.scope!=='TEST_ONLY'||!p.event||!integer(p.configRevision))throw error(400,'INVALID_TICKET');
  const e=p.event;
  if(e.accountId!==authenticated.s.accountId||e.sessionId!==authenticated.s.sessionId)throw error(403,'TICKET_NOT_OWNED');
  return txn(()=>{
   const s=sessionFor(authenticated.hash,t);
   if(!s||s.mustChange)throw error(401,'SESSION_INVALID');
   const c=cfg();
   if(c.revision!==p.configRevision)return {deliver:false,reason:'CONFIG_CHANGED',playSound:false};
   if(e.date!==iso(t))return {deliver:false,reason:'DAY_CHANGED',playSound:false};
   const snap=snapshot(e.date);
   // SQLite UNIQUE event_id is account/date/time stable, even across sessions/restart.
   const seen={
    has:id=>!!db.prepare('SELECT 1 FROM claims WHERE event_id=?').get(id),
    add:id=>db.prepare('INSERT INTO claims VALUES (?,?,?,?,?,?)').run(id,s.accountId,t,s.sessionId,c.revision,snap.revision)
   };
   const decision=admitDelivery({event:e,now:t,session:s,snapshot:snap,settings:c.settings,clock,seen,
    deviceSoundAllowed:false,personalSoundEnabled:false});
   // This is only an eligibility grant, NEVER playback or push in this test server.
   return {deliver:decision.deliver,reason:decision.reason,playSound:false,voice:false,
    ...(decision.deliver?{candidateTone:'SHORT_ONCE',scope:'TEST_ONLY'}:{})};
  });
 }
 async function body(req){
  if(req.headers['content-type']?.split(';')[0]!=='application/json')throw error(415,'JSON_REQUIRED');
  let n=0,parts=[];
  for await(const chunk of req){n+=chunk.length;if(n>16384)throw error(413,'BODY_TOO_LARGE');parts.push(chunk);}
  try{return JSON.parse(Buffer.concat(parts).toString('utf8'));}catch{throw error(400,'INVALID_JSON');}
 }
 function send(res,status,object){
  res.writeHead(status,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer'});
  res.end(JSON.stringify(object));
 }
 let origin;
 const server=http.createServer(async(req,res)=>{
  try{
   if(req.headers.host!==new URL(origin).host||(req.headers.origin&&req.headers.origin!==origin))throw error(403,'LOOPBACK_ONLY');
   const url=new URL(req.url,origin), t=now();
   if(url.origin!==origin||!integer(t))throw error(400,'INVALID_REQUEST');
   const method=req.method,route=url.pathname;
   if(route==='/health'&&method==='GET')return send(res,200,{status:'TEST_ONLY',network:'loopback',delivery:'disabled'});
   if(route==='/pilot'&&method==='GET'&&typeof uiHtml==='string'){
    res.writeHead(200,{'Content-Type':'text/html; charset=utf-8','Cache-Control':'no-store','X-Content-Type-Options':'nosniff','Referrer-Policy':'no-referrer','X-Frame-Options':'DENY'});return res.end(uiHtml);
   }
   const a=auth(req,t); 
   if(route==='/v3/me'&&method==='GET'){
    const snap=snapshot(iso(t)),c=cfg(),day=['Minggu','Senin','Selasa','Rabu','Kamis','Jumat','Sabtu'][new Date(iso(t)+'T00:00:00Z').getUTCDay()],slots=clock[day];
    return send(res,200,{scope:'TEST_ONLY',label:a.s.label,role:a.s.role,canAdmin:a.s.accountId===WAKA&&a.s.role==='wakakur',date:iso(t),snapshotRevision:snap?.revision??null,snapshotValid:!!(snap?.verified&&snap.validUntil>t),kbmActive:snap?.kbmActive??null,configRevision:c.revision,times:slots?[...new Set([...slots.slots.slice(1).map(x=>x.start),...slots.breaks.map(x=>x.timeStr)])].sort():[]});
   }
   if(route==='/v3/config'&&method==='GET'){admin(a.s);return send(res,200,cfg());}
   if(route==='/v3/config'&&method==='PUT'){
    admin(a.s);const v=await body(req);
    if(!strictObject(v,['expectedRevision','settings'])||!integer(v.expectedRevision)||!strictObject(v.settings,FIELDS)||!FIELDS.every(k=>typeof v.settings[k]==='boolean'))throw error(400,'INVALID_CONFIG');
    const result=txn(()=>{
     // Verify current account/role again after parsing body.
     const s=sessionFor(a.hash,now());if(!s||s.mustChange)throw error(401,'SESSION_INVALID');admin(s);
     const c=cfg();if(c.revision!==v.expectedRevision)throw error(409,'STALE_CONFIG');
     db.prepare('UPDATE config SET revision=revision+1,settings=? WHERE singleton=1').run(JSON.stringify(v.settings));
     return cfg();
    });return send(res,200,result);
   }
   if(route==='/v3/plan'&&method==='GET'){
    if([...url.searchParams.keys()].some(k=>k!=='date')||url.searchParams.getAll('date').length>1)throw error(400,'INVALID_QUERY');
    return send(res,200,buildPlan(a.s,t,url.searchParams.get('date')||iso(t)));
   }
   if(route==='/v3/preview'&&method==='GET'){admin(a.s);return send(res,200,{scope:'TEST_ONLY',configRevision:cfg().revision,snapshotRevision:snapshot(iso(t))?.revision??null,snapshotVerified:!!(snapshot(iso(t))?.verified&&snapshot(iso(t)).validUntil>t),recipients:preview(t,url.searchParams.get('time'))});}
   if(route==='/v3/claim'&&method==='POST'){
    const v=await body(req);if(!strictObject(v,['ticket']))throw error(400,'INVALID_CLAIM');
    return send(res,200,claim(a,now(),v.ticket));
   }
   if(route==='/v3/logout'&&method==='POST'){
    db.prepare('UPDATE sessions SET revoked=1 WHERE token_hash=?').run(a.hash);return send(res,200,{ok:true});
   }
   throw error(404,'NOT_FOUND');
  }catch(e){if(!res.headersSent)send(res,e.status||500,{error:e.reason||'PILOT_ERROR'});else res.end();}
 });
 async function start(){await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});origin='http://127.0.0.1:'+server.address().port;return origin;}
 async function close(){if(server.listening)await new Promise((r,j)=>server.close(e=>e?j(e):r()));db.close();}
 return {start,close,issueSession,bindOfflineDevice,issueOfflineLease,offlineTestPublicKey:()=>publicFromPrivate(privateOffline).toString('base64url'),seedSnapshot,invalidateSnapshot,setFixtureAccount,countClaims:()=>db.prepare('SELECT COUNT(*) AS n FROM claims').get().n};
}
module.exports={openPilot};
