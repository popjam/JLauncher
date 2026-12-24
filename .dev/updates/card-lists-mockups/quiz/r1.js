const U=C.usage,H={i:S('SCREEN'),t:'Screen time',c:U}
const D7=[3.4,2.9,4.4,3.3,5.1,3.7,3.2]
const LIST=[[S('SUNRISE'),'Today','3h 12m',D7],[F('CHART'),'Last 14 days','3h 40m',days14],[S('PHONE'),'Devices','Phone 62%',[62,26,12]],[G('APPS'),'Apps','Videos 41m',[41,26,20,9,8]],[S('UNLOCK'),'Pickups','64',[70,58,81,60,75,66,64]],[F('CLOCK'),'Timeline','9 am – 11 pm',[1,3,2,5,4,7,8,3]],[F('PROGRESS'),'Trends','12m less',[5,5.4,4.8,4.9,4.1,4]],[F('HISTORY'),'All time','3h 51m',[4,4.2,3.6,4.8,4.1,3.7]],[G('LISTS'),'By weekday','Sunday',[3,3,3,4,4,5,6]]]
const rows=(n=9,o={})=>LIST.slice(0,n).map(x=>r(x[0],x[1],x[2],o))
add('row-number',H,rows())
add('row-chart',H,LIST.map((x,i)=>()=>row(x[0],x[1],x[2],{ctl:spark(x[3],{line:i==6||i==7,w:i==5||i==7||i==1?40:50})})))
add('row-change',H,[['3h 12m','▼ 28m'],['3h 40m','▲ 4m'],['Phone 62%','▲ 3%'],['Videos 41m','▲ 9m'],['64','▼ 7'],['9 am – 11 pm',''],['4h 6m','▼ 12m'],['3h 51m',''],['Sunday','']].map(([v,d],i)=>()=>row(LIST[i][0],LIST[i][1],'',{ctl:`<div style="text-align:right"><div style="font-size:15px;opacity:.75;line-height:19px">${v}</div>${d?`<div style="font-size:12.5px;line-height:15px;color:${d[0]=='▼'?C.good:C.ora}">${d}</div>`:''}</div>`})))
add('row-sentence',H,[['28m less than usual','3h 12m'],['Most on Fri 18 December','3h 40m'],['Mac 26%, TV 12%','Phone'],['Messages 26m, Browser 20m','Videos'],['Every 14 minutes','64'],['Longest gap 1 to 3 pm','9 – 11'],['Going down since October','12m less'],['Since March','3h 51m']].map(([s,v],i)=>row2(LIST[i][0],LIST[i][1],s,v,{h:58})))
add('row-big',H,LIST.slice(0,8).map(x=>()=>`<div class="row" style="height:58px"><div class="two"><b style="font-size:25px;line-height:29px;color:#fff">${x[2]}</b><small style="font-size:14px">${x[1]}</small></div>${spark(x[3],{w:64,h:26,last:1})}</div>`))
add('row-bar',H,[64,73,62,41,70,58,61,77,90].map((b,i)=>()=>row(LIST[i][0],LIST[i][1],LIST[i][2],{bar:b,bc:U})))
const L12=[...LIST,[S('SLEEP'),'Late nights','2'],[S('SUN'),'Usual hours','8 pm'],[F('CARDS'),'How often','3–4h'],[S('MOOD'),'Mood vs screen','3.4'],[F('CALENDAR'),'Days','24']]
const dens=(c,n)=>wrap(c,L12.slice(0,n).map(x=>r(x[0],x[1],x[2])))
add('size-today',H,dens('',9));add('size-closer',H,dens('dn45',10));add('size-small',H,dens('dn38',12));add('size-large',H,dens('dn64',7))
const own=[C.ora,U,C.blue,C.lav,C.red,C.yel,C.good,C.pink,C.per]
add('icon-page',H,rows());add('icon-own',H,LIST.map((x,i)=>r(x[0],x[1],x[2],{c:own[i]})))
add('icon-white',H,rows(9,{c:'#e8e8e8'}));add('icon-none',H,LIST.map(x=>()=>row('',x[1],x[2],{noic:1})))
add('icon-dot',H,LIST.map((x,i)=>()=>row('',x[1],x[2],{noic:1,ctl:''}).replace('<div class="nm"',`<span style="width:4px;height:26px;border-radius:2px;background:${own[i]}"></span><div class="nm"`)))
const X=i=>r(LIST[i][0],LIST[i][1],LIST[i][2])
add('group-one',H,rows())
add('group-time',H,label('Today'),X(0),X(4),X(5),label('Lately'),X(1),X(2),X(3),label('Always'),X(7),X(8))
add('group-kind',H,label('Numbers'),X(0),X(4),label('Charts'),X(1),X(5),X(6),X(8),label('Lists'),X(3),r(D('CALENDAR'),'Days','24'))
add('group-folder',H,X(0),X(3),X(2),r(F('FOLDER')in ICONS?F('FOLDER'):F('CARDS'),'Charts','5'),r(F('HISTORY'),'History','3'),r(F('SLIDERS'),'Compared with','4'))
add('group-more',H,X(0),X(3),X(1),X(4),r(ADD,'More','5',{add:1}))
const today=(...b)=>b
add('head-plain',H,rows())
add('head-band',{nohead:1,c:U},bandh('Screen time',S('SCREEN'),U),rows(8))
add('head-number',{...H,a:'3h 12m'},rows(9).slice(1),r(S('SLEEP'),'Late nights','2'))
add('head-big',H,`<div style="padding:0 24px 12px;margin-top:-8px"><span class="big" style="font-size:46px">3h 12m</span><div style="font-size:14px;color:#aaa">Today, 28m less than usual</div></div>`,LIST.slice(1,8).map(x=>r(x[0],x[1],x[2])))
add('head-week',H,()=>bars(D7,['S','S','M','T','W','T','F'],{h:78,max:5.4}),LIST.slice(0,7).map(x=>r(x[0],x[1],x[2])))
const ap=[S('PHONE'),'Phone','2h 16m'],am=[S('LAPTOP'),'Mac','58m',{c:'#a6e8f0'}],at=[S('TV'),'TV','26m',{c:'#2c7c87'}]
add('chart-page',{i:F('CHART'),t:'Last 14 days',c:U},period('12 – 25 December'),()=>bars(split,lab14,{top:'6h',max:6,h:190,cols:splitC}),r(...ap),r(...am),r(...at))
add('chart-under',H,X(0),()=>row(LIST[1][0],LIST[1][1],'3h 40m',{cls:'pick'}),()=>`<div style="background:#17181a;padding:2px 0 4px">${period('12 – 25 December')}${bars(split,lab14,{max:6,h:110,cols:splitC})}</div>`,X(2),X(3),X(4))
add('chart-sheet',H,rows(8),()=>`<div class="scrim"></div><div class="sheet" style="left:0;right:0;bottom:0;border-radius:24px 24px 0 0;padding:16px 0 34px"><h3 style="padding:0 24px;font-weight:400;display:flex">Last 14 days<span style="margin-left:auto;opacity:.6;font-size:15px">3h 40m</span></h3>${period('12 – 25 December')}${bars(split,lab14,{top:'6h',max:6,h:140,cols:splitC})}<div style="display:flex;gap:18px;padding:2px 24px;font-size:13.5px"><span style="color:${splitC[0]}">Phone</span><span style="color:${splitC[1]}">Mac</span><span style="color:${splitC[2]}">TV</span></div></div>`)
add('chart-top',H,()=>`<div style="margin-top:-8px">${period('Last 14 days')}${bars(split,lab14,{max:6,h:120,cols:splitC})}</div>`,X(0),()=>row(LIST[1][0],LIST[1][1],'3h 40m',{cls:'pick'}),X(2),X(3),X(4))
add('chart-side',{nohead:1,c:U},()=>`<div style="position:absolute;left:0;top:0;width:570px;height:320px;transform-origin:0 0;transform:translate(320px,0) rotate(90deg);padding:22px 34px 0"><div style="display:flex;font-size:21px;font-weight:300;align-items:center;gap:12px">${icon(F('CHART'),U)}Last 14 days<span style="margin-left:auto;font-size:15px;color:#bbb">‹&nbsp; 12 – 25 December &nbsp;›</span></div><svg width="500" height="236" style="margin-top:10px;overflow:visible">${split.map((p,i)=>{let y=212;return p.map((x,k)=>{const h=x/5.4*205;y-=h;return `<rect x="${i*35.7+4}" y="${y}" width="28" height="${h}" rx="2" fill="${splitC[k]}"/>`}).join('')+`<text x="${i*35.7+18}" y="231" class="ax">${12+i}</text>`}).join('')}</svg></div>`)
add('chart-stack',H,...[['Today','3h 12m',D7],['Last 14 days','3h 40m',days14],['Pickups','64',[70,58,81,60,75,66,64]],['Trends','12m less',[5,5.4,4.8,4.9,4.1,4]]].map(([n,v,d],i)=>()=>`<div style="padding:0 24px 12px"><div style="display:flex;align-items:baseline;padding-bottom:6px"><span style="font-size:18px;font-weight:300">${n}</span><span style="margin-left:auto;font-size:14.5px;opacity:.65">${v}</span></div>${spark(d,{w:272,h:66})}</div>`))
const K=C.teal
add('cards-gone',{i:S('SCREEN'),t:'Screen time',c:U},rows())
add('cards-switch',{i:F('CARDS'),t:'Pages',c:K},r(F('LIST'),'Show pages as','Lists',{cls:'pick'}),...['Lists','Cards'].map(n=>r(n=='Lists'?S('CHECK'):'',n,'',{lvl:1,cls:'lvn'})),r(G('APPS'),'Row size','Normal'),r(PAL,'Icons','Page colour'))
add('cards-title',H,()=>band([['hold_open','Cards'],['hide','Hidden'],['hold_settings','Settings']]),rows(8))
add('cards-corner',{...H,a:''},()=>`<div style="position:absolute;right:20px;top:58px">${icon(F('CARDS'),U,24)}</div>`,rows())
add('cards-each',{i:F('CARDS'),t:'Pages',c:K},...[['MOOD','Mood','Cards',C.lav],['SCREEN','Screen time','List',U],['SLEEP','Sleep','List',C.ind],['SOCIAL','Social','Cards',C.sky],['MONEY','Money','List',C.good],['MUSIC','Music','List',C.pink],['BRIEFCASE','Work','List',C.brown],['BATTERY','Battery','List',C.good]].map(([i,n,v,c])=>r(S(i),n,v,{c})))
const O={i:S('HOME'),t:'Overview',c:C.white}
const STK=[['MOOD','Mood','Good',C.lav,[3,2,3,4,3,4,4]],['SCREEN','Screen time','3h 12m',U,D7],['SLEEP','Sleep','7h 10m',C.ind,[6,7,5,7,8,6,7]],['STEPS','Steps','6,320',C.good,[4,8,3,9,5,6,6]],['SOCIAL','Time out','2h 5m',C.sky,[1,3,0,4,2,5,2]],['MONEY','Money','$24',C.good,[10,0,40,12,8,30,24]],['MUSIC','Music','52m',C.pink,[20,60,30,10,80,40,52]],['COFFEE','Coffee','1',C.brown,[2,1,1,2,1,0,1]],['BRIEFCASE','Work','4h',C.blue,[8,8,7,8,6,0,4]]]
add('over-cards',{nohead:1,c:C.white},bandh('Overview',S('HOME'),'#e8e8e8'),wrap('okc',card('Daily','‹ &nbsp;Today&nbsp; ›',()=>`<div style="display:flex;justify-content:space-between">${[0,1,2,3,4].map(i=>`<span style="opacity:${i==3?1:.3}">${face(i,40)}</span>`).join('')}</div>`),card('Trends','Week &nbsp;Month&nbsp; Year',()=>`<svg width="260" height="100">${[C.lav,U,C.ind].map((c,k)=>`<polyline fill="none" stroke="${c}" stroke-width="2.5" points="${[0,1,2,3,4,5,6,7].map(i=>`${i*36},${50+Math.sin(i*1.3+k*2)*22+k*12-10}`).join(' ')}"/>`).join('')}</svg>`),card('Insights','',`<div style="font-size:16px;line-height:1.5">Mood is better after 7 hours of sleep</div>`)))
add('over-list',O,r('face3','Daily','Good',{c:'auto'}),r(F('PROGRESS'),'Trends','Mood up'),r(S('BULB'),'Insights','5'),r(F('SLIDERS'),'Compare','Mood, Sleep'),r(F('WEEKLY'),'This week','4 changes'),r(F('HISTORY'),'From before','A year ago'))
add('over-tiles',O,wrap('tl',STK.slice(0,8).map(([i,n,v,c,d])=>()=>`<div>${`<small>${icon(S(i),c,15)}${n}</small>`}<b>${v}</b>${spark(d,{c,w:112,h:22,cls:'sp'})}</div>`)))
add('over-week',O,()=>`<div style="display:flex;justify-content:flex-end;gap:0;padding:0 22px 2px;margin-top:-8px">${[...'SSMTWTF'].map(x=>`<span style="width:21px;text-align:center;font-size:12px;color:#999">${x}</span>`).join('')}</div>`,STK.map(([i,n,v,c,d])=>()=>`<div class="row" style="height:49px;padding-right:22px">${icon(S(i),c)}<div class="nm" style="font-size:17px">${n}</div>${d.map(x=>`<span style="width:17px;height:17px;border-radius:4px;margin-left:-8px;background:${c};opacity:${.14+.86*x/Math.max(...d)}"></span>`).join('')}</div>`))
add('over-spark',O,STK.map(([i,n,v,c,d])=>()=>row(S(i),n,v,{c,ctl:spark(d,{c,w:50})})))
add('over-gone',{i:S('MOOD'),t:'Stats',c:C.lav},r(ADD,'Add stat','',{add:1}),r(S('BULB'),'Insights','5',{c:C.white}),r(F('SLIDERS'),'Compare','',{c:C.white}),STK.slice(0,6).map(([i,n,v,c])=>r(S(i),n,v,{c})))
