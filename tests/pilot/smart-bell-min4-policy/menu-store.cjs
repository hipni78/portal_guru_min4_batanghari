"use strict";
const fs=require("node:fs/promises"),path=require("node:path"),{randomBytes}=require("node:crypto");
const {initialState}=require("./control.cjs");
const flags=["enabled","general","transition","special"];
function validate(s){
  if(!s||Object.keys(s).some(k=>!["version","mode","perAccount",...flags].includes(k))||!Number.isSafeInteger(s.version)||s.version<0||!["auto","manual"].includes(s.mode)||flags.some(k=>typeof s[k]!=="boolean")||!s.perAccount||typeof s.perAccount!=="object"||Array.isArray(s.perAccount))throw Error("INVALID_POLICY_STORE");
  for(const [id,p] of Object.entries(s.perAccount)){
    if(!/^(GR|TK|KM)-[A-Za-z0-9_-]{1,20}$/.test(id)||!p||typeof p!=="object"||Array.isArray(p))throw Error("INVALID_POLICY_STORE");
    for(const [k,v] of Object.entries(p))if(flags.includes(k)?typeof v!=="boolean":k!=="mutedUntil"||!Number.isSafeInteger(v)||v<0)throw Error("INVALID_POLICY_STORE");
  }
  return s;
}
// Isolated deployment-owned filesystem only; no Google Sheets or Portal writes.
// Exclusive file lock + atomic rename. On abnormal crash, leftover lock fails closed.
function createFileStore(file){
  if(typeof file!=="string"||!path.isAbsolute(file))throw Error("ABSOLUTE_PRIVATE_POLICY_PATH_REQUIRED");
  const dir=path.dirname(file);
  async function read(){try{return validate(JSON.parse(await fs.readFile(file,"utf8")))}catch(e){if(e.code==="ENOENT")return initialState();throw e}}
  async function transact(expectedVersion,fn){
    await fs.mkdir(dir,{recursive:true,mode:0o700});
    let lock;
    try{lock=await fs.open(file+".lock","wx",0o600)}catch(e){if(e.code==="EEXIST")throw Error("POLICY_BUSY");throw e}
    let tmp;
    try{
      const current=await read();
      if(current.version!==expectedVersion)throw Error("STALE_POLICY");
      const next=validate(await fn(structuredClone(current)));
      if(next.version!==current.version+1)throw Error("INVALID_NEXT_REVISION");
      tmp=file+"."+randomBytes(12).toString("hex")+".tmp";
      const h=await fs.open(tmp,"wx",0o600);
      try{await h.writeFile(JSON.stringify(next)+"\n","utf8");await h.sync()}finally{await h.close()}
      await fs.rename(tmp,file);tmp=undefined;
      return next;
    }finally{if(tmp)await fs.unlink(tmp).catch(()=>{});await lock.close();await fs.unlink(file+".lock")}
  }
  return {read,transact};
}
module.exports={createFileStore};
