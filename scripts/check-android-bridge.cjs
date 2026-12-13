const vm=require('node:vm'),fs=require('node:fs'), assert=require('node:assert/strict');
const timers=new Map(), listeners={}, docListeners={}, classSet=new Set();
const el={classList:{add:(x)=>classSet.add(x),contains:(x)=>classSet.has(x),toggle:(x,v)=>v?classSet.add(x):classSet.delete(x)},appendChild(){},style:{setProperty(){}}};
const ev=(map,k,f)=>((map[k]??=[]).push(f));
const doc={documentElement:el, head:el, body:el, createElement:()=>({}), getElementById:()=>null,
  addEventListener:(k,f)=>ev(docListeners,k,f), removeEventListener(){}, querySelectorAll:()=>[],querySelector:()=>null};
const window={addEventListener:(k,f)=>ev(listeners,k,f),removeEventListener(){},dispatchEvent(){}};
let count=0,timer=0;
const context={window, document:doc, navigator:{}, location:{search:"",origin:"https://vvvion.space"}, URL,
 MutationObserver:class{observe(){}},performance:{now:()=>0}, CustomEvent:class{},
 setTimeout(f,ms){timers.set(++timer,{f,ms});return timer;},clearTimeout(t){timers.delete(t);},
 setInterval(_f,ms){assert.notEqual(ms,500); return 1000;},clearInterval(){}};
const install=vm.runInNewContext(fs.readFileSync(require("node:path").join(__dirname,"../android/app/src/main/assets/app/vv-bridge.js"),"utf8"),context);
const native=new Proxy({}, {get:(_o,k)=>k==="shellChanged"?()=>count++:()=>""});
assert.equal(install(native),true);
assert.equal(install(native),true);
const gradle=fs.readFileSync(require("node:path").join(__dirname, "../android/app/build.gradle"), "utf8");
const version=gradle.match(/^\s*versionName\s+'([^']+)'\s*$/m);
assert.ok(version, "Android Gradle versionName was not found");
assert.equal(window.VvvionApp.version, version[1], "Bridge version must match Android versionName");
function flush(){for(const [id,task] of [...timers])if(task.ms===120){timers.delete(id);task.f()}}
flush();
assert.equal(count,1);
for(let i=0;i<8;i++)for(const l of listeners.popstate)l();
flush();
assert.equal(count,2);
doc.hidden=true;
for(const l of listeners.popstate)l();
flush();
assert.equal(count,2);
console.log("Bundled bridge factory, single install, coalesced SPA events and hidden-page suppression passed");

require("./check-android-typing.cjs");
require("node:child_process").execFileSync(process.execPath, ["--test", require("node:path").join(__dirname, "../tools/web-message-hold.test.mjs")], { stdio: "inherit" });
