"use strict";
const {test}=require("node:test"),assert=require("node:assert/strict"),http=require("node:http"),fs=require("node:fs/promises"),os=require("node:os"),path=require("node:path");
const {createSmartBellHandler}=require("./menu-server.cjs"),{createFileStore}=require("./menu-store.cjs"),{CODE_BLOB,project}=require("./snapshot.cjs");
const now=Date.parse("2027-01-04T07:00:00+07:00");
const session={account:{ptkId:"GR-08",role:"wakakur",active:true,mustChange:false},expiresAt:new Date(now+3600000).toISOString(),binding:"INDEPENDENT_TEST_SESSION_BINDING"};
const snapshot=project({state:{jadwalRevision:"TEST",settings:{kaldikStatus:"KBM_AKTIF"},guruList:[{id:"GR-08",nama:"Admin"}],tendikList:[{id:"TK-01",nama:"Test",rangkapMengajar:true}],jadwalList:[{id:"J1",hari:"Senin",kelas:"1A",mapel:"Fiqih",pengampuId:"TK-01",jamKeMulai:1,jtm:1,jamStr:"07:50 - 08:25"}]},accountMetadata:[{ptkId:"GR-08",role:"wakakur",active:true},{ptkId:"TK-01",role:"tendik",active:true}],capturedAt:now,confirmedCoverage:{from:"2027-01-04",to:"2027-01-04"},sourceCodeBlob:CODE_BLOB,getMaxJamForDay:()=>2,computeJamStrByDay:()=>"07:50 - 08:25"});
test("real HTTP candidate requires auth, enforces revision and CSRF, persists settings and can stop offline",async t=>{
  const dir=await fs.mkdtemp(path.join(os.tmpdir(),"min4-menu-")),file=path.join(dir,"pilot.json");t.after(()=>fs.rm(dir,{recursive:true,force:true}));
  let handler,available=true;
  const server=http.createServer((req,res)=>handler(req,res));await new Promise(r=>server.listen(0,"127.0.0.1",r));t.after(()=>new Promise(r=>server.close(r)));
  const origin="http://127.0.0.1:"+server.address().port,root=origin+"/smart-bell/",store=createFileStore(file);
  // Explicit test-only adapter. Nothing in the actual module trusts HTTP test headers.
  handler=createSmartBellHandler({resolveSession:async req=>req.headers["x-test-auth"]==="waka"?session:req.headers["x-test-auth"]==="guru"?{...session,account:{...session.account,role:"guru"}}:null,readSnapshot:async()=>available?snapshot:null,store,origin,clock:()=>now});
  const get=(url="api/status",auth="waka")=>fetch(root+url,{headers:{"x-test-auth":auth}});
  assert.equal((await get("","none")).status,401);assert.equal((await get("api/status","guru")).status,401);
  const html=await get("");assert.equal(html.status,200);assert((await html.text()).includes("Nonaktifkan seluruh bel"));assert((await get("menu.js")).ok);assert((await get("menu.css")).ok);
  let s=await (await get()).json();assert.equal(s.state.enabled,false);assert.equal(s.source.summary.blocks,1);assert.equal(s.accounts[1].role,"tendik");assert(s.accounts[1].rangkapMengajar);assert.equal(s.dispatchEnabled,false);
  const post=(endpoint,patch,opts={})=>fetch(root+"api/"+endpoint,{method:"POST",headers:{"x-test-auth":"waka","Content-Type":"application/json","Origin":opts.origin||origin,"X-Smart-Bell-CSRF":opts.token??s.csrf},body:JSON.stringify({expectedVersion:s.state.version,expectedSnapshotRevision:s.source?.revision,...patch})});
  const enable={patch:{global:{enabled:true}}};
  assert.equal((await post("policy",enable,{origin:"https://elsewhere.example"})).status,403);
  assert.equal((await post("policy",enable,{token:"fake"})).status,403);
  assert.equal((await post("policy",{...enable,expectedSnapshotRevision:"stale"})).status,409);
  assert.equal((await post("policy",enable)).status,200);
  assert.equal((await post("policy",enable)).status,409); // stale policy version
  s=await (await get()).json();assert(s.state.enabled);
  assert.equal((await post("policy",{patch:{account:{audience:{kind:"selected",ids:["TK-01"]},settings:{transition:false}}}})).status,200);
  const independentlyReopened=await createFileStore(file).read();assert.equal(independentlyReopened.version,2);assert.equal(independentlyReopened.perAccount["TK-01"].transition,false);assert.equal((await fs.stat(file)).mode&0o777,0o600);
  s=await (await get()).json();
  const preview=await post("preview",{request:{audience:{kind:"all"},tone:"KHUSUS",title:"Uji",message:"Uji"}});
  assert.equal(preview.status,200);assert.equal((await preview.json()).dispatchEnabled,false);
  assert.equal((await post("send",{})).status,404);
  available=false;s=await (await get()).json();assert.equal(s.source,null);
  assert.equal((await post("policy",{patch:{global:{general:false}}})).status,409);
  assert.equal((await post("policy",{patch:{global:{enabled:false}}})).status,200);
  const stopped=await createFileStore(file).read();assert.equal(stopped.enabled,false);assert.equal(stopped.perAccount["TK-01"].transition,false);
  assert.equal((await post("policy",{patch:{global:{enabled:true}}})).status,409);
});
test("filesystem store rejects concurrent revision changes without losing settings",async t=>{
 const dir=await fs.mkdtemp(path.join(os.tmpdir(),"min4-menu-lock-"));t.after(()=>fs.rm(dir,{recursive:true,force:true}));const store=createFileStore(path.join(dir,"state.json"));
 const results=await Promise.allSettled([store.transact(0,s=>({...s,version:1,enabled:true})),store.transact(0,s=>({...s,version:1,general:false}))]);
 assert.equal(results.filter(r=>r.status==="fulfilled").length,1);assert.equal((await store.read()).version,1);
});
