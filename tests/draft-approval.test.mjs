import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const src=(path)=>readFileSync(new URL('../app/src/main/'+path,import.meta.url),'utf8');
const html=src('assets/index.html');
const native=src('java/com/jpsums/zenix/DraftApprovalActivity.kt');
const bridge=src('java/com/jpsums/zenix/ZenixBridge.kt');
test('draft entry handles exact commands before Chat accesses a model or saves a message',async()=>{
  const start=html.indexOf('async function sendText(text){');
  const end=html.indexOf('  const watch = gmailWatchCommand(text);',start);
  assert.ok(start>=0 && end>start);
  const invoked=[], notices=[];
  const ctx={IS_APP:true,Native:{openDraftReview(){},isLocked:()=> 'false'},document:{hidden:false},
    callNative:(...args)=>{invoked.push(args);return {ok:true}},toast:m=>notices.push(m),$:()=>({value:''}),autoGrow(){},updSend(){}};
  const send=runInNewContext(html.slice(start,end)+'\n}; sendText',ctx);
  await send('Draft an email'); await send('Prepare a calendar invite');
  ctx.Native.isLocked=()=> 'true'; await send('Draft an email');
  assert.deepEqual(invoked,[['openDraftReview','mail'],['openDraftReview','invite']]);
  assert.ok(notices.some(n=>n.includes('Unlock')));
});
// Merge note (v2.98 test branch): the typed "Draft an email" / "Prepare a calendar invite" commands use this review screen.
// The existing voice actions (compose_email opens the mail app filled in; add_calendar_event saves the event) were kept as they were.
test('review screen never sends or saves; existing voice email/calendar actions kept',()=>{
  assert.match(src('AndroidManifest.xml'),/name="\.DraftApprovalActivity" android:exported="false"/);
  assert.match(native,/filterTouchesWhenObscured = true/);
  assert.match(native,/approve\("Review email draft", "To: .+Subject:/);
  assert.match(native,/approve\("Review calendar invite", visible/);
  assert.match(native,/setPositiveButton\(confirm\)[\s\S]+Intent\.createChooser/);
  assert.doesNotMatch(native,/contentResolver\.(insert|update)|sendMail|sendMessage|writeCalendar/);
  assert.match(bridge,/fun openDraftReview\(kind: String\)[\s\S]+draftReview\(kind\)/);
  assert.match(bridge,/fun composeEmail\([\s\S]+Intent\.ACTION_SENDTO/);   // he still presses Send in his mail app
  assert.match(bridge,/fun addCalendarEvent\([\s\S]+CalendarContract\.Events\.CONTENT_URI/);
});
