import {spawn,spawnSync} from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import {pathToFileURL} from 'node:url'
process.chdir(path.dirname(process.argv[1]))
fs.writeFileSync('data.js','const ICONS='+fs.readFileSync('icons.json')+';const HOLD='+fs.readFileSync('hold.json'))
const set=process.argv[2],sel=process.argv.slice(3)
const EDGE=['C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe','C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe'].find(p=>fs.existsSync(p))
const prof=fs.mkdtempSync(path.join(os.tmpdir(),'cl-'))
const edge=spawn(EDGE,['--headless=new','--disable-gpu','--no-first-run','--remote-debugging-port=0','--user-data-dir='+prof,'about:blank'],{stdio:'ignore'})
const sleep=ms=>new Promise(r=>setTimeout(r,ms))
let port
for(let i=0;i<100&&!port;i++){try{port=fs.readFileSync(path.join(prof,'DevToolsActivePort'),'utf8').split('\n')[0]}catch{await sleep(100)}}
try{
const t=(await(await fetch(`http://127.0.0.1:${port}/json`)).json()).find(t=>t.type=='page')
const ws=new WebSocket(t.webSocketDebuggerUrl);await new Promise(r=>ws.addEventListener('open',r))
let id=0;const P=new Map();ws.addEventListener('message',e=>{const m=JSON.parse(e.data);P.get(m.id)?.(m)})
const send=(method,params={})=>new Promise(r=>{const i=++id;P.set(i,r);ws.send(JSON.stringify({id:i,method,params}))})
const view=(w,h,d)=>send('Emulation.setDeviceMetricsOverride',{width:w,height:h,deviceScaleFactor:d,mobile:false})
const shot=async f=>fs.writeFileSync(f,Buffer.from((await send('Page.captureScreenshot',{format:'png'})).result.data,'base64'))
fs.mkdirSync('out',{recursive:true})
await view(320,570,1.5)
const url=pathToFileURL(path.resolve('qpage.html')).href+'#'+set
const go=async u=>{await send('Page.navigate',{url:'about:blank'});await send('Page.navigate',{url:u});for(let i=0;i<60;i++){await sleep(50);const v=(await send('Runtime.evaluate',{expression:'document.title'})).result.result.value;if(v)return v}return 'TIMEOUT'}
const all=(await go(url)).split(',')
fs.mkdirSync('q/'+set,{recursive:true})
for(const id of all){if(sel.length&&!sel.some(s=>id.startsWith(s)))continue
const v=await go(url+'/'+id);await sleep(40);await shot(`q/${set}/${id}.png`);if(v.trim()!='ok')console.log(id,'::',v)}
}finally{spawnSync('taskkill',['/PID',String(edge.pid),'/T','/F'],{stdio:'ignore'});await sleep(500);try{fs.rmSync(prof,{recursive:true,force:true})}catch{}}
process.exit(0)
