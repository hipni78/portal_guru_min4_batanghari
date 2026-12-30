'use strict';
const fs=require('node:fs'),os=require('node:os'),path=require('node:path');
const {openPilot}=require('./server.cjs'),{DATE,at,ids,fixture,importFixture}=require('./fixture.cjs');
const {openStagingSource,openReadonlyAdapter}=require('./staging-source.cjs');
async function harness({signed=false}={}){
 const root=fs.mkdtempSync(path.join(os.tmpdir(),'min4-v3-ui-'));
 const db=path.join(root,'bell-pilot-only.sqlite'),file=path.join(root,'bell-snapshot-test.json');
 let time=at('06:30'),pilot,origin,source,adapter;
 const make=()=>openPilot({file:db,now:()=>time,uiHtml:fs.readFileSync(path.join(__dirname,'pilot.html'),'utf8')});
 pilot=make();origin=await pilot.start();
 if(signed){
  source=openStagingSource();await source.start();
  adapter=openReadonlyAdapter({origin:source.origin,...source.credentials(),now:()=>time});
 }
 const importData=(x)=>{
  if(signed){source.seed(x);return adapter.sync(pilot,DATE);}
  fs.writeFileSync(file,JSON.stringify(x));return importFixture(pilot,file,DATE,time);
 };
 await importData(fixture());
 const tokens=ids.map(id=>pilot.issueSession(id,at('23:59')));
 const call=async(route,token=tokens[0],method='GET',p)=>{const r=await fetch(origin+route,{method,headers:{Authorization:'Bearer '+token,...(p?{'Content-Type':'application/json'}:{})},...(p?{body:JSON.stringify(p)}:{})});return {status:r.status,data:await r.json()};};
 return {root,file,tokens,call,importData,source,sync:()=>adapter.sync(pilot,DATE),get origin(){return origin;},get pilot(){return pilot;},setTime:t=>time=t,
  restart:async()=>{await pilot.close();pilot=make();origin=await pilot.start();},
  close:async()=>{await pilot.close();if(source)await source.close();fs.rmSync(root,{recursive:true,force:true});}};
}
module.exports={harness};
