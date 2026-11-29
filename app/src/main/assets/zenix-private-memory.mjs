// Explicit local memory. Never make a connector, assistant/model or network call here.
const PRIVATE_MEMORY_LIMIT=100;
const PRIVATE_MEMORY_TTL_MS=24*60*60*1000;
const ZENIX_PRIVATE_MEMORY_KEY='zenix_private_memory_v1';
const PRIVATE_MEMORY_INITIAL={nextId:1, entries:[]};

export function parsePrivateMemory(text){
  const s=String(text).trim();
  if(/^(?:show (?:me )?(?:my )?(?:private )?memories|show (?:my )?saved memory|list (?:my )?(?:private )?memory)[.?]?$/i.test(s)) return {kind:'list'};
  let m=s.match(/^(?:remember|save) (?:a )?(preference|standing preference):\s*([\s\S]*)$/i);
  if(m) return {kind:'save',category:'preference',text:m[2]};
  m=s.match(/^(?:remember|save) (?:a )?project\s+([^:\n]+):\s*([\s\S]*)$/i);
  if(m) return {kind:'save',category:'project',project:m[1],text:m[2]};
  m=s.match(/^(?:note for now|save temporary note):\s*([\s\S]*)$/i);
  if(m) return {kind:'save',category:'temporary',text:m[1]};
  m=s.match(/^(?:correct|edit) (?:private )?memory\s+#?(t?[1-9]\d{0,8})\s*:\s*([\s\S]*)$/i);
  if(m) return {kind:'correct',id:m[1].toUpperCase(),text:m[2]};
  m=s.match(/^forget (?:private )?memory\s+#?(t?[1-9]\d{0,8})[.!]?$/i);
  if(m) return {kind:'forget',id:m[1].toUpperCase()};
  if(/^(?:(?:remember|save) (?:a )?(?:(?:standing )?preference|project)\b|save temporary note\b|note for now\b|(?:correct|edit|forget) (?:private )?memory\b)/i.test(s)) return {kind:'help'};
  return null;
}

function privateMemoryClean(text){return typeof text==='string'?text.trim():'';}

function readPrivateMemory(area, temporary, now){
  const raw=area.getItem(ZENIX_PRIVATE_MEMORY_KEY);
  const input=raw===null?PRIVATE_MEMORY_INITIAL:JSON.parse(raw);
  if(!input || !Number.isSafeInteger(input.nextId) || input.nextId<1 || input.nextId>999999999 || !Array.isArray(input.entries) || input.entries.length>PRIVATE_MEMORY_LIMIT)
    throw new Error('Unrecognized memory storage');
  const ids=new Set();
  for(const e of input.entries){
    const id=e?.id;
    if(typeof id!=='string' || !(temporary?/^T[1-9]\d{0,8}$/:/^[1-9]\d{0,8}$/).test(id) ||
      Number(id.replace(/^T/,''))>=input.nextId || ids.has(id) || typeof e.text!=='string' || !e.text.trim() || e.text.length>500 ||
      !(temporary ? e.category==='temporary'&&Number.isFinite(e.expires) : ['preference','project'].includes(e.category)) ||
      (e.category==='project' && (typeof e.project!=='string' || !e.project.trim() || e.project.length>80)))
      throw new Error('Unrecognized memory entry');
    ids.add(id);
  }
  const entries=temporary?input.entries.filter(e=>e.expires>now):input.entries;
  return {nextId:input.nextId, entries, dirty:entries.length!==input.entries.length};
}
function writePrivateMemory(area, mem){
  area.setItem(ZENIX_PRIVATE_MEMORY_KEY,JSON.stringify({nextId:mem.nextId,entries:mem.entries}));
}
function formatPrivateMemoryList(records){
  return records.map(r=>`#${r.id} ${r.category==='project'?r.project+': ':''}${r.text}`).join('\n');
}

export function runPrivateMemory(command, permanent, session, now=Date.now()){
  if(!command) return null;
  if(command.kind==='help') return 'Try “Remember preference: Keep answers short”, “Remember project ZENIX: Keep email read-only”, “Note for now: Try the test build”, “Show my memories”, “Correct memory #1: Keep answers brief”, or “Forget memory #1”.';
  try {
    if(command.kind==='list'){
      const standing=readPrivateMemory(permanent,false,now), current=readPrivateMemory(session,true,now);
      if(current.dirty) writePrivateMemory(session,current);
      const preferences=standing.entries.filter(e=>e.category==='preference');
      const projects=standing.entries.filter(e=>e.category==='project');
      const sections=[['Standing preferences',preferences],['Project decisions',projects],['Temporary notes (this session, up to 24 hours)',current.entries]]
        .filter(([,rows])=>rows.length).map(([name,rows])=>name+':\n'+formatPrivateMemoryList(rows));
      return sections.join('\n\n')||'No private memories saved.';
    }
    const temporary=command.kind==='save'?command.category==='temporary':String(command.id).startsWith('T');
    const area=temporary?session:permanent;
    const data=readPrivateMemory(area,temporary,now);
    if(data.dirty) writePrivateMemory(area,data);
    if(command.kind==='correct'||command.kind==='forget'){
      const previous=data.entries.find(e=>e.id===command.id);
      if(!previous) return 'That private memory is not saved, or the temporary note expired.';
      if(command.kind==='forget'){
        data.entries=data.entries.filter(e=>e.id!==command.id);
        writePrivateMemory(area,data);
        return `Forgot memory #${command.id}.`;
      }
      const replacement=privateMemoryClean(command.text);
      if(!replacement||replacement.length>500) return 'Enter replacement text of 1–500 characters.';
      data.entries=data.entries.map(e=>e.id===command.id?{...e,text:replacement}:e);
      writePrivateMemory(area,data);
      return `Corrected memory #${command.id}.`;
    }
    if(command.kind!=='save'||!['preference','project','temporary'].includes(command.category)) return null;
    const text=privateMemoryClean(command.text), project=privateMemoryClean(command.project);
    if(!text||text.length>500) return 'Enter memory text of 1–500 characters.';
    if(command.category==='project'&&(!project||project.length>80)) return 'Enter a project name of 1–80 characters.';
    const duplicate=data.entries.find(e=>e.category===command.category&&e.text===text&&(e.project||'')===project);
    if(duplicate) return `Already saved as memory #${duplicate.id}.`;
    if(data.entries.length>=PRIVATE_MEMORY_LIMIT||data.nextId>=999999999) return 'This memory list is full. Forget an entry first.';
    const id=(temporary?'T':'')+data.nextId++;
    data.entries=[...data.entries,{id,category:command.category,text,...(project?{project}:{}),...(temporary?{expires:now+PRIVATE_MEMORY_TTL_MS}:{})}];
    writePrivateMemory(area,data);
    return temporary?`Saved temporary note #${id} for this session, up to 24 hours.`:`Saved ${command.category==='project'?'project decision':'standing preference'} #${id} on this device.`;
  } catch {
    return 'Private memory storage is unavailable or unreadable. No change was confirmed.';
  }
}
