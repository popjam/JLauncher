import {spawn,spawnSync} from 'node:child_process'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'
import {pathToFileURL} from 'node:url'
process.chdir(path.dirname(process.argv[1]))
fs.writeFileSync('data.js','const ICONS='+fs.readFileSync('icons.json')+';const HOLD='+fs.readFileSync('hold.json'))
const sel=process.argv.slice(2).map(Number)
const names=[...fs.readFileSync('pics.js','utf8').matchAll(/^\/\/@ (.*)$/gm)].map(m=>m[1].trim())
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
await view(1024,985,1.5)
const files=[]
for(let i=0;i<names.length;i++){
  const f=String(i+1).padStart(2,'0')+' '+names[i]+'.png';files.push(f)
  if(sel.length&&!sel.includes(i+1))continue
  await send('Page.navigate',{url:'about:blank'});await send('Page.navigate',{url:pathToFileURL(path.resolve('page.html')).href+'#'+i});await sleep(350)
  const e=await send('Runtime.evaluate',{expression:'document.title'});await shot('out/'+f);console.log(f,'::',e.result.result.value)
}
const want=sel.length?files.filter((_,i)=>sel.includes(i+1)):files
await view(1540,1490,1)
for(let k=0;k<want.length;k+=4){
  fs.writeFileSync('sheet.html','<body style="margin:0;background:#555;display:flex;flex-wrap:wrap;gap:4px">'+want.slice(k,k+4).map(f=>`<img src="out/${encodeURIComponent(f)}" width=766>`).join(''))
  await send('Page.navigate',{url:'about:blank'});await send('Page.navigate',{url:pathToFileURL(path.resolve('sheet.html')).href});await sleep(700);await shot(`sheet${k/4+1}.png`)
}
}finally{spawnSync('taskkill',['/PID',String(edge.pid),'/T','/F'],{stdio:'ignore'});await sleep(500);try{fs.rmSync(prof,{recursive:true,force:true})}catch{}}
process.exit(0)
