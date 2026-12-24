const C={teal:'#7FD1C2',sky:'#4FC3F7',blue:'#64B5F6',lav:'#B388FF',per:'#8FB3FF',ind:'#7986CB',mag:'#E05FA8',coral:'#FF8A65',amber:'#F59E0B',good:'#81C784',red:'#EF5350',yel:'#FFD54F',ora:'#FFB74D',mas:'#A9CDEB',olive:'#A9BC5C',grey:'#9a9a9a',white:'#ffffff',pink:'#F06292',brown:'#BC8F6F',usage:'#4DD0E1'}
const MOOD=['#EF5350','#FFB74D','#FFD54F','#AED581','#66BB6A']
const F=n=>'FolderIcons.'+n,S=n=>'StatIcons.'+n,T=n=>'T3Folders.'+n,G=n=>'SettingsIcons.'+n,L=n=>'ListIcons.'+n,D=n=>'DayIcons.'+n
const ADD='ListPageRows.ADD_ICON',PAL='TamaToolIcons.PALETTE',IMG='T3Compose.IMAGE'
const missing=new Set()
let cur=C.sky
function grid(rows,color,size){const w=rows[0].length,h=rows.length,m=Math.max(w,h);let r='';rows.forEach((l,y)=>[...l].forEach((c,x)=>{if(c!='.')r+=`<rect x="${x+(m-w)/2}" y="${y+(m-h)/2}" width="1.03" height="1.03"/>`}));return `<svg class="ic" width="${size}" height="${size}" viewBox="0 0 ${m} ${m}" fill="${color}" shape-rendering="crispEdges">${r}</svg>`}
function icon(n,color,size=22){if(n.startsWith('face'))return face(+n[4],size,color==='auto'?null:color);if(!ICONS[n]){missing.add(n);n='StatIcons.DIAMOND'}return grid(ICONS[n],color,size)}
const MOUTH=[{10:[6,7,8,9],11:[5,10]},{10:[7,8,9],11:[5,6]},{11:[5,6,7,8,9,10]},{10:[5,10],11:[6,7,8,9]},{9:[4,11],10:[5,10],11:[6,7,8,9]}]
function face(m,size=22,color){const g=ICONS['PixelFaceView.OUTLINE'].map(l=>[...l]);for(const y in MOUTH[m])MOUTH[m][y].forEach(x=>g[y][x]='X');return grid(g.map(l=>l.join('')),color||MOOD[m],size)}
function vec(n,color='#fff',size=22){const v=HOLD[n];if(!v){missing.add('hold '+n);return ''}return `<svg width="${size}" height="${size}" viewBox="0 0 ${v[0]} ${v[0]}">${v[1].map(([d,s])=>s?`<path d="${d}" fill="none" stroke="${color}" stroke-width="${s}" stroke-linecap="round" stroke-linejoin="round"/>`:`<path d="${d}" fill="${color}"/>`).join('')}</svg>`}
const tap='<i class="tap"></i>',holdm='<i class="tap hold"></i>'
function row(ic,name,val='',o={}){const col=o.c||cur;return `<div class="row ${o.cls||''}" style="${o.lvl?`padding-left:${24+o.lvl*20}px;`:''}${o.dim?'opacity:.4;':''}">${o.lvl?`<b class="lv" style="left:${14+o.lvl*20}px"></b>`:''}${o.noic?'':ic?icon(ic,col,o.lvl?18:22):'<span class="ic"></span>'}<div class="nm" style="${o.danger?'color:#EF5350;':''}${o.add?'opacity:.6;':''}">${name}</div>${o.ctl||''}${val!==''?`<div class="vl" style="${o.vc?`color:${o.vc};opacity:1`:''}">${val}</div>`:''}${o.bar!=null?`<u class="bar" style="width:${o.bar*2.32}px;background:${o.bc||col}"></u>`:''}${o.tap?`<i class="tap" ${o.at?`style="right:${o.at}px"`:''}></i>`:''}${o.hold?holdm:''}</div>`}
const r=(...a)=>()=>row(...a)
const sw=on=>`<span class="sw ${on?'on':''}"><i></i></span>`
const label=t=>`<div class="lab">${t}</div>`
const text=(t,o={})=>`<div class="txt" style="${o.s||''}">${t}</div>`
const period=(t,l=1,rr=0,o={})=>`<div class="per"><span style="opacity:${l?1:.25}">‹</span><em>${t}${o.tap?tap:''}</em><span style="opacity:${rr?1:.25}">›</span></div>`
function axes(H,top){let s='';[0,.5,1].forEach(f=>s+=`<line x1="0" x2="272" y1="${12+(H-12)*f}" y2="${12+(H-12)*f}" stroke="#fff" stroke-opacity=".13"/>`);if(top)s+=`<text x="0" y="8" class="ax" style="text-anchor:start">${top}</text>`;return s}
function bars(v,labs,o={}){const W=272,H=o.h||150,n=v.length,cw=W/n,sum=x=>Array.isArray(x)?x.reduce((a,b)=>a+b):x,mx=o.max||Math.max(...v.map(sum)),cols=o.cols||[cur];let s=axes(H,o.top)
v.forEach((x,i)=>{let y=H;const g=Math.min(6,cw*.14);(Array.isArray(x)?x:[x]).forEach((p,k)=>{const h=Math.max(p/mx*(H-12),p?2:1);y-=h;s+=`<rect x="${i*cw+g}" y="${y}" width="${cw-2*g}" height="${h}" fill="${cols[k]}" rx="1.5" opacity="${o.sel!=null&&o.sel!=i?.35:1}"/>`});if(labs[i])s+=`<text x="${i*cw+cw/2}" y="${H+16}" class="ax" ${o.sel==i?'style="fill:#fff"':''}>${labs[i]}</text>`})
return `<div class="ch" style="height:${H+28}px"><svg width="${W}" height="${H+22}">${s}</svg>${o.sel!=null?`<i class="tap" style="left:${24+(o.sel+.5)*cw}px;right:auto;top:${H*.7}px;margin-left:-17px"></i>`:''}</div>`}
function line(v,labs,o={}){const W=272,H=o.h||140;let s=axes(H,o.top)+`<polyline fill="none" stroke="${cur}" stroke-width="2.5" stroke-linejoin="round" points="${v.map((y,i)=>`${i*W/(v.length-1)},${H-y/o.max*(H-12)}`).join(' ')}"/>`;labs.forEach(([p,t])=>s+=`<text x="${p*W}" y="${H+16}" class="ax" style="text-anchor:${p<.05?'start':p>.95?'end':'middle'}">${t}</text>`)
return `<div class="ch" style="height:${H+28}px"><svg width="${W}" height="${H+22}">${s}</svg></div>`}
function cal(cells){let h='<div class="cal">'+[...'MTWTFSS'].map(x=>`<span class="ax2">${x}</span>`).join('')+'<span></span>';cells.forEach((c,i)=>h+=`<span>${c}<small>${i+1}</small></span>`);return h+'</div>'}
function mascot(n,col){const o=ICONS['PixelFaceView.OUTLINE'],m=ICONS['Mascot.'+n];if(!m)missing.add('Mascot.'+n);return grid(o.map((l,y)=>[...l].map((c,x)=>m&&m[y]&&m[y][x]&&m[y][x]!='.'?'X':(y>4&&y<13&&x>2&&x<13?'.':c)).join('')),col,44)}
const sheet=(m,col,title,body)=>`<div class="scrim"></div><div class="sheet"><div class="mas">${mascot(m,col)}</div><h3>${title}</h3>${body}</div>`
const btns=(...b)=>`<div class="bts">${b.map(([t,c])=>`<span style="${c?`color:${c}`:''}">${t}</span>`).join('')}</div>`
const opt=t=>`<div class="opt">${t}</div>`
const band=items=>`<div class="band">${items.map(([i,t])=>`<span>${vec(i)}<small>${t}</small></span>`).join('')}</div>`
const kb=()=>`<div class="kb">${['qwertyuiop','asdfghjkl','zxcvbnm'].map(q=>`<div>${[...q].map(k=>`<b>${k}</b>`).join('')}</div>`).join('')}<div><b style="flex:1.5">123</b><b style="flex:5">&nbsp;</b><b style="flex:1.5">↵</b></div></div>`
const pad=()=>`<div class="kb">${['123','456','789',' 0⌫'].map(q=>`<div>${[...q].map(k=>`<b style="flex:1">${k}</b>`).join('')}</div>`).join('')}</div>`
const compose=ph=>`<div class="cmp"><div class="bx">${ph}</div><span class="cir">${grid(ICONS['StatIcons.MIC'],C.amber,18)}</span><span class="cir" style="background:#d9433b">${grid(ICONS['ComposeBar.ARROW'],'#fff',16)}</span></div>`
const field=(ic,v,unit)=>()=>`<div class="row">${icon(ic,cur)}<div class="ed" style="border-color:${cur}">${v}</div>${unit?`<div class="vl">${unit}</div>`:''}</div>`
const two=(a,b,w=1)=>({ctl:`<div class="vl" style="width:56px;text-align:right;opacity:1">${a}</div><div class="vl" style="width:62px;text-align:right">${b}</div>`})
const devs=d=>({noic:1,ctl:`<div class="dv">${['Phone','Mac','TV'].map((x,i)=>`<b class="${d[i]?'on':''}">${x}</b>`).join('')}</div>`})
function phone(cap,o,...body){cur=o.c||C.sky;const b=body.flat().map(f=>typeof f=='function'?f():f).join('');return {cap,html:`<div class="ph">${o.nohead?'':`<div class="hd">${icon(o.i,cur,24)}<h2>${o.t}</h2>${o.a?`<span style="color:${cur}">${o.a}</span>`:''}</div>`}${b}</div>`}}
