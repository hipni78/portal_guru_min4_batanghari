'use strict';
// Read-only source harness for distinct localhost HTTP server. No live portal.
const http=require('node:http'),{randomBytes,createHmac,timingSafeEqual}=require('node:crypto');
const {normalizeFixture}=require('./fixture.cjs');
const shaHmac=(key,nonce,date,raw)=>createHmac('sha256',key).update('MIN4-BELL-SNAPSHOT-TEST-V1\n'+nonce+'\n'+date+'\n').update(raw).digest('hex');
const eq=(a,b)=>typeof a==='string'&&typeof b==='string'&&a.length===b.length&&Buffer.byteLength(a)===Buffer.byteLength(b)&&timingSafeEqual(Buffer.from(a),Buffer.from(b));
const dateOf=t=>new Date(t+7*3600000).toISOString().slice(0,10);
const seq=x=>typeof x==='string'&&/^[1-9][0-9]{0,14}$/.test(x)&&Number.isSafeInteger(Number(x))?Number(x):null;
const err=message=>new Error(message);
function openStagingSource(){
 // Generated per-test secrets. No portal/API keys, no HTTP issuance endpoint.
 const readToken=randomBytes(32).toString('base64url'),key=randomBytes(32);
 const snapshots=new Map();let origin,mode='NORMAL',reads=0,mutations=0;
 const server=http.createServer((req,res)=>{
  const send=(status,body,headers={})=>{res.writeHead(status,{'Content-Type':'application/json','Cache-Control':'no-store',...headers});res.end(body);};
  try{
   if(req.headers.host!==new URL(origin).host||req.headers.origin)return send(403,'{}');
   if(req.method!=='GET')return send(405,'{}',{Allow:'GET'});
   if(!eq(req.headers.authorization,'Bearer '+readToken))return send(401,'{}');
   const u=new URL(req.url,origin);
   if(u.origin!==origin||u.pathname!=='/snapshot'||[...u.searchParams.keys()].some(k=>k!=='date')||u.searchParams.getAll('date').length!==1)return send(404,'{}');
   const date=u.searchParams.get('date'),nonce=req.headers['x-min4-test-nonce'];
   if(typeof nonce!=='string'||!/^[-A-Za-z0-9_]{43}$/.test(nonce))return send(400,'{}');
   reads++;
   if(mode==='UNAVAILABLE')return send(503,'{}');
   if(mode==='REDIRECT')return send(302,'{}',{Location:origin+'/forbidden'});
   if(mode==='TOO_LARGE')return send(200,' '.repeat(270001));
   const x=snapshots.get(date);if(!x)return send(404,'{}');
   const raw=Buffer.from(JSON.stringify(x));
   const signature=shaHmac(key,mode==='REPLAY_NONCE'?'A'.repeat(43):nonce,date,raw);
   const body=mode==='TAMPER_BODY'?Buffer.concat([raw,Buffer.from(' ')]):raw;
   return send(200,body,{'X-MIN4-Test-Signature':mode==='BAD_SIGNATURE'?'0'.repeat(64):signature});
  }catch{return send(500,'{}');}
 });
 return {
  async start(){await new Promise((r,j)=>{server.once('error',j);server.listen(0,'127.0.0.1',r);});origin='http://127.0.0.1:'+server.address().port;return origin;},
  async close(){if(server.listening)await new Promise((r,j)=>server.close(e=>e?j(e):r()));},
  get origin(){return origin;},credentials:()=>({readToken,key:Buffer.from(key)}),
  // Trusted fixture harness only: no HTTP write route.
  seed:x=>{snapshots.set(x.date,structuredClone(x));mutations++;},
  mode:x=>{mode=x;},stats:()=>({reads,mutations})
 };
}
function openReadonlyAdapter({origin,readToken,key,now=()=>Date.now()}){
 // Refuse even attempting DNS, external HTTP, redirects, real portal domains.
 if(typeof origin!=='string'||!/^http:\/\/127\.0\.0\.1:[1-9][0-9]{0,4}$/.test(origin)||
    Number(new URL(origin).port)<1||Number(origin.split(':').at(-1))>65535||
    !/^[-A-Za-z0-9_]{43}$/.test(readToken)||!Buffer.isBuffer(key)||key.length!==32)throw err('Trusted loopback source required');
 const secret=Buffer.from(key);let inFlight=null;
 async function doSync(pilot,expectedDate){
  // Date must be the current WIB test day. This routine never changes real data.
  const started=now();if(!Number.isSafeInteger(started)||dateOf(started)!==expectedDate)throw err('Sync date is not current WIB');
  try{
   const nonce=randomBytes(32).toString('base64url');
   const response=await fetch(origin+'/snapshot?date='+encodeURIComponent(expectedDate),{method:'GET',redirect:'error',cache:'no-store',
    signal:AbortSignal.timeout(2500),headers:{Authorization:'Bearer '+readToken,'X-MIN4-Test-Nonce':nonce}});
   if(response.status!==200||response.headers.get('content-type')!=='application/json')throw err('Source unavailable or refused');
   let bytes=0;const parts=[];for await(const part of response.body){bytes+=part.byteLength;if(bytes>256000)throw err('Source body too large');parts.push(Buffer.from(part));}
   const raw=Buffer.concat(parts);
   const signature=response.headers.get('x-min4-test-signature');
   if(!eq(signature,shaHmac(secret,nonce,expectedDate,raw)))throw err('Snapshot signature invalid');
   const ended=now();if(!Number.isSafeInteger(ended)||dateOf(ended)!==expectedDate||ended<started)throw err('Sync time changed');
   const x=normalizeFixture(JSON.parse(raw),expectedDate,ended),sequence=seq(x.sourceRevision);
   if(sequence===null)throw err('Source sequence invalid');
   return pilot.seedSnapshot({date:x.date,revision:'test-signed-'+sequence,validUntil:x.validUntil,kbmActive:x.kbmActive,rows:x.rows,verified:true,sourceKind:'SIGNED_HTTP',sourceSequence:sequence});
  }catch(e){pilot.invalidateSnapshot(expectedDate);throw e;}
 }
 return {
  // Serialize this adapter's requests; overlapping reads of the same date share one result.
  sync(pilot,date){
   if(inFlight){if(inFlight.pilot===pilot&&inFlight.date===date)return inFlight.promise;return Promise.reject(err('Another sync running'));}
   const promise=doSync(pilot,date).finally(()=>{inFlight=null;});inFlight={pilot,date,promise};return promise;
  }
 };
}
module.exports={openStagingSource,openReadonlyAdapter};
