import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
const rota=html.slice(html.indexOf("let shiftPat ="),html.indexOf('const fmtS ='));
const helpers=html.slice(html.indexOf('function isShiftBriefRequest('),html.indexOf('  const draft = text.match(',html.indexOf('function isShiftBriefRequest(')));
function setup({pattern=null,changes=[],locked=false,hidden=false,android=true}={}){
  const calls=[],notices=[];
  const api=runInNewContext(rota+helpers+'throw Error("not routed"); }\n({sendText,shiftBriefPayload})',{
    store:{get:(key,fallback)=>key==='shiftpat'?pattern:key==='shiftex'?changes:fallback},
    document:{hidden},IS_APP:android,Native:{openShiftBriefing:q=>calls.push(JSON.parse(q)),isLocked:()=>String(locked)},
    toast:t=>notices.push(t),$:()=>({}),autoGrow(){},updSend(){},
  });
  return {...api,calls,notices};
}
test('typed Shift-day briefing opens private Android panel; missing rota stated explicitly',async()=>{
  const c=setup();
  await c.sendText('Give me my shift-day briefing.');
  assert.deepEqual(c.calls,[{rota:'missing',shifts:[]}]);
});
test('saved rota, current duty and next duty honor one-off cancellation',()=>{
  const now=new Date(2026,10,30,10);
  const c=setup({pattern:{kind:'weekly',days:[1,3,5],start:'08:00',end:'18:00'},
    changes:[{type:'off',date:'2026-12-02'}]});
  const result=c.shiftBriefPayload(now);
  assert.equal(result.rota,'saved');
  assert.equal(new Date(result.shifts[0].start).getDate(),30);
  assert.equal(new Date(result.shifts[1].start).getDate(),4);
});
test('invalid rota is not guessed, and locked, hidden and browser routes never open',async()=>{
  const bad=setup({pattern:{kind:'weekly',days:[1],start:'24:00',end:'18:00'}});
  assert.equal(bad.shiftBriefPayload().rota,'incomplete');
  for(const opts of [{locked:true},{hidden:true},{android:false}]){
    const c=setup(opts); await c.sendText('Shift briefing'); assert.equal(c.calls.length,0);
  }
});
