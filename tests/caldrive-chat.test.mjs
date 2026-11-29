import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const src=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
const start=src.indexOf('async function sendText(text){');
const end=src.indexOf('  const watch = gmailWatchCommand(text);',start);
const target=src.slice(start,end)+'\n throw Error("not intercepted"); }\nsendText';
function setup({locked=false,hidden=false,android=true}={}){
  const calls=[],notices=[];
  const fn=runInNewContext(target,{document:{hidden}, IS_APP:android,Native:{isLocked:()=>String(locked),
    openCalendarAgenda:(...a)=>calls.push(['cal',...a]),openDriveLookup:q=>calls.push(['drive',q])},
    toast:m=>notices.push(m),$:()=>({}),autoGrow(){},updSend(){}});
  return {calls,notices,fn};
}
test('typed agenda, availability and Drive requests stay in native panels',async()=>{
  const c=setup();
  await c.fn("What's on my calendar tomorrow?");
  await c.fn("When am I free today?");
  await c.fn("Find EMS incident report in Drive");
  await c.fn("Search Google Drive: O'Brien");
  assert.deepEqual(c.calls,[['cal','agenda',1],['cal','free',0],['drive','EMS incident report'],['drive',"O'Brien"]]);
});
test('private requests refuse locked, non-Android, hidden or too-long input',async()=>{
  for(const opts of [{locked:true},{android:false},{hidden:true}]){
    const c=setup(opts);
    await c.fn("What's on my calendar tomorrow?");
    await c.fn("Search Drive: project");
    assert.equal(c.calls.length,0);
  }
  const c=setup();
  await c.fn('Search Drive: '+'x'.repeat(121));
  assert.equal(c.calls.length,0);
  assert.match(c.notices[0],/120/);
});
