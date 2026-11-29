import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const kotlin='../app/src/main/java/com/jpsums/zenix/';
const read=name=>readFileSync(new URL(kotlin+name,import.meta.url),'utf8');
const watch=read('GmailReplyWatch.kt');
const panel=read('GmailActivity.kt');
test('deadline alerts require opt-in and background checking stays read-only',()=>{
  assert.match(panel,/final check finds no reply"[\s\S]*?isChecked = false/);
  assert.match(panel,/Start watch"\)[\s\S]*?deadlineOption\.isChecked[\s\S]*?ReplyWatchStore\.arm/);
  assert.match(watch,/val messages = GmailWatchApi\.thread\(client, token, w\.thread\)/);
  assert.match(watch,/GmailFollowupOutcome\.decide\(outcome, checkedFrom, w\.until, w\.deadlineFollowup\)/);
  assert.match(watch,/"check_failed" -> save\(c, w\.copy\(latestFailure = now\)\)/);
  assert.doesNotMatch(watch,/\.post\(RequestBody|startActivity\(/);
});
test('deadline drafts open the existing approval editor only after verified no reply',()=>{
  const draft=read('GmailFollowupDraft.kt');
  assert.match(draft,/w\.phase != "no_reply" \|\| w\.id != id/);
  assert.match(draft,/DraftApprovalActivity::class\.java/);
  assert.match(draft,/DraftApprovalRules\.simpleMailbox/);
  assert.doesNotMatch(draft,/ACTION_SEND|GmailWatchApi|notify\(/);
  assert.match(panel,/prepareFollowup\.visibility = if \(w\?\.phase == "no_reply"\)/);
});
