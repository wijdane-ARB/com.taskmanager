export type Lane = 'todo' | 'progress' | 'done';
export const lanes = [{id:'todo',label:'To do'},{id:'progress',label:'In progress'},{id:'done',label:'Done'}] as const;
export function laneForStatus(status:string):Lane|null {
  if(status==='PENDING'||status==='REOPENED')return 'todo';
  if(status==='IN_PROGRESS')return 'progress';
  if(status==='COMPLETED')return 'done';
  return null;
}
export function moveStatus(status:string,lane:Lane):string|null {
  const current=laneForStatus(status);
  if(!current||current===lane)return null;
  // A completed task must be reopened first. The server maintains completion timestamps and reopen counters.
  if(current==='done')return lane==='todo'?'REOPENED':null;
  return lane==='todo'?'PENDING':lane==='progress'?'IN_PROGRESS':'COMPLETED';
}
