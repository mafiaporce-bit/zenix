import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const src=(name)=>readFileSync(new URL('../app/src/main/java/com/jpsums/zenix/'+name,import.meta.url),'utf8');
test('Gmail detail request fires only from explicit consent and uses an exact field mask',()=>{
  const s=src('GmailActivity.kt');
  const section=s.slice(s.indexOf('private fun confirmDetails('),s.indexOf('private fun openResponseDraft('));
  assert.match(section,/setPositiveButton\("Check preview"\)[\s\S]*?addPathSegment\(row.messageId\)[\s\S]*?"fields", "id,snippet"/);
  assert.match(section,/optString\("id"\) != row.messageId/);
  assert.doesNotMatch(section,/setResult|runJs|returnAnswer|contentResolver\.(insert|update)/);
  assert.match(section,/setPositiveButton\("Schedule reminder", null\)[\s\S]*?GmailDetailReminder\.schedule/);
});
test('only generic text is saved for explicitly scheduled Gmail-detail reminders',()=>{
  const s=src('GmailDetailReminder.kt');
  assert.match(s,/schedule\(c: Context, at: Long\)/);
  assert.match(s,/putExtra\("text", "Review your Gmail details\."\)/);
  assert.match(s,/ReminderStore\.save\(c, id, at, intent\)/);
  assert.doesNotMatch(s,/gmail\.googleapis\.com|HttpUrl|mailbox|sendMail/);
});
