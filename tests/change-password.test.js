// Run: node tests/change-password.test.js
const assert=require("node:assert/strict"),fs=require("node:fs"),path=require("node:path"),vm=require("node:vm");
const root=path.join(__dirname,"..");
const backend=fs.readFileSync(path.join(root,"backend/Code.gs"),"utf8");
const index=fs.readFileSync(path.join(root,"index.html"),"utf8");
const server=backend.slice(backend.indexOf("function changePortalPassword_(session,p)"),backend.indexOf("var SHEET_LOGIN_HISTORY"));
let account={ptkId:"GR-01",row:2,salt:"old-salt",hash:"hash:oldpass",failures:0,lockUntil:0};
const session={account,tokenHash:"current"},rows=[["current","GR-01",0,0,0,"",0],["other","GR-01",0,0,0,"",0],["tendik","TK-01",0,0,0,"",0]];
let writes=0, releases=0;
const ctx=vm.createContext({
 authPasswordValid_:p=>typeof p==="string"&&p.length>=6&&p.length<=128,
 LockService:{getScriptLock:()=>({waitLock(){},releaseLock(){releases++}})},
 requirePortalSession_:t=>t==="current-token"?session:null,
 authAccountSheet_:()=>({getRange:(row,col)=>({row,col,setValues(vals){assert.equal(row,2);assert.equal(col,10);account.failures=vals[0][0];account.lockUntil=vals[0][1];}})}),
 authPbkdf2_:p=>"hash:"+p,AUTH_MAX_FAILURES:5,AUTH_LOCK_MINUTES:15,
 authSetPassword_:(range,p,mustChange)=>{assert.equal(range.row,2);assert.equal(mustChange,false);account.hash="hash:"+p;account.failures=0;account.lockUntil=0;writes++;},
 authSessionSheet_:()=>({getLastRow:()=>4,getRange:(r,c,n,w)=>({getValues:()=>rows,setValue(v){rows[r-2][c-1]=v;}})})
});
vm.runInContext(server,ctx);
const run=(token,oldPassword,newPassword,extra={})=>ctx.changePortalPassword_(session,{token,oldPassword,newPassword,...extra});
assert.equal(run("bad-token","oldpass","newpass").ok,false);
assert.equal(run("current-token","oldpass","oldpass").ok,false);
assert.equal(run("current-token","oldpass","short").ok,false);
assert.equal(run("current-token","wrong1","newpass").ok,false);
assert.equal(account.failures,1);assert.equal(writes,0);
for(let i=0;i<4;i++)assert.equal(run("current-token","wrong1","newpass").ok,false);
assert.ok(account.lockUntil>Date.now());assert.equal(run("current-token","oldpass","newpass").ok,false);
account.lockUntil=0;account.failures=0;
assert.equal(run("current-token","oldpass","newpass",{ptkId:"TK-01"}).ok,true);
assert.equal(writes,1);assert.equal(account.hash,"hash:newpass");assert.equal(rows[0][5],"");assert.ok(rows[1][5]);assert.equal(rows[2][5],"");
assert.equal(run("current-token","oldpass","another").ok,false);
assert.ok(releases>0);
const client=index.slice(index.indexOf("function profilePasswordAllowed_()"),index.indexOf("function clearProfilePasswordPanel_()"));
let auth={ptkId:"GR-01",active:true,mustChangePassword:false,role:"guru"},token="test-session";
const clientCtx=vm.createContext({window:{__portalAuthAccount:auth},sessionStorage:{getItem:()=>token}});
vm.runInContext(client,clientCtx);
for(const role of ["guru","tendik","kepala","wakakur"]){auth.role=role;assert.equal(clientCtx.profilePasswordAllowed_(),true);}
auth.mustChangePassword=true;assert.equal(clientCtx.profilePasswordAllowed_(),false);auth.mustChangePassword=false;token="";assert.equal(clientCtx.profilePasswordAllowed_(),false);
assert.ok(index.includes('action=auth_password_result&key='));
assert.ok(backend.includes('if(action==="auth_change_password"&&payload.bridgeRequestId)'));
console.log("PASS: password validation, session ownership, old password, rate limiting, current session retained, other sessions revoked, all four roles");
