import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {parseProjectCheckpoint,runProjectCheckpoint} from '../app/src/main/assets/zenix-project-checkpoint.mjs';

const memoryArea=()=>({value:null,getItem(){return this.value;},setItem(_,v){this.value=v;}});
const call=(space,text,notes=[])=>runProjectCheckpoint(parseProjectCheckpoint(text),space,notes);
const first='Save checkpoint for MotionBox: Build = v4 on TV; Blocker = wrist tracking; Next = verify 10 shots';
test('named pickup renders all three saved fields and only exact project decisions',()=>{
  const p=memoryArea();
  assert.match(call(p,'Where did I leave off with MotionBox?'),/No checkpoint saved/);
  assert.equal(call(p,first),'Saved the checkpoint for MotionBox.');
  assert.match(call(p,'Where did I leave off with motionbox?',[{category:'project',project:'MOTIONBOX',text:'Use 16:9'},
    {category:'project',project:'ZENIX',text:'Do not show me'},{category:'temporary',project:'motionbox',text:'Do not show me either'}]),
    /MotionBox\n\nLast build tested: v4 on TV\nCurrent blocker: wrist tracking\nNext verification: verify 10 shots\n\nSaved project decisions:\n• Use 16:9$/);
});
test('case-insensitive update keeps one exact project, and forgetting does not affect other projects',()=>{
  const p=memoryArea();
  call(p,first);
  assert.match(call(p,'Save checkpoint for MOTIONBOX: Build = v5; Blocker = none; Next = HDMI test'),/Updated/);
  call(p,'Save checkpoint for ZENIX: Build = v2.98; Blocker = Android signing; Next = test watch');
  assert.match(call(p,'List project checkpoints'),/MotionBox\n• ZENIX/);
  assert.doesNotMatch(call(p,'Show checkpoint for MotionBox'),/wrist tracking/);
  assert.match(call(p,'Show checkpoint for MotionBox'),/v5/);
  call(p,'Forget checkpoint for MotionBox');
  assert.match(call(p,'List project checkpoints'),/• ZENIX$/);
  assert.match(call(p,'Where did I leave off with MotionBox?'),/No checkpoint saved/);
});
test('malformed save never overwrites an existing checkpoint or drops into model chat',()=>{
  const p=memoryArea();
  call(p,first);
  const before=p.value;
  assert.match(call(p,'Save checkpoint for MotionBox: Build = v7'),/Try/);
  assert.equal(p.value,before);
  assert.equal(parseProjectCheckpoint('Can you build a checkpoint into my game?'),null);
  p.value='bad';
  assert.match(call(p,first),/unreadable/);
  assert.equal(p.value,'bad');
});
test('app handler gates checkpoint before storage or model and renders as text',()=>{
  const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
  const body=readFileSync(new URL('../app/src/main/assets/zenix-project-checkpoint.mjs',import.meta.url),'utf8');
  assert.ok(html.includes(body.replaceAll('export function ','function ')));
  assert.match(html,/&& k!==ZENIX_PRIVATE_MEMORY_KEY && k!==ZENIX_PROJECT_CHECKPOINT_KEY/);
  const handler=html.slice(html.indexOf('function handlePrivateMemory(text)'),html.indexOf('const privateMemoryDialog='));
  assert.doesNotMatch(handler,/addMsg|innerHTML|fetch|logEv/);
  const p=memoryArea();
  const controls={input:{value:'abc'},zenixPrivateMemoryText:{textContent:''},zenixPrivateMemory:{showModal(){this.open=true;}}};
  const scope={parseProjectCheckpoint,runProjectCheckpoint,parsePrivateMemory(){throw Error('Wrong branch')},
    document:{hidden:false},IS_APP:true,Native:{isLocked:()=> 'true'},toast(){},$:id=>controls[id],
    autoGrow(){},updSend(){},localStorage:p,readPrivateMemory:()=>({entries:[]})};
  const run=runInNewContext(handler+'\nhandlePrivateMemory',scope);
  assert.equal(run(first),true);
  assert.equal(p.value,null);
  scope.Native.isLocked=()=> 'false';
  assert.equal(run(first),true);
  assert.notEqual(p.value,null);
  assert.equal(run('Where did I leave off with MotionBox?'),true);
  assert.match(controls.zenixPrivateMemoryText.textContent,/Next verification: verify 10 shots/);
});
