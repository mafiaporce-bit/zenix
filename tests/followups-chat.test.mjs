import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {parseFollowup,runFollowup} from '../app/src/main/assets/zenix-followups.mjs';
const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
test('the embedded helpers match the tested module',()=>{
  const body=readFileSync(new URL('../app/src/main/assets/zenix-followups.mjs',import.meta.url),'utf8');
  assert.ok(html.includes(body.replaceAll('export function ', 'function ')));
});
const parseWatch=html.slice(html.indexOf('function gmailAnswerCommand('),html.indexOf('function launchGmailWatch('));
const entry=parseWatch+html.slice(html.indexOf('async function sendText('),html.indexOf("$('sendBtn').onclick = () => sendText("));
function chat(initial={}, locked=false){
  const history=[]; const input={value:''}; const notices=[];
  const scope={handlePrivateMemory:()=>false,parseFollowup,runFollowup,document:{hidden:false},IS_APP:locked,Native:{isLocked:()=>String(locked)},toast:m=>notices.push(m),chatTyping:false,chatTypingTimer:0,settings:{chatVoice:false},stopTyping(){},clearTimeout(){},setTimeout(){return 1},renderChat(){},addMsg:(who,text,options)=>history.push({who,text,...options}),$:()=>input,autoGrow(){},updSend(){},store:{get(k,f){return initial[k]??f},set(k,v){initial[k]=JSON.parse(JSON.stringify(v));return true}},wantOffline(){throw Error('follow-ups must not reach the brain')},history,notices};
  scope.send=runInNewContext(entry+'\nsendText',scope);
  return scope;
}
test('real typed Chat entry handles a follow-up without selecting a model',async()=>{
  const storage={}; const first=chat(storage);
  await first.send('Follow up: ZENIX: test offline speech');
  assert.match(first.history.at(-1).text,/Saved follow-up #1/);
  assert.ok(first.history.every(row=>row.localOnly));
  const reopened=chat(storage);
  await reopened.send('Show my follow-ups');
  assert.match(reopened.history.at(-1).text,/test offline speech/);
  await reopened.send('Complete follow-up 1');
  await reopened.send('Show my follow-ups');
  assert.equal(reopened.history.at(-1).text,'No open follow-ups.');
});
test('locked Chat entry does not log or read the follow-up',async()=>{
  const c=chat({},true);
  await c.send('Show my follow-ups');
  assert.equal(c.history.length,0);
  assert.match(c.notices[0],/Unlock/);
});
test('local rows never enter the recent chat sent to cloud providers',()=>{
  const start=html.indexOf('function recentChatText(){');
  const end=html.indexOf('\n}',start)+2;
  const recent=runInNewContext(html.slice(start,end)+'\nrecentChatText', {history:[
    {who:'user',text:'ORDINARY_CHAT'},
    {who:'user',text:'PRIVATE_FOLLOWUP',localOnly:true},
    {who:'ai',text:'PRIVATE_RESULT',localOnly:true},
  ]});
  assert.match(recent(),/ORDINARY_CHAT/);
  assert.doesNotMatch(recent(),/PRIVATE/);
});
