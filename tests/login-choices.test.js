// Run: node tests/login-choices.test.js
const assert=require("node:assert/strict");
const fs=require("node:fs"),vm=require("node:vm"),path=require("node:path");
const backend=fs.readFileSync(path.join(__dirname,"../backend/Code.gs"),"utf8");
const auth=fs.readFileSync(path.join(__dirname,"../backend/Auth.html"),"utf8");
const backendCode=backend.slice(backend.indexOf("function buildPortalLoginChoices_(st)"),backend.indexOf("function authAccountSheet_()"));
const roster={
  guruList:[{id:"GR-03",nama:"Dahlia",nip:"private",email:"private",password:"private"},{id:"GR-08",nama:"Hipni"},{id:"KM-01",nama:"Ramlina"},{id:"GR-05",nama:"Elia"},{id:"SIS-001",nama:"Siswa"},{id:"GR-06",nama:"Duplikat 1"}],
  tendikList:[{id:"TK-01",nama:"Tendik"},{id:"gr-06",nama:"Duplikat 2"}]
};
const backendCtx=vm.createContext({readFullPortalState_:()=>roster});
vm.runInContext(backendCode,backendCtx);
const choices=JSON.parse(JSON.stringify(backendCtx.portalLoginChoices_()));
assert.equal(choices.ok,true);
assert.deepEqual(choices.choices.map(x=>x.ptkId),["KM-01","GR-08","GR-03","GR-05","TK-01"]);
assert.deepEqual(Object.keys(choices.choices[0]).sort(),["name","ptkId","role"]);
assert.equal(choices.choices[0].role,"kepala");
assert.equal(choices.choices[1].role,"wakakur");
assert.equal(choices.choices[4].role,"tendik");
assert.equal(choices.choices.some(x=>x.nip||x.email||x.password),false);
backendCtx.readFullPortalState_=()=>{throw Error("internal detail");};
assert.equal(backendCtx.portalLoginChoices_().ok,false);
assert.equal(backendCtx.portalLoginChoices_().error.includes("internal detail"),false);
const elements={};
function el(id){
  if(!elements[id]){
    const data={value:"",options:[],disabled:false,handlers:{},classList:{add(){},toggle(){}},appendChild(o){this.options.push(o);},focus(){this.focused=true;},addEventListener(name,fn){this.handlers[name]=fn;}};
    Object.defineProperty(data,"textContent",{set(v){this.text=v;if(v==="")this.options=[];},get(){return this.text||"";}});
    elements[id]=data;
  }return elements[id];
}
const client=auth.slice(auth.indexOf("  // Pilihan akun hanya mengisi ID"),auth.indexOf("  function message(id,text,ok)"));
const ctx=vm.createContext({el,document:{createElement:()=>({})},busy:false});
vm.runInContext(client,ctx);
ctx.showQuickAccounts_(choices);
assert.equal(el("quickAccount").options.length,6);
assert.equal(el("quickAccount").options[1].textContent,"[KM-01] Ramlina — Kepala Madrasah");
assert.equal(el("quickAccount").disabled,false);
el("loginId").value="GR-03";ctx.syncQuickAccount_();
assert.equal(el("quickAccount").value,"GR-03");
el("loginPassword").value="test-password";
el("quickAccount").value="GR-08";
el("quickAccount").handlers.change.call(el("quickAccount"));
assert.equal(el("loginId").value,"GR-08");
assert.equal(el("loginPassword").value,"");
assert.equal(el("loginPassword").focused,true);
el("loginId").value="custom-username";ctx.syncQuickAccount_();
assert.equal(el("quickAccount").value,"");
ctx.showQuickAccounts_(null);
assert.equal(el("quickAccount").disabled,true);
assert.equal(el("loginId").value,"custom-username");
console.log("PASS: roster, limited data, sorting, duplicates, autofill, manual login fallback");
