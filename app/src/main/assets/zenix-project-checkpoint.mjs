// Explicit local checkpoints: no connector, conversation lookback or model.
const ZENIX_PROJECT_CHECKPOINT_KEY='zenix_project_checkpoint_v1';
const PROJECT_CHECKPOINT_LIMIT=40;
const checkpointNameKey=name=>name.trim().normalize('NFKC').replace(/\s+/gu,' ').toLowerCase();
const checkpointHelp='Try “Save checkpoint for MotionBox: Build = v4 on TV; Blocker = wrist tracking; Next = verify 10 shots” or “Where did I leave off with MotionBox?”';

export function parseProjectCheckpoint(text){
  const line=String(text).trim();
  let m=line.match(/^(?:where did i leave off (?:with|on)|show (?:the )?checkpoint for)\s+([^\r\n]+?)\s*[?!.]?$/iu);
  if(m) return {kind:'show',project:m[1]};
  if(/^(?:show|list) (?:my )?project checkpoints[?!.]?$/iu.test(line)) return {kind:'list'};
  m=line.match(/^forget (?:the )?checkpoint for\s+([^\r\n]+?)\s*[?!.]?$/iu);
  if(m) return {kind:'forget',project:m[1]};
  m=line.match(/^save (?:a )?checkpoint for\s+([^:\r\n]+):\s*build\s*=\s*(.+?)\s*;\s*blocker\s*=\s*(.+?)\s*;\s*next\s*=\s*(.+)$/iu);
  if(m) return {kind:'save',project:m[1],build:m[2],blocker:m[3],next:m[4]};
  if(/^(?:save (?:a )?checkpoint for|where did i leave off (?:with|on)|show (?:the )?checkpoint for|forget (?:the )?checkpoint for)\b/iu.test(line)) return {kind:'help'};
  return null;
}

function checkpointField(value, max){
  return typeof value === 'string' && value.trim().length>0 && value.trim().length<=max && !/[\p{Cc}\p{Cf}]/u.test(value);
}

function readProjectCheckpoints(storage){
  const raw=storage.getItem(ZENIX_PROJECT_CHECKPOINT_KEY);
  if(raw===null) return [];
  const rows=JSON.parse(raw);
  if(!Array.isArray(rows) || rows.length>PROJECT_CHECKPOINT_LIMIT) throw Error('Invalid checkpoint storage');
  const unique=new Set();
  for(const r of rows){
    if(!r || !checkpointField(r.project,80) || !checkpointField(r.build,240) || !checkpointField(r.blocker,240) ||
      !checkpointField(r.next,240) || unique.has(checkpointNameKey(r.project))) throw Error('Invalid checkpoint');
    unique.add(checkpointNameKey(r.project));
  }
  return rows;
}

export function runProjectCheckpoint(command, storage, notes=[]){
  if(!command) return null;
  if(command.kind==='help') return checkpointHelp;
  try{
    const rows=readProjectCheckpoints(storage);
    if(command.kind==='list') return rows.length?'Project checkpoints:\n'+rows.map(r=>'• '+r.project).join('\n'):'No project checkpoints saved.';
    if(!checkpointField(command.project,80)) return 'Enter a project name of 1–80 characters.';
    const project=command.project.trim(), key=checkpointNameKey(project);
    const old=rows.find(r=>checkpointNameKey(r.project)===key);
    if(command.kind==='show'){
      if(!old) return 'No checkpoint saved for '+project+'. '+checkpointHelp;
      const matching=Array.isArray(notes)?notes.filter(n=>n?.category==='project'&&typeof n.project==='string'&&checkpointNameKey(n.project)===key&&typeof n.text==='string').slice(-3):[];
      return `${old.project}\n\nLast build tested: ${old.build}\nCurrent blocker: ${old.blocker}\nNext verification: ${old.next}`+
        (matching.length?'\n\nSaved project decisions:\n'+matching.map(n=>'• '+n.text).join('\n'):'');
    }
    if(command.kind==='forget'){
      if(!old) return 'No checkpoint saved for '+project+'.';
      storage.setItem(ZENIX_PROJECT_CHECKPOINT_KEY,JSON.stringify(rows.filter(r=>r!==old)));
      return 'Forgot the checkpoint for '+old.project+'. Project memory notes are unchanged.';
    }
    if(command.kind!=='save') return null;
    if(![command.build,command.blocker,command.next].every(v=>checkpointField(v,240))) return 'Enter 1–240 characters in each checkpoint field.';
    if(!old && rows.length>=PROJECT_CHECKPOINT_LIMIT) return 'Checkpoint list is full. Forget an old checkpoint first.';
    const updated={project:old?.project||project,build:command.build.trim(),blocker:command.blocker.trim(),next:command.next.trim()};
    storage.setItem(ZENIX_PROJECT_CHECKPOINT_KEY,JSON.stringify([...rows.filter(r=>r!==old),updated]));
    return (old?'Updated':'Saved')+' the checkpoint for '+updated.project+'.';
  }catch{
    return 'Project checkpoint storage is unavailable or unreadable. No change was confirmed.';
  }
}
