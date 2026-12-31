"use strict";
// Isolated scheduled preview runner. No FCM connection, no credentials,
// no automatic startup and no production writes. A later real worker needs
// separately approved transport and a separate atomic delivery ledger.
const fs=require("node:fs"),path=require("node:path");
const {planAuditedDay}=require("./snapshot.cjs");
const {preparePilotEnvelope}=require("./delivery-adapter.cjs");
const check=(ok,message)=>{if(!ok)throw new Error(message)};
const dateWib=ms=>new Date(ms+7*3600000).toISOString().slice(0,10);
function openPreviewLedger(dir){
  check(typeof dir==="string"&&path.isAbsolute(dir),"PRIVATE_ABSOLUTE_LEDGER_REQUIRED");
  const stat=fs.lstatSync(dir);
  check(stat.isDirectory()&&!stat.isSymbolicLink()&&fs.realpathSync(dir)===path.resolve(dir),"INVALID_LEDGER_DIRECTORY");
  check((stat.mode&0o077)===0&&(typeof process.getuid!=="function"||stat.uid===process.getuid()),"LEDGER_DIRECTORY_NOT_PRIVATE");
  return Object.freeze({claim(envelope,now){
    check(envelope?.status==="LOCKED_PREVIEW_ONLY"&&envelope.delivery===false&&envelope.recipientId==="GR-08"&&/^[0-9a-f]{32}$/.test(envelope.ledgerKey),"PREVIEW_ONLY");
    check(Number.isSafeInteger(now)&&now>=envelope.dueAt&&now<envelope.expiresAt,"EXPIRED_PREVIEW_CLAIM");
    // O_EXCL is the claim. A crash or incomplete write still blocks a repeat.
    // Store only a hashed event key, time and PREVIEW status; never message/token.
    const file=path.join(dir,"preview-"+envelope.ledgerKey+".json");
    let fd;
    try{fd=fs.openSync(file,fs.constants.O_WRONLY|fs.constants.O_CREAT|fs.constants.O_EXCL|fs.constants.O_NOFOLLOW,0o600);}
    catch(e){if(e.code==="EEXIST")return false;throw e;}
    try{fs.writeFileSync(fd,JSON.stringify({status:"PREVIEW_ONLY",recordedAt:now,dueAt:envelope.dueAt}));fs.fsyncSync(fd);}
    finally{fs.closeSync(fd);}
    // A proper local filesystem is required; fsync the directory for durability.
    const d=fs.openSync(dir,fs.constants.O_RDONLY|fs.constants.O_DIRECTORY);try{fs.fsyncSync(d);}finally{fs.closeSync(d);}
    return true;
  }});
}
function createPreviewRunner({readCurrent,makeSource,ledger,clock=Date.now}){
  check(typeof readCurrent==="function"&&typeof makeSource==="function"&&typeof ledger?.claim==="function"&&typeof clock==="function","MISSING_TRUSTED_ADAPTER");
  let pending=[],busy=false;
  return Object.freeze({async tick(){
    if(busy)return {status:"BUSY",delivery:false,records:[]};
    busy=true;
    try{
      const {state,snapshot}=await readCurrent();
      const now=clock();check(Number.isSafeInteger(now)&&now>=0,"INVALID_CLOCK");
      // Never reconstruct missed events after a restart or after source outage.
      const due=pending.filter(e=>e.at<=now);pending=[];
      const future=planAuditedDay({state,snapshot,now,date:dateWib(now),makeSource}).filter(e=>e.recipientId==="GR-08");
      const records=[];
      for(const e of due){
        try{
          const at=clock();const envelope=preparePilotEnvelope({event:e,state,snapshot,now:at,makeSource});
          const claimed=ledger.claim(envelope,clock());
          records.push({status:claimed?"LOCKED_PREVIEW_RECORDED":"DUPLICATE_PREVIEW",ledgerKey:envelope.ledgerKey,dueAt:e.at});
        }catch(_){records.push({status:"REJECTED",dueAt:e.at});}
      }
      pending=future;
      return {status:"LOCKED",delivery:false,pendingCount:pending.length,records};
    }catch(_){pending=[];return {status:"SOURCE_OR_LEDGER_BLOCKED",delivery:false,records:[]};}
    finally{busy=false;}
  }});
}
module.exports={openPreviewLedger,createPreviewRunner};
