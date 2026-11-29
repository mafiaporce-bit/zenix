import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {parsePrivateMemory,runPrivateMemory} from '../app/src/main/assets/zenix-private-memory.mjs';
const makeArea=()=>({value:null,getItem(){return this.value;},setItem(_k,value){this.value=value;}});
const call=(p,s,text,now)=>runPrivateMemory(parsePrivateMemory(text),p,s,now);
test('three classes use separate retention and stable ids',()=>{
  const p=makeArea(), s=makeArea();
  assert.match(call(p,s,'Remember preference: Short replies',100),/#1/);
  assert.match(call(p,s,'Remember project ZENIX: Read-only email',100),/#2/);
  assert.match(call(p,s,'Note for now: Test APK',100),/#T1/);
  assert.doesNotMatch(p.value,/Test APK/);
  assert.doesNotMatch(s.value,/Short replies/);
  assert.match(call(p,s,'Show my memories',100),/Standing preferences:\n#1 Short replies\n\nProject decisions:\n#2 ZENIX: Read-only email\n\nTemporary notes/);
  assert.doesNotMatch(call(p,s,'Show my memories',86400100),/Test APK/);
  assert.doesNotMatch(s.value,/Test APK/);
});
test('duplicates, corrections and forgetting are explicit and never recycle IDs',()=>{
  const p=makeArea(), s=makeArea();
  assert.match(call(p,s,'Remember preference: One'),/#1/);
  assert.match(call(p,s,'Remember preference: One'),/Already saved/);
  assert.match(call(p,s,'Correct memory #1: Two'),/Corrected/);
  assert.doesNotMatch(p.value,/One/);
  assert.match(call(p,s,'Forget memory 1'),/Forgot/);
  assert.doesNotMatch(p.value,/Two/);
  assert.match(call(p,s,'Remember preference: Three'),/#2/);
  assert.match(call(p,s,'Forget memory T1'),/not saved/);
});
test('invalid storage fails closed and normal requests are not recorded',()=>{
  const p=makeArea(),s=makeArea();
  assert.equal(parsePrivateMemory('What do you think about that?'),null);
  assert.equal(parsePrivateMemory('Forward this note'),null);
  assert.match(call(p,s,'Remember preference please'),/Try/);
  p.value='{"nextId":0,"entries":[]}';
  assert.match(call(p,s,'Remember preference: Keep me safe'),/unreadable/);
  assert.equal(p.value,'{"nextId":0,"entries":[]}');
});
test('embedded module matches tested module; refreshable note view bypasses model history and backups',()=>{
  const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
  const module=readFileSync(new URL('../app/src/main/assets/zenix-private-memory.mjs',import.meta.url),'utf8');
  assert.ok(html.includes(module.replaceAll('export function ', 'function ')));
  const start=html.indexOf('  if(handlePrivateMemory(text)) return;');
  assert.ok(start>html.indexOf('async function sendText(')&&start<html.indexOf('  chatTyping = true;',start));
  assert.match(html,/if\(document.hidden \|\| \(IS_APP && \(!Native.isLocked \|\| Native.isLocked\(\)!=='false'\)\)\)/);
  assert.match(html,/if\(k && k.startsWith\('zenix_'\) && k!==ZENIX_PRIVATE_MEMORY_KEY(?: && k!==ZENIX_PROJECT_CHECKPOINT_KEY)?\)/);
  assert.ok(html.includes(".filter(([k]) => /^zenix_[a-zA-Z0-9_]+$/.test(k) && k!==ZENIX_PRIVATE_MEMORY_KEY"));
});

test('actual Chat branch consumes private inputs before the model, lock screen and transcript', async()=>{
  const {runInNewContext}=await import('node:vm');
  const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
  const send=html.slice(html.indexOf('async function sendText('),html.indexOf("$('sendBtn').onclick = () => sendText("));
  const local=html.slice(html.indexOf('function handlePrivateMemory(text)'),html.indexOf('const privateMemoryDialog='));
  assert.match(local, /textContent=response/);
  assert.doesNotMatch(local, /innerHTML|addMsg|logEv|speak|fetch|convo/);
  const areas=[makeArea(),makeArea()];
  const notices=[];
  const els={input:{value:'abc'},zenixPrivateMemoryText:{textContent:''},zenixPrivateMemory:{
    showModal(){ this.open=true; },
  }};
  const scope={
    parseProjectCheckpoint:()=>null,parsePrivateMemory,runPrivateMemory,IS_APP:true,document:{hidden:true},Native:{isLocked:()=> 'false'},
    localStorage:areas[0],sessionStorage:areas[1],$:id=>els[id],
    toast:t=>notices.push(t),autoGrow(){},updSend(){},
    gmailWatchCommand(){ throw Error('Private memory must bypass subsequent Chat logic'); },
  };
  const sendText=runInNewContext(local+'\n'+send+'\nsendText',scope);
  await sendText('Remember project ZENIX: <keep local>');
  assert.equal(areas[0].value,null);
  assert.match(notices.at(-1),/unlock/i);
  scope.document.hidden=false;
  scope.Native.isLocked=()=> 'true';
  await sendText('Remember preference: not saved');
  assert.equal(areas[0].value,null);
  scope.Native.isLocked=()=> 'false';
  await sendText('Remember project ZENIX: <keep local>');
  assert.match(els.zenixPrivateMemoryText.textContent,/Saved project decision/);
  await sendText('Show my memories');
  assert.match(els.zenixPrivateMemoryText.textContent,/<keep local>/);
  await sendText('Forget memory #1');
  await sendText('Show my memories');
  assert.equal(els.zenixPrivateMemoryText.textContent,'No private memories saved.');
});
