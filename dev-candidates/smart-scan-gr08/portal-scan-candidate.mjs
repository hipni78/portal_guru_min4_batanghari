// SMART SCAN GR-08 integration candidate. NOT loaded by the active portal.
// Build only with explicit, verified cross-origin configuration. No real credentials.
export function makeScanController({win, doc, getAccount, getToken, allowedContext, notify, config}) {
  const {portalOrigin, scanOrigin, signerOrigin, signerUrl} = config;
  const enabled = config.enabled === true;
  const uuid = x => typeof x === 'string' && /^[a-f0-9-]{36}$/.test(x);
  const signed = x => typeof x === 'string' && /^[A-Za-z0-9_-]{1,4096}\.[A-Za-z0-9_-]{342}$/.test(x);
  let frame=null, peer=null, nonce='', child=null, channel='', grantWait=null, ackWait=null, readyWait=null, timer=null, generation=0, busy=false, active=false, stopping=false;
  const permitted = () => enabled && allowedContext() && win.location.origin===portalOrigin && getAccount()?.ptkId==='GR-08' && getAccount()?.role==='wakakur' && !!getToken();
  const say = (s) => notify(s);
  const send = (w,m,origin) => w.postMessage(m,origin);
  function inFrame(source) {
    if(!frame||!source)return false;
    try { for(let i=0,s=source;i<8&&s&&s!==win;i++){if(s===frame.contentWindow)return true;if(s.parent===s)break;s=s.parent;} } catch {}
    return false;
  }
  function waitFor(kind, ms) {
    return new Promise((resolve,reject)=>{
      const p={resolve,reject,id:win.crypto.randomUUID(),timer:null};
      p.timer=win.setTimeout(()=>{if(kind==='grant'&&grantWait===p)grantWait=null;if(kind==='ack'&&ackWait===p)ackWait=null;if(kind==='ready'&&readyWait===p)readyWait=null;reject(Error('VERIFY_UNAVAILABLE'));},ms);
      if(kind==='grant')grantWait=p;else if(kind==='ack')ackWait=p;else readyWait=p;
    });
  }
  function settle(p,ok,value) {win.clearTimeout(p.timer);if(ok)p.resolve(value);else p.reject(Error(value||'VERIFY_UNAVAILABLE'));}
  function rejectPending() {
    for(const p of [grantWait,ackWait,readyWait])if(p)settle(p,false,'SESSION_ENDED');
    grantWait=ackWait=readyWait=null;
  }
  function hideChild() {
    // Close script-created child even if its channel never finished connecting.
    // Closing is NOT proof of gateway revocation.
    try{if(child&&!child.closed)child.close();}catch{}
  }
  function reset() {
    generation++;win.clearTimeout(timer);timer=null;active=busy=stopping=false;rejectPending();hideChild();
    if(frame)frame.remove();frame=peer=child=null;nonce=channel='';
  }
  function onMessage(e) {
    const m=e.data;if(!m||typeof m!=='object'||!permitted())return;
    if(e.origin===signerOrigin&&inFrame(e.source)){
      if(m.type==='SCAN_SIGNER_READY'&&(!peer||peer===e.source)){peer=e.source;send(peer,{type:'SCAN_CONNECT',nonce},signerOrigin);return;}
      if(e.source!==peer||m.nonce!==nonce)return;
      if(m.type==='SCAN_CONNECTED'&&readyWait){const p=readyWait;readyWait=null;settle(p,true);return;}
      if(m.type==='SCAN_GRANT_RESPONSE'&&grantWait&&m.id===grantWait.id){
        const p=grantWait;grantWait=null;settle(p,m.result?.ok===true&&signed(m.result?.grant),m.result?.ok===true?m.result.grant:(m.result?.code==='SESSION_DENIED'?'SESSION_DENIED':'VERIFY_UNAVAILABLE'));return;
      }
    }
    if(e.origin!==scanOrigin||!child||e.source!==child)return;
    if(m.type==='SCAN_HANDOFF_READY'&&uuid(m.channel)&&!channel){channel=m.channel;return;}
    if(m.type==='SCAN_HANDOFF_ACK'&&m.channel===channel&&ackWait&&m.id===ackWait.id){const p=ackWait;ackWait=null;settle(p,m.ok===true,m.ok===true?true:(m.code==='SESSION_DENIED'?'SESSION_DENIED':'VERIFY_UNAVAILABLE'));}
  }
  win.addEventListener('message',onMessage);
  async function connect() {
    if(peer&&!readyWait)return;
    nonce=win.crypto.randomUUID();
    const waiting=waitFor('ready',15000);
    frame=doc.createElement('iframe');frame.hidden=true;frame.title='Jembatan SMART SCAN GR-08';frame.src=signerUrl;doc.body.appendChild(frame);
    await waiting;
  }
  async function grant(action) {
    if(!permitted()||!peer||grantWait)throw Error('SESSION_DENIED');
    const wait=waitFor('grant',20000);
    send(peer,{type:'SCAN_GRANT_REQUEST',nonce,id:grantWait.id,action,token:getToken()},signerOrigin);
    return wait;
  }
  async function relay(action,g) {
    if(!child||child.closed||!channel||ackWait||!signed(g))throw Error('VERIFY_UNAVAILABLE');
    const wait=waitFor('ack',10000);
    send(child,{type:'SCAN_HANDOFF_GRANT',channel,id:ackWait.id,action,grant:g},scanOrigin);
    return wait;
  }
  async function awaitChild(epoch) {
    for(let i=0;i<100&&!channel;i++){if(generation!==epoch||!child||child.closed)throw Error('SESSION_ENDED');await new Promise(r=>win.setTimeout(r,250));}
    if(!channel)throw Error('VERIFY_UNAVAILABLE');
  }
  function schedule(epoch) {
    win.clearTimeout(timer);
    if(active&&!stopping)timer=win.setTimeout(async()=>{
      if(generation!==epoch||!active||stopping||!permitted()||!child||child.closed){reset();return;}
      busy=true;
      try{const g=await grant('renew');if(generation!==epoch||stopping||!permitted())return;await relay('renew',g);if(generation===epoch&&!stopping)schedule(epoch);}
      catch{if(generation===epoch&&!stopping){say('Izin SMART SCAN tidak dapat diperbarui; tab ditutup.');reset();}}
      finally{if(generation===epoch)busy=false;}
    },30000);
  }
  async function open() {
    if(!permitted()||busy||stopping)return false;
    if(active&&child&&!child.closed){child.focus();return true;}
    reset();const epoch=generation;busy=true;
    child=win.open(scanOrigin+'/portal-handoff','_blank');
    if(!child){busy=false;say('Izinkan tab baru untuk SMART SCAN.');return false;}
    say('Memeriksa izin GR-08...');
    try{await connect();await awaitChild(epoch);if(generation!==epoch||stopping||!permitted())throw Error('SESSION_ENDED');const g=await grant('launch');
      if(generation!==epoch||stopping||!permitted())throw Error('SESSION_ENDED');await relay('launch',g);
      if(generation!==epoch||stopping||!permitted())throw Error('SESSION_ENDED');active=true;say('SMART SCAN terbuka dengan sesi GR-08.');schedule(epoch);return true;
    }catch{if(generation===epoch&&!stopping){say('SMART SCAN belum memperoleh izin. Portal Guru tetap berjalan.');reset();}return false;}
    finally{if(generation===epoch)busy=false;}
  }
  async function logout() {
    if(!child&&!frame)return {attempted:false,confirmed:false};
    stopping=true;win.clearTimeout(timer);
    // Give any in-flight operation time to settle; do not issue overlapping grants.
    const epoch=generation;
    let confirmed=false;
    try{
      for(let i=0;i<40&&busy;i++)await new Promise(r=>win.setTimeout(r,100));
      if(generation===epoch&&!busy&&permitted()&&child&&!child.closed&&channel&&peer){
        const g=await grant('logout');await relay('logout',g);confirmed=true;
      }
    }catch{}finally{if(generation===epoch)reset();}
    if(!confirmed)say('SMART SCAN ditutup; pencabutan server belum terkonfirmasi. Izin tidak diperbarui.');
    return {attempted:true,confirmed};
  }
  return {permitted,open,reset,logout,dispose(){reset();win.removeEventListener('message',onMessage);}};
}

