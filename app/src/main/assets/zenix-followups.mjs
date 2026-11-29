// Local project handoffs. No model, network, native phone calls or background execution.
export function parseFollowup(input) {
  const text = String(input).trim();
  if (/^(?:show (?:my )?follow[- ]?ups|what am I waiting on)\??$/i.test(text)) return {kind:'list'};
  const add = text.match(/^follow[- ]?up:\s*([^:\n]+):\s*([^\n]+)$/i);
  if (add) return {kind:'add', project:add[1].trim(), next:add[2].trim()};
  const done = text.match(/^(?:finish|complete) follow[- ]?up\s+#?([1-9]\d{0,8})[.!]?$/i);
  if (done) return {kind:'done', id:Number(done[1])};
  if (/^(?:follow[- ]?up:|(?:finish|complete) follow[- ]?up\b)/i.test(text)) return {kind:'help'};
  return null;
}

export function runFollowup(command, storage, {privateMode=false}={}) {
  if (!command) return null;
  if (privateMode) return 'Unlock your phone and open ZENIX to use your follow-ups.';
  if (command.kind === 'help') return 'Try “Follow up: MotionBox: test tennis on the TV”, “Show my follow-ups”, or “Complete follow-up 1”.';
  const saved = storage.get('followups', {nextId:1, tasks:[]});
  if (!saved || !Number.isSafeInteger(saved.nextId) || saved.nextId < 1 || !Array.isArray(saved.tasks) || saved.tasks.some(t=>!t || !Number.isSafeInteger(t.id) || t.id >= saved.nextId || typeof t.project !== 'string' || typeof t.next !== 'string')) return 'Your follow-up list could not be read. Nothing changed.';
  if (command.kind === 'list') {
    const open = saved.tasks.filter(t=>!t.done);
    if (!open.length) return 'No open follow-ups.';
    const lines = open.slice(0,12).map(t=>`#${t.id} ${t.project}: ${t.next}`);
    return 'Open follow-ups:\n'+lines.join('\n')+(open.length>12?`\n${open.length-12} more. Complete a listed item to show the next one.`:'');
  }
  if (command.kind === 'done') {
    const row = saved.tasks.find(t=>t.id===command.id);
    if (!row) return 'I couldn’t find that follow-up. Say “Show my follow-ups” to see the numbers.';
    if (row.done) return `Follow-up #${row.id} was already complete.`;
    const updated = {...saved, tasks:saved.tasks.map(t=>t.id===row.id?{...t,done:true}:t)};
    return storage.set('followups',updated) ? `Marked follow-up #${row.id} complete: ${row.project}.` : 'I couldn’t save the change.';
  }
  if (command.kind !== 'add') return null;
  const {project,next}=command;
  if (!project || !next || project.length>60 || next.length>250) return 'Use a project name up to 60 characters and a next step up to 250.';
  const same=saved.tasks.find(t=>!t.done && t.project.toLowerCase()===project.toLowerCase() && t.next.toLowerCase()===next.toLowerCase());
  if (same) return `That’s already open as follow-up #${same.id}.`;
  if (saved.tasks.filter(t=>!t.done).length>=100 || saved.nextId>=999999999) return 'Your follow-up list is full. Complete an open item before adding another.';
  const row={id:saved.nextId,project,next,done:false};
  // Retain a bounded history without recycling command IDs.
  const closed=saved.tasks.filter(t=>t.done).slice(-100);
  const updated={nextId:row.id+1,tasks:[...closed,...saved.tasks.filter(t=>!t.done),row]};
  return storage.set('followups',updated) ? `Saved follow-up #${row.id}. ${project}: ${next}.` : 'I couldn’t save that follow-up.';
}
