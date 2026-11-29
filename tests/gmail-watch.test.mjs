import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const base='../app/src/main/';
const text=(name)=>readFileSync(new URL(base+name,import.meta.url),'utf8');
const watch=text('java/com/jpsums/zenix/GmailReplyWatch.kt');
const panel=text('java/com/jpsums/zenix/GmailActivity.kt');
const manifest=text('AndroidManifest.xml');
test('only an explicit native watch confirmation arms the JobScheduler',()=>{
  assert.match(panel,/setPositiveButton\("Start watch"\)[\s\S]*?ReplyWatchStore\.arm\(/);
  assert.match(panel,/ReplyWatchStore\.cancel\(this\)/);
  assert.match(panel,/ReplyWatchStore\.cancelFor\(this, email\)/);
  assert.match(manifest,/name="\.GmailReplyJob" android:permission="android\.permission\.BIND_JOB_SERVICE"/);
  assert.match(watch,/setPeriodic\(INTERVAL\)\.setPersisted\(true\)/);
});
test('job uses the exact account and thread without starting an authorization UI or obtaining refresh credentials',()=>{
  assert.match(watch,/setAccount\(Account\(w\.account, "com\.google"\)\)/);
  assert.match(watch,/hasResolution\(\).*return "pause"/);
  assert.match(watch,/account\(client, token\)\.equals\(w\.account/);
  assert.match(watch,/addPathSegments\("threads"\)\.addPathSegment\(id\)/);
  assert.match(watch,/messages\(id,labelIds\)/);
  assert.doesNotMatch(watch,/startActivity\(|startIntentSender|requestOfflineAccess|evaluateJavascript|\.post\(RequestBody/);
});
test('watch state is local and stale jobs cannot alert after cancellation',()=>{
  assert.match(watch,/noBackupFilesDir/);
  assert.match(watch,/w\.id != id \|\| w\.phase != "active"/);
  assert.match(watch,/"found", "no_reply" -> \{[\s\S]*?save\(c, finished\)[\s\S]*?notify\(ALERT_ID, alert\)/);
  assert.match(watch,/VISIBILITY_SECRET/);
  assert.match(watch,/GmailFollowupOutcome\.eligibilityEnded\(now, w\.until, w\.deadlineFollowup\)/);
});
