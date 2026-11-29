import test from 'node:test';
import assert from 'node:assert/strict';
import {parseFollowup,runFollowup} from '../app/src/main/assets/zenix-followups.mjs';
const store=()=>({value:undefined,get(k,f){return this.value===undefined?f:JSON.parse(this.value)},set(k,v){this.value=JSON.stringify(v);return true}});
const exec=(s,input,options)=>runFollowup(parseFollowup(input),s,options);
test('explicit commands only, syntax help and no inference',()=>{
  assert.equal(parseFollowup('Can you follow up with my boss?'),null);
  assert.equal(parseFollowup('He wrote: Follow up: ZENIX: launch'),null);
  assert.match(exec(store(),'Follow up: ZENIX'),/Try/);
});
test('save, reload, list, close and duplicate handling',()=>{
  const s=store();
  assert.match(exec(s,'Follow up: ZENIX: test offline voice'),/Saved follow-up #1/);
  assert.match(exec(s,'Follow up: zenix: test offline voice'),/already open/);
  const reloaded=Object.assign(store(),{value:s.value});
  assert.match(exec(reloaded,'What am I waiting on?'),/ZENIX: test offline voice/);
  assert.match(exec(reloaded,'Complete follow-up 1'),/Marked follow-up #1 complete/);
  assert.match(exec(reloaded,'Complete follow-up 1'),/already complete/);
  assert.equal(exec(reloaded,'Show my follow-ups'),'No open follow-ups.');
});
test('writes that fail never report success',()=>{
  const s=store(); s.set=()=>false;
  assert.match(exec(s,'Follow up: ZENIX: test offline voice'),/couldn’t save/);
  assert.match(exec(s,'Complete follow-up 1'),/couldn’t find/);
});
test('private mode neither opens nor changes storage',()=>{
  const unavailable={get(){throw Error('unexpected read')},set(){throw Error('unexpected write')}};
  for(const command of ['Show my follow-ups','Follow up: ZENIX: test offline voice','Complete follow-up 1'])
    assert.match(exec(unavailable,command,{privateMode:true}),/Unlock/);
});
