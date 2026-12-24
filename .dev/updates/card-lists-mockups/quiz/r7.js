const HB={open:['hold_open','Open'],lock:['lock','Lock'],hide:['hide','Hide'],sel:['hold_select','Select'],set:['hold_settings','Settings']}
const PLc={i:L('PIN'),t:'Places',c:C.sky},q1=r(S('HOME'),'Home','Today',{c:C.good}),q2=r(S('BOOK'),'Library','Today',{c:C.sky}),q3=r(S('COFFEE'),'Corner cafe','Tue',{c:C.brown}),q4=r(S('SOCIAL'),'Example park','20 Dec',{c:C.good}),q5=r(S('MUSIC'),'Music hall','12 Dec',{c:C.pink}),q6=r(S('SLEEP'),'Studio','8 Dec',{c:C.sky})
const lk=(ic,n,left,c)=>()=>`<div style="opacity:.38">${r(ic,n,left,{c})()}</div>`
const q3l=lk(S('COFFEE'),'Corner cafe','1h',C.brown)
add('menu',PLc,q1,q2,()=>band([HB.open,HB.lock,HB.hide,HB.sel,HB.set]),q4,q5,q6)
add('lock-fade',PLc,q1,q2,q3l,q4,q5,q6)
add('lock-gone',PLc,q1,q2,q4,q5,q6)
const DY={i:F('CLOCK'),t:'Fri 25 Dec',c:C.sky}
const d1=r(S('SLEEP'),'Sleep','7h 40m'),d2=r(S('HOME'),'Home','8 am',{c:C.good}),d4=r(S('MUSIC'),'Music','3 pm',{c:C.pink}),d5=r(S('BOOK'),'Library','4 pm',{c:C.sky})
add('in-all',DY,d1,lk(S('HOME'),'Home','1h',C.good),lk(S('COFFEE'),'Corner cafe','1h',C.brown),d4,lk(S('BOOK'),'Library','1h',C.sky))
add('in-row',DY,d1,d2,r(S('COFFEE'),'Corner cafe','1 pm',{c:C.brown}),d4,d5)
add('len-add',PLc,q1,q2,()=>band([HB.open,['lock','2h'],HB.hide,HB.sel,HB.set]),q4,q5,q6)
add('len-pick',PLc,q1,q2,r(S('COFFEE'),'Corner cafe','Lock for',{c:C.brown,cls:'pick'}),...['1 hour','4 hours','Until tomorrow','1 week'].map(x=>r('',x,'',{lvl:1,cls:'lvn pick'})),q4)
