import test from 'node:test';
import assert from 'node:assert/strict';
import {once} from 'node:events';
import {readFileSync} from 'node:fs';
import {runInNewContext} from 'node:vm';
import {createRelay} from '../openai-relay/server.mjs';

const token='sample-test-device-token-unused-12345';
function mockResponse(answer='hello',status='completed'){
  return Response.json({status,output:[
    {type:'reasoning',summary:[{text:'never expose this'}]},
    {type:'message',role:'assistant',content:[{type:'output_text',text:answer}]}
  ]});
}
async function serverFixture(t, options={}){
  const requests=[];
  const server=createRelay({apiKey:'fake-server-key',token,model:'test-model',
    fetchImpl:async(url,init)=>{
      requests.push({url,method:init.method,redirect:init.redirect,headers:init.headers,body:JSON.parse(init.body)});
      return options.response?.() ?? mockResponse();
    }, ...options});
  server.listen(0,'127.0.0.1');
  await once(server,'listening');
  t.after(()=>new Promise(done=>server.close(done)));
  const url='http://127.0.0.1:'+server.address().port+'/v1/zenix/ask';
  return {requests,send:(body,bearer=token)=>fetch(url,{method:'POST',
    headers:{authorization:'Bearer '+bearer,'content-type':'application/json'},body:JSON.stringify(body)})};
}
test('fixed direct Responses endpoint, only approved input, no tools or stored response',async t=>{
  const {send,requests}=await serverFixture(t);
  const res=await send({prompt:'  Test prompt  '});
  assert.equal(res.status,200);
  assert.deepEqual(await res.json(),{answer:'hello',partial:false});
  assert.equal(res.headers.get('cache-control'),'no-store');
  assert.deepEqual(requests,[{url:'https://api.openai.com/v1/responses',method:'POST',redirect:'error',
    headers:{Authorization:'Bearer fake-server-key','Content-Type':'application/json'},
    body:{model:'test-model',input:'Test prompt',store:false,max_output_tokens:700}}]);
});
test('authorization and schema failures never call OpenAI',async t=>{
  const {send,requests}=await serverFixture(t);
  assert.equal((await send({prompt:'one'},'wrong')).status,401);
  assert.equal((await send({prompt:'one',tools:['something']})).status,400);
  assert.equal((await send({prompt:'a'.repeat(4001)})).status,400);
  assert.equal((await send({prompt:'a'.repeat(20000)})).status,413);
  assert.equal(requests.length,0);
});
test('daily cap blocks additional requests, resets on next UTC day',async t=>{
  let current=Date.UTC(2026,10,29,23,59);
  const {send,requests}=await serverFixture(t,{dayLimit:1,now:()=>current});
  assert.equal((await send({prompt:'one'})).status,200);
  assert.equal((await send({prompt:'two'})).status,429);
  current+=60000;
  assert.equal((await send({prompt:'three'})).status,200);
  assert.equal(requests.length,2);
});
test('partial and failure are surfaced without leaking upstream messages',async t=>{
  let count=0;
  const {send}=await serverFixture(t,{response:()=>++count===1?mockResponse('partial','incomplete'):
    Response.json({error:'server private data'}, {status:401})});
  const part=await send({prompt:'one'});
  assert.deepEqual(await part.json(),{answer:'partial',partial:true});
  const failed=await send({prompt:'two'});
  assert.equal(failed.status,502);
  assert.doesNotMatch(await failed.text(),/server private data/);
});
const html=readFileSync(new URL('../app/src/main/assets/index.html',import.meta.url),'utf8');
test('actual Chat handler sends an exact prompt only to the native review screen',async()=>{
  const start=html.indexOf('async function sendText(text){'), end=html.indexOf('  const draft =',start);
  const partial=html.slice(start,end)+'}\nsendText';
  const requests=[];
  const ctx={IS_APP:true,document:{hidden:false},Native:{isLocked:()=> 'false',openOpenAiAsk:p=>requests.push(p)},
    toast(){},$:()=>({value:''}),autoGrow(){},updSend(){}};
  const ask=runInNewContext(partial,ctx);
  await ask('Ask OpenAI: Explain this result?');
  await ask('Connect OpenAI.');
  ctx.document.hidden=true; await ask('Ask GPT: private background');
  ctx.document.hidden=false;ctx.Native.isLocked=()=> 'true';await ask('Ask GPT: locked text');
  assert.deepEqual(requests,['Explain this result?','']);
});
