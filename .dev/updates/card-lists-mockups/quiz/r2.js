const PH={i:L('PIN'),t:'Places',c:C.sky},PLS=[['HOME','Home','Today',C.good],['BOOK','Library','Today',C.sky],['DUMBBELL','Gym','Wed',C.ora],['COFFEE','Corner cafe','Tue',C.brown],['SOCIAL','Example park','20 Dec',C.good],['MUSIC','Music hall','12 Dec',C.pink],['BRIEFCASE','Studio','8 Dec',C.blue]]
const pl=(i,o={})=>r(S(PLS[i][0]),PLS[i][1],PLS[i][2],{c:PLS[i][3],...o})
const addp=r(ADD,'Add place','',{add:1})
const B={open:['hold_open','Open'],hide:['hide','Hide'],sel:['hold_select','Select'],del:['delete','Delete'],rem:['remove','Remove'],set:['hold_settings','Settings'],ren:['rename','Rename'],info:['info','Info'],lock:['lock','Lock'],rep:['swap','Replace'],icon:['hold_icon','Icon'],un:['delete','Uninstall'],cal:['hold_cal_plus','Calendar'],copy:['hold_copy','Copy'],snz:['hold_snooze','Snooze'],stop:['hold_stop','Stop'],undo:['hold_undo','Undo'],bell:['hold_bell','Notice'],x:['close','Cancel']}
const bd=(...k)=>()=>band(k.map(x=>B[x]))
const dimrows=(...x)=>()=>`<div style="opacity:.35">${x.map(f=>typeof f=='function'?f():f).join('')}</div>`
const sh=(m,c,t,b)=>()=>sheet(m,c,t,b)
add('hold-row',PH,addp,pl(0),pl(1),bd('open','hide','sel','set','del'),pl(3),pl(4),pl(5),pl(6))
add('hold-under',PH,addp,pl(0),pl(1),pl(2,{cls:'pick'}),bd('open','hide','sel','set','del'),pl(3),pl(4),pl(5))
add('hold-sheet',PH,addp,pl(0),pl(1),pl(2),pl(3),pl(4),sh('SMALL_SMILE','#fff','Gym',['Open','Hide','Select','Settings'].map(opt).join('')+`<div class="opt" style="color:${C.red}">Delete</div>`))
add('hold-float',PH,addp,pl(0),pl(1),pl(2,{cls:'pick'}),pl(3),pl(4),pl(5),pl(6),()=>`<div style="position:absolute;right:22px;top:312px;width:168px;background:#232427;border-radius:16px;padding:6px 0;box-shadow:0 6px 24px #000">${['open','hide','sel','set','del'].map(k=>`<div style="display:flex;gap:14px;align-items:center;padding:9px 16px;font-size:16px;${k=='del'?'color:'+C.red:''}">${vec(B[k][0],k=='del'?C.red:'#fff',19)}${B[k][1]}</div>`).join('')}</div>`)
add('hold-grid',PH,()=>`<div style="opacity:.3">${[addp,pl(0),pl(1),pl(2),pl(3),pl(4),pl(5),pl(6)].map(f=>f()).join('')}</div>`,()=>`<div style="position:absolute;left:34px;right:34px;top:225px;display:grid;grid-template-columns:repeat(3,1fr);gap:16px 0;justify-items:center">${[['open',C.sky],['hide',C.lav],['sel',C.good],['set',C.grey],['del',C.red]].map(([k,c])=>`<span style="text-align:center;font-size:13px"><i style="width:58px;height:58px;border-radius:50%;background:#222326;display:flex;align-items:center;justify-content:center;margin-bottom:5px">${vec(B[k][0],c,25)}</i>${B[k][1]}</span>`).join('')}</div>`)
// app menus
const apps=['Calendar','Camera','Maps','Messages','Music','Notes','Weather'],ap2=(n,o={})=>()=>`<div class="row" style="height:56px;${o.dim?'opacity:.35':''}"><div class="nm" style="font-size:24px">${n}</div></div>`
const home=(...b)=>()=>`<div style="padding:6px 24px 26px;font-size:58px;font-weight:200;line-height:1">9:41<div style="font-size:16px;font-weight:300;padding-top:8px">Fri 25 Dec</div></div>`+b.map(f=>f()).join('')
const HM={nohead:1,c:'#fff'},bigband=(ks,f=[])=>()=>`<div class="band">${ks.map(k=>`<span style="${f.includes(k)?'opacity:.3':''}">${vec(B[k][0])}<small style="font-size:11.5px">${B[k][1]}</small></span>`).join('')}</div>`
add('app-home',HM,home(ap2('Messages'),bigband(['lock','rep','ren','rem','icon','info','un']),ap2('Music'),ap2('Notes'),ap2('Camera')))
add('app-list',HM,...apps.slice(0,3).map(n=>ap2(n)),bigband(['lock','ren','hide','icon','info','un']),...apps.slice(4).map(n=>ap2(n)),ap2('Wallet'))
add('app-same',HM,home(ap2('Messages'),bigband(['lock','ren','icon','info','rep','rem','un']),ap2('Music'),ap2('Notes'),ap2('Camera')))
add('app-short',HM,home(ap2('Messages'),bigband(['lock','ren','rep','rem','set']),ap2('Music'),ap2('Notes'),ap2('Camera')))
add('app-page',{nohead:0,i:G('APPS'),t:'Maps',c:C.teal},r(F('PLAY'),'Open',''),r(S('LOCK'),'Lock',''),r('TamaEditorIcons.PENCIL','Rename',''),r(PAL,'Icon','Its own'),r(S('HOME'),'On Home','',{ctl:sw(true)}),r('TamaEditorIcons.EYE_HIDDEN','Hide','',{ctl:sw(false)}),r(F('CLOCK'),'Daily limit','None'),r(S('CROSS'),'Uninstall','',{danger:1,c:C.red}))
// rows with nothing
const AP={i:F('CALENDAR'),t:'Upcoming',c:C.mas},apt=(n,t,o={})=>r(S('LOTUS'),n,t,o)
const ALLA=[apt('A. Example','Mon 10 am'),apt('B. Sample','Mon 2 pm'),apt('C. Tester','Tue 11 am'),apt('D. Mock','Wed 4 pm'),apt('E. Madeup','Thu 9 am'),apt('F. Noname','Fri 1 pm')]
const call=['hold_open','Open']
add('none-useful',AP,ALLA[0],ALLA[1],()=>band([B.open,['hold_move','Client'],B.cal,B.copy,B.x]),...ALLA.slice(3))
add('none-basic',AP,ALLA[0],ALLA[1],bd('open','set'),...ALLA.slice(3))
add('none-now',AP,...ALLA)
// words
const ST={i:S('MOOD'),t:'Stats',c:C.lav},st=(i,n,v,c)=>r(S(i),n,v,{c})
const sts=[st('MOOD','Mood','Good',C.lav),st('BOLT','Energy','Okay',C.yel),st('SLEEP','Sleep','7h 10m',C.ind),st('COFFEE','Coffee','1',C.brown),st('STEPS','Steps','6,320',C.good)]
const delS=(w,t,sub)=>sh('WORRIED',C.ora,t,(sub?`<div style="font-size:15px;color:#bbb;line-height:1.35">${sub}</div>`:'')+btns(['Cancel'],[w,C.red]))
add('word-three',ST,sts[0],()=>band([B.set,B.hide,B.sel,B.del]),sts[2],sts[3],delS('Delete','Delete Energy?','Its answers are deleted too.'))
add('word-two',ST,sts[0],()=>band([B.set,B.hide,B.sel,['delete','Delete…']]),sts[2],sts[3],delS('Delete forever','Delete Energy forever?','To only take it off this list, choose Hide.'))
add('word-one',ST,sts[0],()=>band([B.set,B.hide,B.sel,B.rem]),sts[2],sts[3],delS('Remove','Remove Energy?','Its answers are removed too.'))
// ask/undo
const MO={i:S('MONEY'),t:'Purchases',c:C.good},pu=(n,v)=>r(L('BAG'),n,v),PU=[pu('Example shop','$12.40'),pu('Sample books','$24.00'),pu('Corner cafe','$5.50'),pu('Test grocer','$38.15'),pu('Sample books','$9.99'),pu('Example shop','$17.20'),pu('Corner cafe','$4.80')]
const toast=(t,b)=>()=>`<div class="toast">${t}${b?`<b style="color:${C.teal}">${b}</b>`:''}</div>`
add('ask-popup',MO,...PU.slice(0,5),sh('WORRIED',C.ora,'Delete this purchase?',btns(['Cancel'],['Delete',C.red])))
add('ask-undo',MO,...PU.filter((_,i)=>i!=1),toast('Deleted','Undo'))
add('ask-both',{i:F('CALENDAR'),t:'Availability',c:C.mas},label('Mon 28 Dec'),r(S('SUN'),'10:00 am',''),r(S('SUN'),'2:00 pm',''),label('Tue 29 Dec'),r(S('SUN'),'11:00 am',''),sh('WORRIED',C.ora,'Remove this and later weeks?','<div style="font-size:15px;color:#bbb;line-height:1.35">8 times disappear from your booking site.</div>'+btns(['Cancel'],['Remove',C.red])))
add('ask-bin',{i:S('CROSS'),t:'Recently deleted',c:C.grey},r(ADD,'Empty','',{add:1}),r(L('BAG'),'Sample books','29 days',{c:C.good}),r(S('BOLT'),'Energy','26 days',{c:C.yel}),r(L('PIN'),'Old gym','19 days',{c:C.sky}),r(F('TICKET'),'EXAMPLE10','12 days',{c:C.mas}),r(S('TABLET'),'Example B','3 days',{c:C.ora}))
add('ask-press',MO,...PU.slice(0,2),()=>`<div class="band"><span>${vec('hold_open')}<small>Open</small></span><span>${vec('hold_select')}<small>Select</small></span><span style="background:linear-gradient(90deg,${C.red}99 62%,#202024 62%);height:62px;margin:-8px 0;justify-content:center">${vec('delete')}<small>Keep holding</small></span></div>`,...PU.slice(3))
// inbox clear
const IN={i:T('INBOX'),t:'Inbox',c:C.amber,a:'Clear'},iq=[r(T('QUESTION'),'New chart page','Question',{vc:C.amber,c:C.lav}),r(S('LOCK'),'Backup job','Allow?',{vc:C.amber,c:C.sky})],idn=[r(S('CHECK'),'Fix the clock','Done',{c:C.good}),r(S('CHECK'),'Weekly report','Done',{c:C.good}),r(S('CHECK'),'Tidy photos','Done',{c:C.pink})]
add('clear-now',{...IN,a:''},text('Nothing here',{s:'opacity:.5;font-size:19px;font-weight:300'}),toast('2 updates stopped'))
add('clear-done',{...IN,a:''},...iq,toast('3 cleared','Undo'))
add('clear-ask',IN,...iq,...idn,sh('WORRIED',C.ora,'Two updates are still waiting','<div class="opt">Clear finished ones only</div><div class="opt" style="color:#EF5350">Clear everything and stop them</div>'+btns(['Cancel'])))
add('clear-tick',{...IN,a:'Clear 3'},...[[T('QUESTION'),'New chart page','Question',0,C.lav],[S('LOCK'),'Backup job','Allow?',0,C.sky],[S('CHECK'),'Fix the clock','Done',1,C.good],[S('CHECK'),'Weekly report','Done',1,C.good],[S('CHECK'),'Tidy photos','Done',1,C.pink]].map(([i,n,v,on,c])=>()=>row(i,n,'',{c,ctl:`<span style="width:22px;height:22px;border-radius:50%;border:2px solid ${on?C.amber:'#666'};background:${on?C.amber:'none'};color:#000;font-weight:700;font-size:14px;text-align:center;line-height:18px">${on?'✓':''}</span>`})))
// offline
const PC={i:S('SCREEN'),t:'Example PC',c:C.amber},pcr=[r(T('GAUGE'),'Processor','23%'),r(T('CHIP'),'Memory','14 of 32 GB'),r(T('THERMOMETER'),'Heat','61°C'),r(S('BATTERY'),'Battery','77%'),r(T('DISK'),'Disk C','212 GB free')]
add('off-row',PC,r('TamaEditorIcons.LOOP','Offline','Updated 9:12 am',{dim:1}),...pcr)
add('off-title',{...PC,a:'<span style="color:#aaa">Offline</span>'},wrap('',...pcr.map(f=>()=>`<div style="opacity:.45">${f()}</div>`)))
add('off-toast',PC,...pcr,toast('Can’t reach the PC','Retry'))
add('off-page',PC,()=>`<div style="text-align:center;padding-top:90px">${icon(S('CROSS'),C.grey,54)}<div style="font-size:22px;font-weight:300;padding:18px 0 6px">Offline</div><div style="font-size:15px;color:#aaa">Updated 9:12 am</div><div style="margin-top:22px;display:inline-block" class="pill">Try again</div></div>`)
// empty
const VO={i:F('TICKET'),t:'Vouchers',c:C.mas},addv=r(ADD,'Add voucher','',{add:1})
add('empty-row',VO,addv,()=>row('','No vouchers','',{dim:1}))
add('empty-blank',VO,addv)
add('empty-middle',VO,addv,()=>`<div style="text-align:center;padding-top:100px;opacity:.55">${icon(F('TICKET'),C.mas,54)}<div style="font-size:19px;font-weight:300;padding-top:14px">No vouchers</div></div>`)
// loading
add('load-word',PC,()=>row('','Loading…','',{dim:1}))
add('load-old',{...PC,a:`<span style="opacity:.7">${''}↻</span>`},...pcr.map(f=>()=>`<div style="opacity:.45">${f()}</div>`))
add('load-shape',PC,...[96,80,60,74,68].map(w=>()=>`<div class="row"><span style="width:22px;height:22px;background:#2a2a2d;border-radius:4px"></span><span style="width:${w}px;height:14px;background:#2a2a2d;border-radius:7px"></span><span style="margin-left:auto;width:50px;height:12px;background:#1f1f22;border-radius:6px"></span></div>`))
add('load-names',PC,...['Processor','Memory','Heat','Battery','Disk C'].map((n,i)=>r([T('GAUGE'),T('CHIP'),T('THERMOMETER'),S('BATTERY'),T('DISK')][i],n,'…')))
// search
const JO={i:S('BOOK'),t:'Journal',c:C.white},jr=[['Thu 24 Dec','Long walk…'],['Wed 23 Dec','Tried a new…'],['Mon 21 Dec','Quiet day…'],['Sun 20 Dec','Cooked for…'],['Fri 18 Dec','Finished…']].map(([a,b])=>r(S('BOOK'),a,b))
add('search-line',JO,()=>`<div class="row">${icon(F('SEARCH'),'#fff')}<div class="nm" style="color:#999;border-bottom:1px solid #fff">Search</div></div>`,...jr)
add('search-box',JO,()=>`<div style="margin:2px 20px 10px;background:#1c1d1f;border-radius:14px;padding:12px 16px;font-size:17px;color:#999">Search notes</div>`,...jr)
add('search-corner',JO,()=>`<div style="position:absolute;right:24px;top:60px">${icon(F('SEARCH'),'#fff',22)}</div>`,...jr)
add('search-pull',JO,...jr,r(S('BOOK'),'Tue 15 Dec','Rain all…'),()=>`<div style="position:absolute;left:12px;right:12px;bottom:24px;background:#1c1d1f;border-radius:22px;padding:11px 16px;font-size:16px;color:#999;display:flex;gap:12px">${icon(F('SEARCH'),'#aaa',19)}Search</div>`)
// add
const SU={i:S('TABLET'),t:'Supplements',c:C.ora},su=[['Example A','Today'],['Example B','Off today'],['Example C','Today'],['Example D','Today']].map(([a,b])=>r(S('TABLET'),a,b)),ads=r(ADD,'Add supplement','',{add:1})
add('add-top',SU,ads,...su);add('add-bottom',SU,...su,ads)
add('add-corner',SU,()=>`<div style="position:absolute;right:24px;top:60px">${icon(ADD,C.ora,22)}</div>`,...su)
add('add-float',SU,...su,()=>`<div style="position:absolute;right:20px;bottom:34px;width:56px;height:56px;border-radius:50%;background:${C.ora};display:flex;align-items:center;justify-content:center">${icon(ADD,'#111',24)}</div>`)
// rename
add('ren-row',PH,pl(0),pl(1),()=>`<div class="row pick">${icon(S('DUMBBELL'),C.ora)}<div class="ed" style="border-color:${C.sky};font-weight:300">Climbing gym</div>${vec('close','#aaa',20)}</div>`,pl(3),kb)
add('ren-sheet',PH,pl(0),pl(1),pl(2),()=>`<div class="scrim"></div><div class="sheet" style="bottom:178px;padding:14px 18px"><h3 style="margin-top:0">Rename</h3><div class="ed" style="border-color:${C.sky};font-weight:300">Climbing gym</div>${btns(['Cancel'],['Save',C.sky])}</div>`,kb)
add('ren-page',{i:S('GEAR'),t:'Gym',c:C.sky},field(S('BOOK'),'Climbing gym'),r(PAL,'Icon','Dumbbell'),r(PAL,'Colour','Orange'),kb)
// save
const NT={i:S('BOOK'),t:'Session notes',c:C.mas},nt=text('Worked on the left shoulder. Wants a longer session next time.|',{s:'font-size:19px;line-height:1.5'})
add('save-self',NT,nt,kb);add('save-button',{...NT,a:'Save'},nt,kb);add('save-shown',{...NT,a:'<span style="color:#999">Saved</span>'},nt,kb)
// select
const tk=(i,on)=>()=>row(S(PLS[i][0]),PLS[i][1],'',{c:PLS[i][3],cls:on?'pick':'',ctl:`<span style="width:22px;height:22px;border-radius:50%;border:2px solid ${on?C.sky:'#666'};background:${on?C.sky:'none'};color:#000;font-weight:700;font-size:14px;text-align:center;line-height:18px">${on?'✓':''}</span>`})
const sbar=()=>`<div style="position:absolute;left:0;right:0;bottom:0;background:#202024;height:78px;display:flex;align-items:flex-start;padding:13px 24px;font-size:16px;gap:26px"><span>2 selected</span><b style="margin-left:auto">Hide</b><b style="color:${C.red}">Delete</b></div>`
add('sel-hold',PH,addp,pl(0),pl(1),bd('open','hide','sel','set','del'),pl(3),pl(4),pl(5),pl(6))
add('sel-all',PH,...[0,1,2,3,4,5].map(i=>tk(i,i==2||i==3)),sbar)
add('sel-title',{...PH,a:'Select'},addp,...[0,1,2,3,4,5,6].map(i=>pl(i)))
// T3 message
const bub=(t,me,x='')=>()=>`<div style="padding:5px 14px;display:flex;justify-content:${me?'flex-end':'flex-start'}"><div style="max-width:236px;background:${me?'#3a2c10':'#1a1b1d'};border-radius:18px;padding:10px 14px;font-size:15.5px;line-height:1.4;${x}">${t}</div></div>`
const CH={i:'QuizPages.ROBOT',t:'Assistant',c:C.amber},m1=bub('What time does the library close?',1),m2=t=>bub(t||'It closes at 6 pm today and stays shut tomorrow.',0),m3=bub('Remind me at 5',1),m4=bub('I’ll remind you at 5 pm.',0)
add('msg-copy',CH,m1,m2(),m3,m4,toast('Copied'),()=>'')
add('msg-band',CH,m1,m2(),()=>band([B.copy,B.sel,['hold_open','Share'],['hold_undo','Reply']]),m3,m4,compose('Message'))
add('msg-select',CH,m1,m2('It closes at <span style="background:#7a5a18">6 pm today</span> and stays shut tomorrow.'),()=>`<div style="margin:-2px 0 4px 40px;display:inline-flex;gap:18px;background:#2a2b2e;border-radius:12px;padding:10px 16px;font-size:14.5px"><span>Copy</span><span>Share</span><span>Select all</span></div>`,m3,m4,compose('Message'))
// widgets
const wid=(x)=>()=>`<div style="padding:6px 24px 14px"><div style="font-size:58px;font-weight:200;line-height:1">9:41</div><div style="font-size:16px;font-weight:300;padding:8px 0 14px">Fri 25 Dec</div><div style="display:flex;gap:26px;font-size:17px;font-weight:300;align-items:center;${x?'background:#202024;margin:0 -24px;padding:10px 24px':''}">${icon('AppIcons.PARTLY',C.yel,24)}24°</div></div>`
add('wid-row',HM,wid(1),()=>`<div style="margin-top:-14px">${band([B.open,['hold_settings','Settings'],['hold_move','Move'],B.hide])}</div>`,ap2('Messages'),ap2('Music'),ap2('Notes'))
add('wid-set',{i:'AppIcons.PARTLY',t:'Weather',c:C.teal},r(S('HOME'),'Show on Home','',{ctl:sw(true)}),r(F('PLAY'),'Opens','Weather page'),r(F('SLIDERS'),'Size','Medium'),r(T('THERMOMETER'),'Units','Celsius'))
add('wid-now',HM,wid(),ap2('Messages'),ap2('Music'),ap2('Notes'),ap2('Camera'))
// names
const T3=n=>add('name-'+n.toLowerCase(),{i:'ProjectArt.T3',t:'T3',c:C.amber},r('QuizPages.ROBOT','Assistant','1'),r(T('INBOX'),'Inbox','2 questions'),r(ADD,'New update',''),r(F('PROGRESS'),'Updates','88%'),r('T3UsagePages.USAGE','Usage','45%'),r(n=='Stats'?T('GAUGE'):S('SCREEN'),n,'Good',{cls:'pick'}),r(T('ARCHIVE'),'Old mail','14'))
T3('Computers');T3('Machines');T3('Stats')
