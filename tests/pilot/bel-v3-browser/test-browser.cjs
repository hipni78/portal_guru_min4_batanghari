'use strict';
const fs=require('node:fs'),path=require('node:path'),http=require('node:http'),assert=require('node:assert/strict');
const {chromium}=require('playwright');
const html=fs.readFileSync(path.join(__dirname,'Simulasi_Pengaturan_Bel_MIN4_V3.html'));
(async()=>{
  const server=http.createServer((req,res)=>{
    if(req.method==='GET'&&req.url==='/simulasi'){res.writeHead(200,{'content-type':'text/html; charset=utf-8','cache-control':'no-store','x-content-type-options':'nosniff'});res.end(html);}
    else if(req.method==='GET'&&req.url==='/favicon.ico'){res.writeHead(204);res.end();}
    else{res.writeHead(404);res.end();}
  });
  await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});
  const origin='http://127.0.0.1:'+server.address().port;
  let browser;
  try{
    const options={headless:true};
    if(process.env.CHROME_EXECUTABLE)options.executablePath=process.env.CHROME_EXECUTABLE;
    browser=await chromium.launch(options);
    console.log('REAL CHROMIUM VERSION '+browser.version());
    fs.mkdirSync(path.join(__dirname,'browser-proof'),{recursive:true});
    for(const width of [360,390,768,1280]){
      const page=await browser.newPage({viewport:{width,height:900},deviceScaleFactor:1});
      const errors=[],external=[],consoleErrors=[];
      page.on('pageerror',e=>errors.push(e.message));
      page.on('console',m=>{if(m.type()==='error')consoleErrors.push(m.text());});
      await page.route('**/*',r=>{
        if(new URL(r.request().url()).origin!==origin){external.push(r.request().url());return r.abort();}
        return r.continue();
      });
      try{
        const state=async(id,expected)=>assert.equal(await page.locator('#'+id).innerText(),String(expected),'viewport '+width+' field '+id);
        const time=async(value)=>page.locator('#time').selectOption(value);
        const check=async(id,value)=>page.locator('#'+id).setChecked(value);
        const apply=async()=>page.locator('#apply').click();
        const visibleRecipients=async()=>page.locator('#roster tr').count();
        const noOverflow=async()=>assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth),'horizontal page overflow at '+width+'px');
        await page.goto(origin+'/simulasi',{waitUntil:'load'});
        await state('sent',0); await state('quiet',5);await noOverflow();
        assert(await page.locator('#apply').isDisabled());
        await check('enabled',true);await state('sent',0);await apply();
        await state('sent',2);await state('quiet',3);
        assert.deepEqual(await page.locator('#roster tr .receive').count(),2);
        assert.deepEqual(await page.locator('#roster tr').count(),5);
        await noOverflow();
        await page.screenshot({path:path.join(__dirname,'browser-proof','transition-'+width+'.png'),fullPage:true});
        await time('09:00');await state('sent',5);
        await time('09:30');await state('sent',5);
        await time('12:40');await state('sent',5);
        await time('10:05');await state('sent',1);
        await check('notifySubjectChangeSameClass',true);await apply();await state('sent',2);
        await check('breakStart',false);await apply();await time('09:00');await state('sent',0);await time('09:30');await state('sent',5);
        await page.locator('#calendar').selectOption('non-kbm');await state('sent',0);
        await page.locator('#calendar').selectOption('kbm');await state('sent',5);
        await page.locator('#day').selectOption('Jumat');
        assert(!(await page.locator('#time option').allTextContents()).some(t=>t.includes('12:40')));
        await page.locator('#role').selectOption('guru');
        assert(await page.locator('#enabled').isDisabled());
        assert(await page.locator('#apply').isDisabled());
        assert.equal(await visibleRecipients(),1);
        await page.locator('#role').selectOption('wakakur');
        await page.locator('#reset').click();await state('sent',0);
        await noOverflow();
        assert.deepEqual(errors,[],'JS errors');assert.deepEqual(consoleErrors,[],'browser console errors');assert.deepEqual(external,[],'external requests');
        console.log('PASS REAL BROWSER '+width+'px: toggle/apply, targeted/general bells, subject option, break toggle, calendar, Friday, role isolation, reset, no page overflow, no external requests.');
      }finally{await page.close();}
    }
    console.log('PASS 4 REAL CHROMIUM VIEWPORTS — offline dummy UI over localhost; no Android runtime, server auth or portal deployment.');
  }finally{if(browser)await browser.close();await new Promise(r=>server.close(r));}
})().catch(e=>{console.error(e);process.exitCode=1;});