// Generates an index.html candidate only; never publishes it.
// Default remains OFF. Candidate requires explicit allowlisting in isolated signer
// and receiver, and verified cross-origin testing before enabling.
export function patchPortal(html, config={enabled:false,portalOrigin:'https://hipni78.github.io',scanOrigin:'',signerOrigin:'',signerUrl:''}) {
  if(config.enabled!==false)throw Error('Activation not allowed by this candidate generator');
  const one=(needle,replacement)=>{if(html.split(needle).length!==2)throw Error('Unexpected source anchor: '+needle);html=html.replace(needle,()=>replacement);};
  const button='            <button type="button" id="smartWebTte" class="rounded-xl bg-emerald-700 text-white px-4 py-3 font-bold">SMART TTE</button>';
  one(button,button+'\n            <button type="button" id="smartWebScan" hidden class="rounded-xl bg-emerald-700 text-white px-4 py-3 font-bold">SMART SCAN</button>');
  const anchor='        function smartReset_(){';
  const init='        var scanCandidate=('+makeScanController.toString()+')({win:window,doc:document,getAccount:function(){return window.__portalAuthAccount;},getToken:function(){return token;},allowedContext:smartWebContext_,notify:function(s){var el=smartEl_("smartWebStatus");if(el)el.textContent=s;},config:'+JSON.stringify(config).replace(/</g,'\\u003c')+'});\n        var scanCandidateBtn=smartEl_("smartWebScan");if(scanCandidateBtn)scanCandidateBtn.onclick=function(){scanCandidate.open();};\n';
  one(anchor,init+anchor+'\n          scanCandidate.reset();if(scanCandidateBtn)scanCandidateBtn.hidden=true;');
  const reveal='smartOrigin=res.origin;smartEnabled=true;var b=smartEl_("smartWebMenuBtn");if(b)b.style.display="flex";';
  one(reveal,reveal+'if(scanCandidateBtn)scanCandidateBtn.hidden=!scanCandidate.permitted();');
  const log='        window.portalSmartConfirmedLogout_=function(target,fallback){';
  const old='        function clearRememberedPortalSession_(){';
  // Keep original PDF/TTE logout flow intact. Await scan revocation first
  // only when it was opened; fail closed even if transport is unavailable.
  one(log,'        function originalSmartConfirmedLogout_(target,fallback){');
  one(old,'        window.portalSmartConfirmedLogout_=function(target,fallback){\n          if(!scanCandidate.permitted())return originalSmartConfirmedLogout_(target,fallback);\n          scanCandidate.logout().finally(function(){if(!originalSmartConfirmedLogout_(target,fallback))fallback();});return true;\n        };\n'+old);
  return html;
}

