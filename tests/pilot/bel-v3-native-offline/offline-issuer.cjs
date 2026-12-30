'use strict';
// Asymmetric offline lease for TEST identities; no portal credentials or internet.
const {generateKeyPairSync,sign,createPrivateKey,createPublicKey}=require('node:crypto');
const {planDay}=require('./route.cjs'),{clock}=require('./clock-web.json');
const SCOPE='MIN4-OFFLINE-TEST-V1',MAX_LEASE_MS=60*60*1000;
const dateOf=t=>new Date(t+7*3600000).toISOString().slice(0,10);
const id=x=>typeof x==='string'&&/^TEST-[A-Za-z0-9_-]{1,64}$/.test(x);
const token=x=>typeof x==='string'&&/^[-A-Za-z0-9_]{1,100}$/.test(x);
const int=x=>Number.isSafeInteger(x)&&x>=0;
const keypair=()=>generateKeyPairSync('ec',{namedCurve:'prime256v1',publicKeyEncoding:{type:'spki',format:'der'},privateKeyEncoding:{type:'pkcs8',format:'der'}});
function makeLease({device,session,snapshot,settings,configRevision,generation,now,privateKey}){
 if(!id(device)||!session?.verified||!id(session.accountId)||!token(session.sessionId)||!int(session.expiresAt)||session.expiresAt<=now||
  !int(now)||!int(configRevision)||!int(generation)||generation<1)throw Error('Invalid test lease request');
 const date=dateOf(now),dayEnd=Date.parse(date+'T23:59:59.999+07:00')+1;
 const snapValid=!!(snapshot?.verified&&snapshot.date===date&&int(snapshot.validUntil)&&snapshot.validUntil>now);
 const expires=Math.min(now+MAX_LEASE_MS,session.expiresAt,dayEnd,snapValid?snapshot.validUntil:Number.MAX_SAFE_INTEGER);
 if(expires<=now)throw Error('Lease expired');
 const plan=planDay({snapshot,session,settings,clock,now});
 const events=plan.events.filter(e=>e.at<expires).map(e=>({at:e.at,deadline:Math.min(e.deadline,expires-1),kind:e.kind}));
 const revision=snapValid&&token(snapshot.revision)?snapshot.revision:'test-unavailable';
 const lines=[SCOPE,device,session.accountId,session.sessionId,String(generation),String(now),String(expires),date,revision,String(configRevision),String(events.length),...events.map(e=>[e.at,e.deadline,e.kind].join('|'))];
 const payload=Buffer.from(lines.join('\n'),'utf8'),key=Buffer.isBuffer(privateKey)?createPrivateKey({key:privateKey,format:'der',type:'pkcs8'}):privateKey;
 return {payload:payload.toString('base64url'),signature:sign('sha256',payload,key).toString('base64url'),count:events.length,expires,generation};
}
function publicFromPrivate(privateKey){return createPublicKey(createPrivateKey({key:privateKey,format:'der',type:'pkcs8'})).export({type:'spki',format:'der'});}
module.exports={SCOPE,MAX_LEASE_MS,keypair,makeLease,publicFromPrivate};
