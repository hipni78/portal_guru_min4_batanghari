'use strict';
const {chromium}=require('playwright'),assert=require('node:assert/strict'),fs=require('node:fs');
const {harness}=require('./harness.cjs'),{fixture,at}=require('./fixture.cjs');
(async()=>{
 const browser=await chromium.launch({headless:true,...(process.env.CHROME_EXECUTABLE?{executablePath:process.env.CHROME_EXECUTABLE}:{}),args:['--no-sandbox']});
 fs.mkdirSync('browser-proof',{recursive:true});
 console.log('Chromium '+browser.version());
 try{
 for(const width of [360,390,768,1280]){
  const x=await harness({signed:true});const context=await browser.newContext({viewport:{width,height:900}});
  const errors=[],external=[];
  const poll=async(fn,msg)=>{for(let i=0;i<200;i++){if(await fn())return;await new Promise(r=>setTimeout(r,50));}throw Error('Browser timed out: '+msg);};
  await context.route('**/*',r=>{if(new URL(r.request().url()).origin!==x.origin){external.push(r.request().url());return r.abort();}return r.continue();});
  const open=async(token)=>{const page=await context.newPage();page.on('pageerror',e=>errors.push(e.message));page.on('console',m=>{if(m.type()==='error'&&m.text().includes('Content Security Policy'))errors.push(m.text());});
   await page.goto(x.origin+'/pilot#session='+token);await poll(async()=>!(await page.locator('#reload').isDisabled()),'initial session');return page;};
  const value=async(p,id,wanted)=>{await poll(async()=>await p.locator('#'+id).textContent()===wanted,id+' expected '+wanted);};
  const stable=async(p)=>poll(async()=>!(await p.locator('#reload').isDisabled()),'server busy');
  const useTime=async(p,t,n)=>{await p.locator('#time').selectOption(t);await value(p,'sent',String(n));await stable(p);};
  try{
   const a=await open(x.tokens[0]),b=await open(x.pilot.issueSession('TEST-WAKA',at('23:59')));
   await value(a,'sent','0');assert(await a.locator('#apply').isDisabled());assert(!a.url().includes('#'));
   await a.locator('#enabled').check();assert.equal((await x.call('/v3/config')).data.settings.enabled,false);
   await a.locator('#apply').click();await value(a,'sent','2');await stable(a);
   assert.deepEqual(await a.locator('#roster tr').filter({hasText:'Calon penerima'}).locator('td:first-child').allTextContents(),['Guru A','Guru B']);
   for(const t of ['09:00','09:30','11:50','12:40'])await useTime(a,t,6);
   await a.locator('#breakStart').uncheck();await a.locator('#apply').click();await value(a,'status','Pengaturan uji tersimpan • revisi server 3');await stable(a);
   await useTime(a,'09:00',0);await useTime(a,'09:30',6);await useTime(a,'08:25',2);
   const revision=(await x.call('/v3/me')).data.snapshotRevision;
   for(let i=0;i<3;i++)assert.equal((await x.sync()).status,'UNCHANGED');
   assert.equal((await x.call('/v3/me')).data.snapshotRevision,revision);
   await a.locator('#reload').click();await value(a,'sent','2');await stable(a);
   await b.locator('#breakEnd').uncheck();await b.locator('#apply').click();await value(b,'sent','—');await stable(b);
   assert(await b.locator('#apply').isDisabled());assert.equal((await x.call('/v3/config')).data.settings.breakEnd,true);
   await b.locator('#reload').click();await value(b,'sent','2');await stable(b);
   const g=await open(x.tokens[1]);await value(g,'sent','1');assert(await g.locator('#apply').isDisabled());assert(await g.locator('#settingFields').isHidden());assert.deepEqual(await g.locator('#roster tr td:first-child').allTextContents(),['Guru A']);
   assert.equal((await x.call('/v3/config',x.tokens[1])).status,403);
   for(const page of [a,g])assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth),'horizontal overflow');
   await a.screenshot({path:'browser-proof/wakakur-'+width+'.png',fullPage:true});
   if(width===390)await g.screenshot({path:'browser-proof/guru-390.png',fullPage:true});
   x.source.mode('UNAVAILABLE');await assert.rejects(x.sync());await a.locator('#reload').click();await value(a,'sent','0');await value(a,'mode','Jadwal tidak valid');await stable(a);
   x.source.mode('NORMAL');assert.equal((await x.sync()).status,'RESTORED');await a.locator('#reload').click();await value(a,'sent','2');await stable(a);
   await x.importData(fixture({revision:'2',kbmActive:false}));await a.locator('#reload').click();await value(a,'sent','0');await value(a,'mode','Non-KBM');await stable(a);
   await a.locator('#logout').click();await value(a,'who','Sesi uji tidak aktif');assert(await a.locator('#apply').isDisabled());
   assert.equal((await x.call('/v3/config')).status,401);
   assert.deepEqual(errors,[]);assert.deepEqual(external,[]);
   assert.equal(x.pilot.countClaims(),0);
   console.log('PASS '+width+'px real Chromium + HTTP + SQLite: signed source, identical sync, outage/recovery, saved config, recipient targeting, role, holiday, logout, no external browser requests/audio, no overflow');
  }finally{await context.close();await x.close();}
 }
 }finally{await browser.close();}
 console.log('TOTAL 4/4 Chromium viewports integrated fixture pass; no production, no device audio');
})().catch(e=>{console.error(e);process.exitCode=1;});