// Self-tests: node --test portal-scan-candidate.mjs
if (typeof process !== 'undefined' && process.argv[1] && import.meta.url === new URL('file://' + process.argv[1]).href) {
const {default:assert}=await import('node:assert/strict');
const {test}=await import('node:test');
const {randomUUID}=await import('node:crypto');
function harness({enabled=true,account={ptkId:'GR-08',role:'wakakur'},context=true,failLogout=false}={}){
 const portalOrigin='https://portal.example',scanOrigin='https://scan.example',signerOrigin='https://signer.example',signerUrl=signerOrigin+'/bridge';
 const messages=[],notices=[],listeners=new Set();let currentToken='test-token',closed=false,frameRemoved=false,openCount=0,channel=randomUUID(),renewCallback=null;let win,peer,child;
 const emit=(source,origin,data)=>{for(const f of listeners)f({source,origin,data});};
 const dispatch=(source,origin,data)=>queueMicrotask(()=>emit(source,origin,data));
 win={location:{origin:portalOrigin},crypto:{randomUUID},addEventListener:(t,f)=>listeners.add(f),removeEventListener:(t,f)=>listeners.delete(f),setTimeout:(f,ms)=>{if(ms===30000){renewCallback=f;return 0;}return setTimeout(f,ms===250?1:ms);},clearTimeout:(id)=>clearTimeout(id),open:(url)=>{openCount++;assert.equal(url,scanOrigin+'/portal-handoff');closed=false;queueMicrotask(()=>{emit(child,'https://wrong.example',{type:'SCAN_HANDOFF_READY',channel:randomUUID()});emit(child,scanOrigin,{type:'SCAN_HANDOFF_READY',channel});});return child;}};
 peer={parent:win,postMessage:(m,origin)=>{assert.equal(origin,signerOrigin);messages.push({m,origin});if(m.type==='SCAN_CONNECT')dispatch(peer,signerOrigin,{type:'SCAN_CONNECTED',nonce:m.nonce});if(m.type==='SCAN_GRANT_REQUEST'){assert.equal(m.token,currentToken);dispatch(peer,'https://wrong.example',{type:'SCAN_GRANT_RESPONSE',nonce:m.nonce,id:m.id,result:{ok:true,grant:'bad'}});dispatch(peer,signerOrigin,{type:'SCAN_GRANT_RESPONSE',nonce:m.nonce,id:m.id,result:{ok:true,grant:'abc.'+'a'.repeat(342)}});}}};
 child={get closed(){return closed},close(){closed=true},focus(){},postMessage(m,origin){assert.equal(origin,scanOrigin);assert.equal(m.channel,channel);assert.equal('token' in m,false);messages.push({m,origin});dispatch(child,scanOrigin,{type:'SCAN_HANDOFF_ACK',channel,id:m.id,ok:!(m.action==='logout'&&failLogout)});}};
 const doc={createElement:()=>({contentWindow:peer,remove(){frameRemoved=true}}),body:{appendChild(){dispatch(peer,signerOrigin,{type:'SCAN_SIGNER_READY'})}}};
 const ctrl=makeScanController({win,doc,getAccount:()=>account,getToken:()=>currentToken,allowedContext:()=>context,notify:s=>notices.push(s),config:{enabled,portalOrigin,scanOrigin,signerOrigin,signerUrl}});
 return {ctrl,messages,notices,emit,peer,child,get openCount(){return openCount},get closed(){return closed},get frameRemoved(){return frameRemoved},renew:()=>renewCallback?.(),clearToken:()=>{currentToken=''}};
}
test('disabled candidate is inert',async()=>{const h=harness({enabled:false});assert.equal(await h.ctrl.open(),false);assert.equal(h.openCount,0);h.ctrl.dispose();});
test('other roles rejected',async()=>{for(const account of [{ptkId:'GR-28',role:'guru'},{ptkId:'GR-08',role:'guru'},null]){const h=harness({account});assert.equal(await h.ctrl.open(),false);assert.equal(h.openCount,0);h.ctrl.dispose();}});
test('native or wrong context rejected',async()=>{const h=harness({context:false});assert.equal(await h.ctrl.open(),false);h.ctrl.dispose();});
test('launch, signed renewal, confirmed logout; token only to signer',async()=>{const h=harness();assert.equal(await h.ctrl.open(),true);await h.renew();assert.deepEqual(await h.ctrl.logout(),{attempted:true,confirmed:true});assert.equal(h.closed,true);assert.equal(h.frameRemoved,true);assert.deepEqual(h.messages.filter(x=>x.m.type==='SCAN_HANDOFF_GRANT').map(x=>x.m.action),['launch','renew','logout']);assert.ok(h.messages.filter(x=>'token'in x.m).every(x=>x.origin==='https://signer.example'));h.ctrl.dispose();});
test('failed revocation is not labelled confirmed',async()=>{const h=harness({failLogout:true});assert.equal(await h.ctrl.open(),true);assert.deepEqual(await h.ctrl.logout(),{attempted:true,confirmed:false});assert.equal(h.closed,true);assert.match(h.notices.at(-1),/belum terkonfirmasi/);h.ctrl.dispose();});
test('loss of parent token shuts down renewal',async()=>{const h=harness();await h.ctrl.open();h.clearToken();await h.renew();assert.equal(h.closed,true);assert.equal(h.messages.filter(x=>x.m.action==='renew').length,0);h.ctrl.dispose();});
test('generator cannot activate feature',()=>assert.throws(()=>patchPortal('',{enabled:true}),/Activation not allowed/));
test('generator fails on unexpected file',()=>assert.throws(()=>patchPortal('unknown'),/Unexpected source anchor/));

}
