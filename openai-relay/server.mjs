import http from 'node:http';
import { timingSafeEqual } from 'node:crypto';
import { pathToFileURL } from 'node:url';

const UPSTREAM='https://api.openai.com/v1/responses';
const LIMIT=16_384;
const statusMessages={
  400:'Enter one prompt of 1–4000 characters.',
  401:'Device token rejected. Check ZENIX OpenAI settings.',
  413:'Prompt request too large.',
  415:'Expected JSON.',
  429:'Request limit reached. Try again later.',
  502:'OpenAI did not return a usable answer. Check the configured model and API project.',
  503:'OpenAI is temporarily unavailable.',
  504:'The OpenAI request timed out.'
};
function response(res,status,data){
  if(res.destroyed || res.headersSent) return;
  const value=JSON.stringify(data);
  res.writeHead(status,{'Content-Type':'application/json; charset=utf-8','Cache-Control':'no-store',
    'X-Content-Type-Options':'nosniff','Content-Length':Buffer.byteLength(value)});
  res.end(value);
}
function failure(res,status){response(res,status,{error:statusMessages[status]??'Not found.'});}
function safeAuth(expected,provided){
  if(typeof provided!=='string' || provided.length>256) return false;
  const got=Buffer.from(provided);
  return expected.length===got.length && timingSafeEqual(expected,got);
}
async function jsonBody(req){
  if(req.headers['content-length'] && Number(req.headers['content-length'])>LIMIT)
    throw Object.assign(new Error(),{status:413});
  const parts=[];
  let size=0, over=false;
  for await (const part of req){
    size+=part.length;
    if(size>LIMIT) over=true;
    if(!over) parts.push(part);
    if(over) return null;
  }
  try{return JSON.parse(Buffer.concat(parts).toString('utf8'));}
  catch{return false;}
}
async function upstreamJson(up){
  if(!up.body) throw Error('empty response');
  const reader=up.body.getReader();
  const rows=[];
  let size=0;
  try {
    for(;;){
      const {value,done}=await reader.read(); if(done) break;
      size+=value.byteLength;
      if(size>256*1024){await reader.cancel(); throw Error('oversize response');}
      rows.push(Buffer.from(value));
    }
    return JSON.parse(Buffer.concat(rows).toString('utf8'));
  }finally{reader.releaseLock();}
}
export function createRelay({ apiKey, token, model, dayLimit=30, fetchImpl=fetch, now=Date.now }){
  if(typeof apiKey!=='string'||!apiKey.trim()||typeof token!=='string'||!/^[A-Za-z0-9_-]{32,128}$/.test(token)||
     typeof model!=='string'||!/^[-.a-zA-Z0-9_]{1,128}$/.test(model)||!Number.isInteger(dayLimit)||dayLimit<1||dayLimit>1000)
    throw Error('Configure OPENAI_API_KEY, ZENIX_DEVICE_TOKEN and OPENAI_MODEL; validate ZENIX_DAILY_LIMIT.');
  const expected=Buffer.from('Bearer '+token);
  let minute=0, minuteCalls=0, day=0, dailyCalls=0, inFlight=0;
  return http.createServer({requestTimeout:12000,headersTimeout:10000,keepAliveTimeout:5000},async(req,res)=>{
    if(req.method!=='POST'||req.url!=='/v1/zenix/ask') return failure(res,404);
    if(!safeAuth(expected,req.headers.authorization)) return failure(res,401);
    if(!/^application\/json(?:\s*;|$)/i.test(req.headers['content-type']??'')) return failure(res,415);
    let body;
    try { body=await jsonBody(req); } catch(e){return failure(res,e.status===413?413:400);}
    if(body===null) return failure(res,413);
    if(!body || typeof body!=='object' || Array.isArray(body) || Object.keys(body).length!==1 ||
        typeof body.prompt!=='string' || !body.prompt.trim() || body.prompt.trim().length>4000) return failure(res,400);
    const current=now(), m=Math.floor(current/60000), d=Math.floor(current/86400000);
    if(m!==minute){minute=m;minuteCalls=0;}
    if(d!==day){day=d;dailyCalls=0;}
    if(minuteCalls>=5 || dailyCalls>=dayLimit || inFlight>=2) return failure(res,429);
    ++minuteCalls; ++dailyCalls; ++inFlight;
    const clientCancel=new AbortController();
    res.once('close',()=>{if(!res.writableEnded)clientCancel.abort();});
    const timeout=AbortSignal.timeout(42000);
    try{
      const reply=await fetchImpl(UPSTREAM,{method:'POST',redirect:'error',
        signal:AbortSignal.any([clientCancel.signal,timeout]),
        headers:{'Authorization':'Bearer '+apiKey,'Content-Type':'application/json'},
        body:JSON.stringify({model, input:body.prompt.trim(), store:false, max_output_tokens:700})});
      if(!reply.ok){
        await reply.body?.cancel().catch(()=>{});
        return failure(res,reply.status===429||reply.status>=500?503:502);
      }
      const data=await upstreamJson(reply);
      const answer=Array.isArray(data.output)?data.output
        .filter(i=>i?.type==='message'&&i.role==='assistant')
        .flatMap(i=>Array.isArray(i.content)?i.content:[])
        .flatMap(c=>c?.type==='output_text'&&typeof c.text==='string'?[c.text]:
                   c?.type==='refusal'&&typeof c.refusal==='string'?[c.refusal]:[])
        .join('\n').trim():'';
      if(!answer || !['completed','incomplete'].includes(data.status)) return failure(res,502);
      response(res,200,{answer:answer.slice(0,14000),partial:data.status!=='completed'||answer.length>14000});
    }catch{return failure(res,timeout.aborted?504:502);}
    finally{--inFlight;}
  });
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
  try{
    const server=createRelay({apiKey:process.env.OPENAI_API_KEY,token:process.env.ZENIX_DEVICE_TOKEN,
      model:process.env.OPENAI_MODEL,dayLimit:Number(process.env.ZENIX_DAILY_LIMIT??30)});
    server.listen(Number(process.env.PORT??8787),process.env.HOST??'127.0.0.1',()=>console.log('ZENIX OpenAI relay listening.'));
  } catch(e){console.error(e.message);process.exitCode=1;}
}
