const days14=[3.1,2.4,4.4,3.3,2.2,3.9,5.1,4.6,2.9,3.4,4.0,3.7,4.8,3.2]
const split=days14.map(x=>[x*.62,x*.26,x*.12]),splitC=[C.usage,'#a6e8f0','#2c7c87']
const lab14=['12','','','15','','','18','','','21','','','24','']
const moods=[3,2,3,4,3,1,2,3,3,4,4,2,3,3,1,2,3,4,3,3,4,2,3,4,3]
const wd=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'],mn=['Awful','Bad','Okay','Good','Great']
const count=m=>moods.filter(x=>x==m).length+' days'
const PICS=[
//@ How it works, a page as a list
['A page becomes a list',
 phone('Each card is a row',{i:S('SCREEN'),t:'Screen time',c:C.usage},r(S('SUNRISE'),'Today','3h 12m'),r(F('CHART'),'Last 14 days','3h 40m a day'),r(S('PHONE'),'Devices','Phone 62%'),r(G('APPS'),'Apps','Videos 41m',{hold:1}),r(S('UNLOCK'),'Phone pickups','64 a day'),r(F('CLOCK'),'Timeline','9 am – 11 pm'),r(D('CALENDAR'),'Days','24'),r(F('PROGRESS'),'Trends','12m less'),r(F('HISTORY'),'All time','3h 51m a day'),r(G('LISTS'),'By weekday','Sun most')),
 phone('Hold a row: its buttons',{i:S('SCREEN'),t:'Screen time',c:C.usage},r(S('SUNRISE'),'Today','3h 12m'),r(F('CHART'),'Last 14 days','3h 40m a day'),r(S('PHONE'),'Devices','Phone 62%'),()=>band([['hold_open','Open'],['hide','Hide'],['hold_settings','Settings']]),r(S('UNLOCK'),'Phone pickups','64 a day'),r(F('CLOCK'),'Timeline','9 am – 11 pm'),r(D('CALENDAR'),'Days','24'),r(F('PROGRESS'),'Trends','12m less'),text('Hold and drag moves the row.',{s:'padding-top:20px;opacity:.75;text-align:center'}))],
//@ How it works, moving around
['Moving around',
 phone('Swipes',{i:F('CHART'),t:'Last 14 days',c:C.usage},period('Last 14 days'),()=>bars(days14,lab14,{top:'6h',max:6,h:150}),r(F('CLOCK'),'A day','3h 40m'),r(S('SUNRISE'),'Most','5h 6m'),
  `<div class="arr" style="top:120px">Swipe down: back</div><div class="arr" style="top:395px">Swipe sideways: next row’s page</div><div class="arr" style="top:500px">Swipe up: Screen time</div>`),
 phone('Hold the title: its settings',{i:S('SCREEN'),t:'Screen time',c:C.usage},r(PAL,'Colour','Cyan'),label('Check-in'),r(G('CHECK_IN'),'In daily check-in','',{ctl:sw(false)}),label('Stats'),r(G('LISTS'),'Show in Stats','',{ctl:sw(true)}),label('Hidden rows'),r(F('CLOCK'),'Timeline','',{ctl:sw(false)}),`<i class="tap hold" style="right:auto;left:180px;top:50px"></i>`)],
//@ Charts
['Charts',
 phone('Tap a row: its chart',{i:F('CHART'),t:'Last 14 days',c:C.usage},period('Last 14 days'),()=>bars(split,lab14,{top:'6h',max:6,h:190,cols:splitC}),r(S('PHONE'),'Phone','2h 16m a day'),r(S('LAPTOP'),'Mac','58m a day',{c:'#a6e8f0'}),r(S('TV'),'TV','26m a day',{c:'#2c7c87'})),
 phone('Tap a bar: that day',{i:F('CHART'),t:'Last 14 days',c:C.usage},period('Fri 18 Dec',1,1),()=>bars(split,lab14,{top:'6h',max:6,h:190,cols:splitC,sel:6}),r(S('PHONE'),'Phone','3h 10m'),r(S('LAPTOP'),'Mac','1h 20m',{c:'#a6e8f0'}),r(S('TV'),'TV','37m',{c:'#2c7c87'}),r(D('CALENDAR'),'Open this day',''))],
//@ Week, month and year
['Week, month and year',
 phone('Arrows: earlier or later',{i:S('STEPS'),t:'Steps',c:C.good},period('This week'),()=>bars([6.1,8.4,4.2,9.8,3.1,0,0],['M','T','W','T','F','S','S'],{top:'10,000',max:10,h:170}),r(F('CHART'),'A day','6,320'),r(S('SUNRISE'),'Most','Thu 9,800'),r(S('DUMBBELL'),'Reached goal','2 days')),
 phone('Tap the words: next length',{i:S('STEPS'),t:'Steps',c:C.good},period('2026',1,0,{tap:1}),()=>bars([5.2,5.9,6.4,6.1,7.2,6.8,5.5,6.9,7.6,7.1,6.6,6.3],[...'JFMAMJJASOND'],{top:'10,000',max:10,h:170}),r(F('CHART'),'A day','6,470'),r(S('SUNRISE'),'Most','September'),r(S('DUMBBELL'),'Reached goal','96 days'),text('Week → Month → Year → All time',{s:'text-align:center;padding-top:18px;opacity:.75'}))],
//@ Calendars
['Calendars',
 phone('A month',{i:D('CALENDAR'),t:'Days',c:C.lav,a:'List'},period('December'),()=>cal(moods.map(m=>face(m,22))),...[4,3,2].map(m=>r('face'+m,mn[m],count(m),{c:'auto',cls:'s'}))),
 phone('The same month as a list',{i:D('CALENDAR'),t:'Days',c:C.lav,a:'Calendar'},period('December'),...[25,24,23,22,21,20,19,18,17].map(d=>r('face'+moods[d-1],wd[d%7]+' '+d,mn[moods[d-1]],{c:'auto'})))],
//@ Most to least, and times of day
['Most to least, and times of day',
 phone('Apps',{i:G('APPS'),t:'Apps',c:C.usage},period('This month'),...[['Videos','14h 20m',100],['Messages','9h 5m',63],['Browser','7h 40m',53],['Maps','3h 12m',22],['Music','2h 50m',20],['Camera','1h 4m',8],['Notes','48m',6],['Weather','21m',3],['Calendar','14m',2]].map(([n,v,b])=>r(S('PHONE'),n,v,{bar:b}))),
 phone('Usual hours',{i:F('CLOCK'),t:'Usual hours',c:C.usage},period('This month'),()=>bars([2,0,0,0,0,0,1,6,11,9,7,6,12,10,6,7,8,12,16,20,24,27,22,9],['','','','','','','6 am','','','','','','12','','','','','','6 pm','','','','',''],{h:150,top:'30m',max:30}),r(S('SUNRISE'),'Morning','40m a day'),r(S('SUN'),'Afternoon','55m a day'),r(S('SLEEP'),'Evening','1h 58m a day'))],
//@ Mood, and comparing two stats
['Mood, and comparing two stats',
 phone('Mood',{i:S('MOOD'),t:'Mood',c:C.lav},r('face3','Today','Good',{c:'auto'}),r(D('CALENDAR'),'Days','Good most'),r(F('PROGRESS'),'Trends','Up a little'),r(F('HISTORY'),'All time','3.6'),r(G('LISTS'),'How often','Good 48%'),r(F('CHART'),'By weekday','Sat best')),
 phone('Sleep › Mood vs sleep',{i:S('SLEEP'),t:'Mood vs sleep',c:C.ind},period('All time',0,0),()=>bars([2.6,3.1,3.7,4.0,3.5],['under 5h','5–6','6–7','7–8','8+'],{top:'5',max:5,h:170}),r('face4','7–8 hours','Mood 4.0',{c:'auto'}),r('face3','6–7 hours','Mood 3.7',{c:'auto'}),r('face2','Under 5 hours','Mood 2.6',{c:'auto'}))],
//@ Overview
['Overview',
 phone('Overview',{i:S('HOME'),t:'Overview',c:C.white},r('face3','Daily','Good',{c:'auto'}),r(F('PROGRESS'),'Trends','Mood up'),r(S('BULB'),'Insights','5',{tap:1}),r(F('SLIDERS'),'Compare','Mood, Sleep'),r(F('WEEKLY'),'This week','4 changes'),r(F('HISTORY'),'From before','A year ago')),
 phone('Insights',{i:S('BULB'),t:'Insights',c:C.white},...[[S('SLEEP'),C.ind,'7 hours of sleep','Mood +0.6'],[S('STEPS'),C.good,'Walking days','Mood +0.4'],[S('SCREEN'),C.usage,'Late screen time','Sleep −35m'],[S('SOCIAL'),C.sky,'Days out','Mood +0.3'],[S('COFFEE'),C.brown,'Late coffee','Sleep −20m']].map(([i,c,n,v])=>r(i,n,v,{c})))],
//@ A day
['A day',
 phone('One day',{i:D('CALENDAR'),t:'Wed 23 December',c:C.white},r('face3','Mood','Good',{c:'auto',tap:1}),r(S('BOOK'),'Note','Long walk…'),r(G('CHECK_IN'),'Stats','6 of 8'),r(S('SCREEN'),'Screen time','3h 25m',{c:C.usage}),r(S('SLEEP'),'Sleep','7h 10m',{c:C.ind}),r(S('SOCIAL'),'Places','Home, Library',{c:C.sky}),r(S('STEPS'),'Where you went','Map',{c:C.good}),r(L('PERSON'),'People','3',{c:C.sky}),r(S('MONEY'),'Money','$24.50',{c:C.good}),r(S('MUSIC'),'Music','52m',{c:C.pink})),
 phone('Tap Mood: change it there',{i:D('CALENDAR'),t:'Wed 23 December',c:C.white},r('face3','Mood','Good',{c:'auto'}),()=>`<div class="faces">${mn.map((n,i)=>`<span class="${i==3?'on':''}">${face(i,38)}${n}</span>`).join('')}</div>`,r(S('BOOK'),'Note','Long walk…'),r(G('CHECK_IN'),'Stats','6 of 8'),r(S('SCREEN'),'Screen time','3h 25m',{c:C.usage}),r(S('SLEEP'),'Sleep','7h 10m',{c:C.ind}),r(S('SOCIAL'),'Places','Home, Library',{c:C.sky}),r(S('STEPS'),'Where you went','Map',{c:C.good}),r(L('PERSON'),'People','3',{c:C.sky}))],
//@ Battery and Supplements
['Battery and Supplements',
 phone('Battery',{i:S('BATTERY'),t:'Battery',c:C.good},r(S('BATTERY'),'Now','68%'),r(F('CHART'),'Last two days','Lowest 18%'),r(F('PROGRESS'),'Drain','4% an hour'),r(S('BOLT'),'Charging','Once a day'),r(G('APPS'),'What uses it','Screen'),r('ProjectArt.LAUNCHER','JLauncher’s use','1.2%')),
 phone('Supplements',{i:S('TABLET'),t:'Supplements',c:C.ora},r(ADD,'Add supplement','',{add:1}),label('Taking'),r(S('TABLET'),'Example A','Today'),r(S('TABLET'),'Example B','Off today',{c:C.teal}),label('Look back'),r(D('CALENDAR'),'Days','22 of 25'),r(F('HISTORY'),'Changes','3'),r(F('SLIDERS'),'Taken vs skipped','Mood +0.2'),r(F('HISTORY'),'Before vs since','Sleep +10m'),r(F('CHART'),'By amount','1 a day'))],
//@ A medicine
['A medicine',
 phone('Medicine',{i:S('CAPSULE'),t:'Example medicine',c:C.coral},r(S('CHECK'),'Today','Taken'),r(D('CALENDAR'),'Taken','21 of 25'),r(G('LISTS'),'Dose','1 tablet'),r(F('CHART'),'By weekday','Sun missed'),r(F('SLIDERS'),'Taken vs skipped','',{tap:1,at:36})),
 phone('Taken vs skipped',{i:F('SLIDERS'),t:'Taken vs skipped',c:C.coral},period('All time',0,0),()=>row('','','',{cls:'s',...two(`<span style="color:${C.coral}">Taken</span>`,'Skipped')}),...[[S('MOOD'),C.lav,'Mood','3.7','3.5'],[S('SLEEP'),C.ind,'Sleep','7h 5m','6h 40m'],[S('SCREEN'),C.usage,'Screen','3h 30m','3h 55m'],[S('STEPS'),C.good,'Steps','6,400','5,900'],[S('COFFEE'),C.brown,'Coffee','1.4','1.6'],[D('CALENDAR'),C.grey,'Days','84','11']].map(([i,c,n,a,b])=>r(i,n,'',{c,...two(a,b)})))],
//@ A person and an app
['A person and an app',
 phone('Person',{i:L('PERSON'),t:'Example person',c:C.sky},r(F('CLOCK'),'Last in touch','Yesterday'),r(S('CHAT'),'Messages, calls','14 days'),r(S('MOOD'),'Mood','3.8 those days',{c:C.lav})),
 phone('App',{i:G('APPS'),t:'Example app',c:C.usage},r(F('CLOCK'),'Time','41m a day'),r(S('PHONE'),'Devices','Phone 80%'),r(S('SUNRISE'),'Usual hours','8–10 pm'),r(S('UNLOCK'),'Opens','12 a day'))],
//@ A place
['A place',
 phone('Place',{i:L('PIN'),t:'Example library',c:C.sky},r(F('CLOCK'),'Time there','3h a week'),r(F('HISTORY'),'Visits','9'),r(S('MOOD'),'Mood there','3.9',{c:C.lav}),r(S('MONEY'),'Spent here','$18',{c:C.good}),r(L('PIN'),'Map',''),r(F('GLOBE'),'Google Maps','')),
 phone('Suggested place',{i:L('PIN'),t:'Suggested place',c:C.sky},r(ADD,'Make a place','',{add:1}),r(L('PIN'),'Map',''),r(F('HISTORY'),'Visits','4'),r(D('CALENDAR'),'Last visit','Sat 19 Dec'),r(F('CLOCK'),'Average stay','1h 10m'),r(S('CROSS'),'Clear','',{danger:1,c:C.red}))],
//@ Money
['Money: shops and categories',
 phone('A shop, or a category',{i:L('BAG'),t:'Example shop',c:C.good},r(F('CHART'),'Total','$84'),r(F('CLOCK'),'Habits','Every 6 days'),r(F('LIST'),'Purchases','7'),r(F('BUBBLES'),'Breakdown','Groceries')),
 phone('Money › Where it went',{i:L('TAG'),t:'Where it went',c:C.good},period('This week'),...[['Groceries','$62',100,C.good],['Eating out','$41',66,C.ora],['Transport','$28',45,C.sky],['Fun','$19',31,C.mag],['Other','$7',11,C.grey]].map(([n,v,b,c])=>r(L('TAG'),n,v,{bar:b,c})))],
//@ An appointment
['An appointment',
 phone('Appointment',{i:S('BRIEFCASE'),t:'Example client',c:C.mas},r(D('CALENDAR'),'Date','Tue 29 Dec'),r(F('CLOCK'),'Time','2:00–3:00 pm'),r(S('LOTUS'),'Treatment','Remedial'),r(F('COINS'),'Price','$100'),r(L('PERSON'),'Client','Example client'),r(S('PHONE'),'Call','0400 000 000'),r(F('LIST'),'Intake notes','2 lines'),r(S('BOOK'),'Session notes','Add'),r(F('CALENDAR'),'Add to calendar',''),r(F('CANCELLED'),'Cancel','',{danger:1,c:C.red,tap:1})),
 phone('Cancel asks first',{i:S('BRIEFCASE'),t:'Example client',c:C.mas},r(D('CALENDAR'),'Date','Tue 29 Dec'),r(F('CLOCK'),'Time','2:00–3:00 pm'),r(S('LOTUS'),'Treatment','Remedial'),r(F('COINS'),'Price','$100'),r(L('PERSON'),'Client','Example client'),()=>sheet('WORRIED',C.ora,'Cancel this appointment?',opt('Cancel and reopen the time')+opt('Cancel and keep it closed')+btns(['Back'])))],
//@ A client
['A client',
 phone('Client',{i:L('PERSON'),t:'Example client',c:C.mas},r(S('PHONE'),'Call','0400 000 000'),r(S('CHAT'),'Text',''),r(F('GLOBE'),'Email','a@example.com'),r(S('BOOK'),'Client notes','2 lines',{tap:1}),r(D('CALENDAR'),'Appointments','6'),r(F('LIST'),'Session notes','3'),r(F('COINS'),'Spent','$600'),r(F('HISTORY'),'Client since','Mar 2026'),r(S('CROSS'),'Delete client','',{danger:1,c:C.red})),
 phone('Tap Client notes: write',{i:S('BOOK'),t:'Client notes',c:C.mas,a:'Save'},text('Prefers later times.<br>Sore left shoulder from carrying boxes.|',{s:'font-size:19px;line-height:1.5'}),kb)],
//@ A voucher
['A voucher',
 phone('Voucher',{i:F('TICKET'),t:'EXAMPLE10',c:C.mas},r(S('CHECK'),'Active','',{ctl:sw(true)}),r(F('COINS'),'Discount','10% off',{tap:1}),r(S('LOTUS'),'Treatment','All'),r(D('CALENDAR'),'Expires','31 Mar'),r(F('LIST'),'Uses','3 of 20'),r(L('PERSON'),'Uses per person','1'),r(S('MONEY'),'Saved','$30'),r(S('BOOK'),'Note','Spring offer'),r(F('CALENDAR'),'Appointments','3'),r(S('CROSS'),'Delete','',{danger:1,c:C.red})),
 phone('Type in the row',{i:F('TICKET'),t:'EXAMPLE10',c:C.mas,a:'Save'},r(S('CHECK'),'Active','',{ctl:sw(true)}),field(F('COINS'),'15','% off'),r(S('LOTUS'),'Treatment','All'),r(D('CALENDAR'),'Expires','31 Mar'),r(F('LIST'),'Uses','3 of 20'),r(L('PERSON'),'Uses per person','1'),pad)],
//@ Pages with one chart
['Pages with one chart open on it',
 phone('Massage › Takings',{i:F('COINS'),t:'Takings',c:C.mas},period('December'),()=>bars([200,340,280,160],['1–6','7–13','14–20','21–25'],{top:'$400',max:400,h:150}),r(F('COINS'),'Total','$980'),r(D('CALENDAR'),'Bookings','10'),r(L('PERSON'),'New clients','2'),r(F('CHART'),'Average','$98')),
 phone('JLauncher › Your use',{i:F('CHART'),t:'Your use',c:C.teal},period('This week'),()=>bars([22,31,18,40,12,0,0],['M','T','W','T','F','S','S'],{top:'45m',max:45,h:150}),r(F('CLOCK'),'Time','2h 3m'),r(F('CARDS'),'Pages opened','148'),r(G('CHECK_IN'),'Check-ins','5'),r(S('BOOK'),'Journal entries','3'))],
//@ A T3 inbox item
['A T3 inbox item',
 phone('Reply',{i:S('CHECK'),t:'Example update',c:C.amber},text('The new page is ready and tested. You can now sort the list by date.',{s:'padding-bottom:10px'}),r(S('WARNING'),'Needs you','1 thing'),r(S('BOOK'),'Full reply','3 parts',{tap:1}),r(IMG,'Pictures','2'),r('T3Compose.FILE','Files','1'),r(S('LAPTOP'),'Machine','PC'),compose('Reply')),
 phone('Full reply',{i:S('BOOK'),t:'Full reply',c:C.amber},text('<b>What changed</b><br>The list has a sort choice at the top. It remembers what you picked.<br><br><b>How it was checked</b><br>Opened on both phone sizes, with short and long lists.<br><br><b>Needs you</b><br>Choose whether new items go first or last.'),compose('Reply'))],
//@ A T3 update
['A T3 update',
 phone('Update',{i:F('PROGRESS'),t:'Example update',c:C.amber},r(F('PROGRESS'),'Progress','60%',{bar:60}),r(S('WARNING'),'Waiting on you','Approve'),r(S('BOOK'),'Summary',''),r(F('LIST'),'Steps','3 of 5',{tap:1}),r(T('CHIP'),'Workers','2'),r(S('LAPTOP'),'Machine','Mac'),r(F('CLOCK'),'Updated','4m ago'),r(S('CHAT'),'Open chat','')),
 phone('Steps',{i:F('LIST'),t:'Steps',c:C.amber},r(S('CHECK'),'Plan','Mon',{c:C.good}),r(S('CHECK'),'Build the page','Mon',{c:C.good}),r(S('CHECK'),'Build the list','Tue',{c:C.good}),r(F('CLOCK'),'Test on the phone','Now'),r('T3UsagePages.DOT','Install','',{c:C.grey,dim:1}))],
//@ Computer stats
['Computer stats',
 phone('One computer',{i:S('LAPTOP'),t:'PC',c:C.amber},r(T('CHIP'),'Processor','23%',{bar:23,tap:1}),r(T('GAUGE'),'Memory','61%',{bar:61}),r(T('THERMOMETER'),'Heat','54°'),r(T('DISK'),'Main disk','40% full',{bar:40}),label('Biggest programs'),r(S('DIAMOND'),'Browser','2.1 GB',{c:C.grey}),r(S('DIAMOND'),'Example app','1.4 GB',{c:C.grey}),r(S('DIAMOND'),'Drive','320 MB',{c:C.grey})),
 phone('Tap Processor',{i:T('CHIP'),t:'Processor',c:C.amber},period('Last 24 hours'),()=>line([12,10,9,8,10,14,30,42,38,55,61,40,35,48,66,52,30,24,20,23],[[0,'1 pm'],[.5,'1 am'],[1,'Now']],{max:100,top:'100%',h:160}),r(T('CHIP'),'Now','23%'),r(F('CHART'),'Usual','31%'),r(S('SUNRISE'),'Highest','66%'))],
//@ Newsletter, Run and Schedule
['Newsletter: Run and Schedule',
 phone('Run, while one is running',{i:F('PLAY'),t:'Run',c:C.coral},r(F('PROGRESS'),'Daily','45%',{bar:45}),r(F('BUBBLES'),'r/example','9 of 20'),r(F('CLOCK'),'Running for','6m'),r('TamaEditorIcons.STOP','Stop','',{danger:1,c:C.red}),label('When nothing is running'),r(F('DAILY'),'Run Daily',''),r(F('WEEKLY'),'Run Weekly',''),r(F('SLIDERS'),'Run Custom',''),r(F('HISTORY'),'Last run','Sent 7:02 am')),
 phone('Schedule',{i:F('CLOCK'),t:'Schedule',c:C.coral},r(ADD,'Add a run','',{add:1}),label('Daily'),r(F('DAILY'),'Repeat','Every day'),r(F('CLOCK'),'Time','7:00 am',{lvl:1,cls:'lvn'}),label('Weekly'),r(F('WEEKLY'),'Repeat','Every week'),r(D('CALENDAR'),'Day','Sunday',{lvl:1,cls:'lvn'}),r(F('CLOCK'),'Time','8:00 am',{lvl:1,cls:'lvn'}),label('Once'),r(F('PLAY'),'Daily','Tue 29, 6 pm'))],
//@ Newsletter, custom run and settings
['Newsletter: Custom run and settings',
 phone('Custom run, last step',{i:F('SLIDERS'),t:'Custom run',c:C.coral,a:'3 / 3'},r(F('PLAY'),'Run',''),label('Summary'),r(F('BUBBLES'),'Subreddits','6'),r(F('LIST'),'Posts','10'),r(F('PROGRESS'),'Sort','Top'),r(S('CHAT'),'Comments','20'),r(IMG,'Images','On'),r(S('BOOK'),'Send to Kindle','',{ctl:sw(true)})),
 phone('Newsletter settings',{i:S('GEAR'),t:'Daily',c:C.coral},label('Posts'),r(F('LIST'),'Posts each','10'),r(F('PROGRESS'),'Sort','Top'),r(IMG,'Skip image posts','',{ctl:sw(false)}),label('Comments'),r(S('CHAT'),'Comments each','20'),r(F('CARDS'),'Depth','3'),label('Subreddits'),r(F('BUBBLES'),'r/example','Custom'),r(F('BUBBLES'),'r/sample','Default'))],
//@ Settings, switches and choices
['Settings: switches and choices',
 phone('Tap a switch: on or off',{i:S('HOME'),t:'Home screen',c:C.teal},r(F('CARDS'),'Layout','Assistant'),r(G('APPS'),'Apps per page','6'),r(F('CLOCK'),'Clock','On'),r(S('MOOD'),'Assistant face','',{ctl:sw(true),tap:1}),r(F('SLIDERS'),'Size','Medium',{lvl:1,cls:'lvn'}),r(S('CHAT'),'Unread badge','Dot',{lvl:1,cls:'lvn'}),r('AppIcons.PARTLY','Weather','',{ctl:sw(true)}),r(S('SCREEN'),'Screen time','',{ctl:sw(false)}),r(S('SLEEP'),'Theme','Dark'),r(F('LIST'),'Text size','Normal')),
 phone('Tap a choice: pick below it',{i:S('HOME'),t:'Home screen',c:C.teal},r(F('CARDS'),'Layout','Assistant'),r(G('APPS'),'Apps per page','6'),r(F('CLOCK'),'Clock','On'),r(S('MOOD'),'Assistant face','',{ctl:sw(true)}),r(F('SLIDERS'),'Size','Medium',{lvl:1,cls:'lvn'}),...['Small','Medium','Large','Extra large'].map(n=>r(n=='Medium'?S('CHECK'):'',n,'',{lvl:2,cls:'lvn s pick'})),r(S('CHAT'),'Unread badge','Dot',{lvl:1,cls:'lvn'}))],
//@ Settings, numbers and sliders
['Settings: numbers and sliders',
 phone('Tap a number: − and +',{i:S('MONEY'),t:'Money',c:C.teal},r(S('MONEY'),'Weekly limit','$150'),()=>`<div class="step"><b>−</b><em>$150</em><b>+</b></div>`,r(F('PROGRESS'),'Carry over','',{ctl:sw(true),lvl:1,cls:'lvn'}),r(S('HOME'),'Show on Home','',{ctl:sw(true),lvl:1,cls:'lvn'}),r(S('CHECK'),'Essentials','Automatic'),r(L('BAG'),'Hidden shops','2'),r(L('TAG'),'Hidden categories','None'),text('Tap $150 itself to type a number.',{s:'opacity:.75;padding-top:22px;text-align:center'})),
 phone('A slider opens below its row',{i:S('MOOD'),t:'Mood',c:C.lav},r(S('CHAT'),'Question','How was today?'),r(PAL,'Colour','Purple'),r(S('SUN'),'Brightness','70%',{lvl:1,cls:'lvn'}),()=>`<div class="sl"><div><u style="width:70%;background:${cur}"></u><i style="left:70%;background:${cur}"></i></div></div>`,label('Check-in'),r(G('CHECK_IN'),'In daily check-in','',{ctl:sw(true)}),label('Faces'),r(S('LOOP'),'Invert faces','',{ctl:sw(false)}),r(F('LIST'),'Face labels','Default'))],
//@ Settings, text and times
['Settings: text and times',
 phone('Text: type in the row',{i:ADD,t:'New stat',c:C.pink,a:'Add'},field(S('BOOK'),'Stretching'),r(S('CHAT'),'Question','How was today?'),r(PAL,'Colour','Pink'),r(G('CHECK_IN'),'In daily check-in','',{ctl:sw(true)}),r(S('CAPSULE'),'Medicine','',{ctl:sw(false)}),kb),
 phone('Time: the wheels, as now',{i:G('CHECK_IN'),t:'Check-in',c:C.teal},r(G('CHECK_IN'),'Daily check-in','',{ctl:sw(true)}),r(F('CLOCK'),'Time','9:00 pm',{lvl:1,cls:'lvn'}),r(F('LIST'),'Asks about','5 stats',{lvl:1,cls:'lvn'}),r(F('HISTORY'),'Missed days','',{ctl:sw(true),lvl:1,cls:'lvn'}),()=>sheet('SMALL_SMILE',C.grey,'Time',`<div class="wheel"><div><p>8</p><p>9</p><p>10</p></div><div><p>55</p><p>00</p><p>05</p></div><div><p>am</p><p>pm</p><p>&nbsp;</p></div></div>`+btns(['Cancel'],['OK',C.teal])))],
//@ Lockdown
['Lockdown',
 phone('Lockdown',{i:S('LOCK'),t:'Lockdown',c:C.per},r(S('LOCK'),'On now','until 7:00 am',{vc:C.per}),r(S('PAUSE'),'Take a break','2 left'),label('Rules'),r(D('CALENDAR'),'Schedules','1'),r(G('APPS'),'Apps and websites','12'),r(F('PROGRESS'),'App limits','3'),r(L('PIN'),'Places','None'),r(S('LOCK'),'Ending early','Locked',{dim:1}),r(S('LAPTOP'),'Devices','Mac, TV')),
 phone('Apps and websites',{i:G('APPS'),t:'Apps and websites',c:C.per},()=>`<div class="row">${icon(F('SEARCH'),cur)}<div class="nm" style="color:#aaa;border-bottom:1px solid ${cur}">Search or add a site</div></div>`,label('Blocked · 3'),r('','Videos','',devs([1,1,1])),r('','Social','',devs([1,1,0])),r('','News','',devs([1,0,0])),label('Not blocked'),r('','Maps','',devs([])),r('','Notes','',devs([])),r('','Camera','',devs([])))],
//@ Hidden rows, and what a setting does
['Hidden rows, and what a setting does',
 phone('Hidden',{i:'TamaEditorIcons.EYE_HIDDEN',t:'Hidden',c:C.teal},r('TamaEditorIcons.UNDO','Restore all','',{add:1}),label('Screen time'),r(F('CLOCK'),'Timeline','Restore',{c:C.usage}),r(G('LISTS'),'By weekday','Restore',{c:C.usage}),label('Social'),r(S('STEPS'),'Routes','Restore')),
 phone('Hold a setting: what it does',{i:G('GESTURES'),t:'Gestures',c:C.teal},r(G('GESTURES'),'Swipe left','Projects'),r(G('GESTURES'),'Swipe right','Stats'),r(F('LIST'),'Swipe down','Search'),r(S('LOCK'),'Double tap to lock','',{ctl:sw(true)}),r(S('HOME'),'Home on Home','Where I was'),()=>sheet('SMALL_SMILE',C.grey,'Double tap to lock',`<div style="font-size:16px;line-height:1.4">Locks the screen when you double tap an empty area of Home.</div>`+btns(['OK',C.teal])))],
//@ Meowfia and Tama
['Meowfia and Tama',
 phone('Meowfia role',{i:'ProjectArt.CAT',t:'Example role',c:C.mag},()=>`<div class="art"><div style="width:120px;height:120px;background:#2a1220">${icon('ProjectArt.CAT',C.mag,84)}</div></div>`,text('At night, choose a player and learn their team.',{s:'padding-bottom:8px'}),r(L('PERSON'),'Team','Example team'),r(S('SLEEP'),'Acts at night','First'),r(T('CHIP'),'In the simulator',''),r(S('CHAT'),'At a text table','')),
 phone('Tama encyclopedia',{i:'ProjectArt.EGG',t:'Example pet',c:C.olive},()=>`<div class="art"><div style="width:150px;height:92px;background:#c5cfa0">${icon('ProjectArt.EGG','#2c3318',66)}</div></div>`,r(F('PLAY'),'Animations','6'),r(F('LIST'),'Profile','8 facts'),r(F('HISTORY'),'Evolves from','Example egg'),r(F('PROGRESS'),'Evolves to','2 pets'),r(S('BOOK'),'Related','4'))],
//@ Newsletter reader
['Newsletter reader',
 phone('Contents',{i:S('BOOK'),t:'Daily, 24 Dec',c:C.coral},r(F('PLAY'),'Continue','42%',{bar:42}),label('Contents'),r(F('BUBBLES'),'r/example','8 posts'),r(S('CHECK'),'A long post','Read',{lvl:1,cls:'lvn s'}),r(S('BOOK'),'A second post','',{lvl:1,cls:'lvn s'}),r(S('BOOK'),'A third post','',{lvl:1,cls:'lvn s'}),r(F('BUBBLES'),'r/sample','6 posts'),r(F('BUBBLES'),'r/other','5 posts')),
 phone('Reading stays a page',{nohead:1,i:S('BOOK'),c:C.coral},text('A second post',{s:'padding-top:14px;font-size:23px;font-weight:600'}),text('This is where the words of the post go. They fill the page as they do now, with nothing around them.<br><br>Long reading is easier on a page than in rows, so only the contents become a list.',{s:'font-size:18px;line-height:1.55'}))],
]
