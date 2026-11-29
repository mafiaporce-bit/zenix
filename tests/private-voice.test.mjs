import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import assert from 'node:assert/strict';
import test from 'node:test';
const html = readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url), 'utf8');
const range = (start,end) => html.slice(html.indexOf(start),html.indexOf(end));
const js = range('function gmailWatchCommand(', 'function launchGmailWatch(') + range('/* One-shot, on-device voice command.', 'let wakeMedia = false;');
function fixture(){
  const calls=[]; const nodes={}; const window={}; const document={hidden:false,addEventListener(){}};
  const lock={value:false};
  const Native={isLocked:()=>String(lock.value), startPrivateVoice:()=>{calls.push('start');return '{"ok":true}'}, stopPrivateVoice:()=>calls.push('stop'), openCalendarAgenda:(mode,day)=>calls.push(['calendar',mode,day]), openDriveLookup:q=>calls.push(['drive',q])};
  runInNewContext(js,{window,document,IS_APP:true,Native,$:id=>nodes[id]??=(id==='vidRec'?{disabled:false}:{}),
    inVoiceChat:()=>false,dict:{on:false},vidStep:-1,off:{active:false},convo:null,connecting:false,wakePauseNow:()=>Promise.resolve(),
    wakeResumeLater(){}, toast:t=>calls.push(['toast',t]),setOrb:s=>calls.push(s),setTimeout:()=>1,clearTimeout(){},
    launchGmailWatch:r=>calls.push(['watch',r.mode,r.query,r.deadline]),openGmailSearch:q=>calls.push(['search',q])});
  return {calls,nodes,window,document,lock};
}
test('private voice listens locally and needs a separate review tap', async()=>{
  const f=fixture();
  await f.nodes.privateVoiceBtn.onclick();
  assert.ok(f.calls.includes('start'));
  assert.equal(f.calls.includes('listening'),false);
  f.window.zenixPrivateVoiceListening();
  f.window.zenixPrivateVoiceSpeech('Watch for a reply from the school until Friday',0.92);
  assert.equal(f.nodes.privateVoiceReview.hidden,false);
  assert.equal(f.calls.some(c=>Array.isArray(c)&&c[0]==='watch'),false);
  assert.doesNotMatch(f.nodes.privateVoiceNote.textContent,/school|Friday/i);
  f.nodes.privateVoiceReview.onclick();
  assert.deepEqual(f.calls.at(-1),['watch','watch','school','friday']);
});
test('locking before review discards the command', async()=>{
  const f=fixture();
  await f.nodes.privateVoiceBtn.onclick();
  f.window.zenixPrivateVoiceSpeech('search gmail for school',0.89);
  f.lock.value=true;
  f.nodes.privateVoiceReview.onclick();
  assert.equal(f.nodes.privateVoiceReview.hidden,true);
  assert.equal(f.calls.some(c=>Array.isArray(c)&&c[0]==='search'),false);
});
test('private voice does not pass unknown or uncertain input to a provider or a device action',async()=>{
  const f=fixture();
  for(const [phrase,conf] of [['send an email to the school',0.99],['show my active tasks',0.35]]){
    await f.nodes.privateVoiceBtn.onclick();
    f.window.zenixPrivateVoiceSpeech(phrase,conf);
    assert.equal(f.nodes.privateVoiceReview.hidden,true);
  }
  assert.equal(f.calls.some(c=>Array.isArray(c)),false);
});
test('background cancel blocks a late recognizer callback',async()=>{
  const f=fixture();
  await f.nodes.privateVoiceBtn.onclick();
  f.document.hidden = true;
  f.window.zenixPrivateVoiceDeactivate();
  f.window.zenixPrivateVoiceSpeech('show my active tasks',0.99);
  assert.equal(f.nodes.privateVoiceReview.hidden,true);
});

test('Calendar and Drive voice routes only open after review',{concurrency:false}, async()=>{
  const f=fixture();
  await f.nodes.privateVoiceBtn.onclick();
  f.window.zenixPrivateVoiceSpeech("What's on my calendar tomorrow?",0.94);
  assert.equal(f.calls.some(c=>Array.isArray(c)),false);
  f.nodes.privateVoiceReview.onclick();
  assert.deepEqual(f.calls.at(-1),['calendar','agenda',1]);
  await f.nodes.privateVoiceBtn.onclick();
  f.window.zenixPrivateVoiceSpeech('Find shift report in Drive',0.92);
  f.nodes.privateVoiceReview.onclick();
  assert.deepEqual(f.calls.at(-1),['drive','shift report']);
});
