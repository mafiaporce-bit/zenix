import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
const entry=html.slice(html.indexOf('function openGmailSearch('),html.indexOf("$('sendBtn').onclick = () => sendText("));
function harness({android=true,locked='false',hidden=false}={}){
  const launches=[],watches=[],notices=[];
  const controls={gmailSearchBtn:{},gmailTasksBtn:{},input:{value:'untouched'}};
  const js=runInNewContext(entry+'\nsendText',{handlePrivateMemory:()=>false,
    document:{hidden},IS_APP:android,Native:{isLocked:()=>locked,openGmailSearch:q=>launches.push(q),openGmailWatch:(...args)=>watches.push(args)},
    toast:m=>notices.push(m),$:(id)=>controls[id],autoGrow(){},updSend(){},
    parseFollowup(){throw Error('Gmail command leaked into normal Chat pipeline')},
  });
  return {js,launches,watches,notices,controls};
}
test('explicit Gmail search opens only the native panel; not chat or a model',async()=>{
  const c=harness();
  await c.js('Search Gmail: from:school@example.com newer_than:7d');
  await c.js('check Gmail for ambulance roster');
  assert.deepEqual(c.launches,['from:school@example.com newer_than:7d','ambulance roster']);
  c.controls.gmailSearchBtn.onclick();
  assert.equal(c.launches.at(-1),'');
});
test('locked, hidden, browser, overlong requests cannot open the panel',async()=>{
  for (const opts of [{locked:'true'},{locked:'unknown'},{hidden:true},{android:false}]){
    const c=harness(opts);
    await c.js('Search Gmail: test');
    assert.equal(c.launches.length,0);
    if(opts.android===false) assert.equal(c.controls.gmailSearchBtn.hidden,true);
  }
  const c=harness();
  await c.js('Search Gmail: '+'x'.repeat(301));
  assert.equal(c.launches.length,0);
  assert.match(c.notices[0],/300/);
});
test('Gmail source only builds read-only fixed-host HTTP GET requests and never exposes mail to JavaScript',()=>{
  const manifest=readFileSync(new URL('../app/src/main/AndroidManifest.xml',import.meta.url),'utf8');
  const kt=readFileSync(new URL('../app/src/main/java/com/jpsums/zenix/GmailActivity.kt',import.meta.url),'utf8');
  assert.match(manifest, /android:name="\.GmailActivity" android:exported="false"/);
  const watch=readFileSync(new URL('../app/src/main/java/com/jpsums/zenix/GmailReplyWatch.kt',import.meta.url),'utf8');
  assert.deepEqual([...(kt+watch).matchAll(/https:\/\/www\.googleapis\.com\/auth\/[^"]+/g)].map(m=>m[0]), ['https://www.googleapis.com/auth/gmail.readonly']);
  assert.match(kt,/host\("gmail\.googleapis\.com"\)/);
  assert.match(kt,/\.url\(url\)\.header\("Authorization", "Bearer .*"\)\.get\(\)/);
  assert.match(kt,/\.followRedirects\(false\)\.followSslRedirects\(false\)/);
  assert.match(kt,/addQueryParameter\("format", "metadata"\)/);
  assert.doesNotMatch(kt,/evaluateJavascript|JavascriptInterface|requestOfflineAccess|SharedPreferences/);
});
test('natural watch chat request prefills a keyword and exact date spec without arming a job',async()=>{
  const c=harness();
  await c.js('Watch for a reply from the school until Friday.');
  await c.js('Can you watch for a response from office@example.com for 3 days?');
  await c.js('Keep an eye out for a reply from Bin Fadel through 2026-12-02');
  await c.js('Watch for a reply from clinical training');
  assert.deepEqual(c.watches,[
    ['watch','school','friday'],['watch','{from:office@example.com to:office@example.com}','days:3'],
    ['watch','Bin Fadel','2026-12-02'],['watch','clinical training','']
  ]);
  assert.equal(c.launches.length,0);
});
test('unrecognized deadline or missing target fails locally before any action',async()=>{
  const c=harness();
  for (const command of ['Watch for a reply from the school until next year',
    'Watch for a reply from the school for 8 days','Watch for a reply until Friday','Watch for a reply from']) await c.js(command);
  assert.equal(c.notices.length,4);
  assert.equal(c.watches.length,0);
});
test('Active tasks and reply watches require an unlocked Android foreground',async()=>{
  const c=harness();
  await c.js('Show my active tasks');
  c.controls.gmailTasksBtn.onclick();
  assert.deepEqual(c.watches,[['tasks','',''],['tasks','','']]);
  for (const opts of [{android:false},{hidden:true},{locked:'true'}]){
    const gated=harness(opts);
    await gated.js('Watch for a reply from the school until Friday.');
    gated.controls.gmailTasksBtn.onclick();
    assert.equal(gated.watches.length,0);
  }
});
test('mail questions open the consented local reply search, not a cloud model',async()=>{
  const c=harness();
  await c.js('Did the school reply?');
  await c.js('Find email from school@example.com');
  assert.deepEqual(c.watches,[['answer','school',''],['answer','from:school@example.com','']]);
  assert.equal(c.launches.length,0);
});
test('Gmail answer card is ephemeral and its mail text is not interpreted as markup',()=>{
  const preview=html.slice(html.indexOf('let gmailAnswerPreview'),html.indexOf('function renderChat(){'));
  assert.match(preview,/gmailAnswerPreview = null/);
  assert.match(preview,/text\.textContent/);
  assert.match(preview,/zenixClearGmailAnswer/);
  assert.doesNotMatch(preview,/addMsg|localStorage|store\.set|\.innerHTML|sendText/);
});
