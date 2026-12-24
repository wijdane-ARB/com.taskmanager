export type Lane = 'todo' | 'progress' | 'review' | 'done';
export const lanes = [
  {id:'todo',label:'To do',status:'PENDING'},
  {id:'progress',label:'In progress',status:'IN_PROGRESS'},
  {id:'review',label:'In review',status:'IN_REVIEW'},
  {id:'done',label:'Done',status:'COMPLETED'}
] as const;
export function laneForStatus(status:string):Lane|null {
  if(status==='REOPENED')return 'todo';
  return lanes.find(l=>l.status===status)?.id??null;
}
export function moveStatus(status:string,lane:Lane):string|null {
  const current=laneForStatus(status);
  if(!current||current===lane)return null;
  // V34: the server records a reopen when moving Done to any active lane.
  return lanes.find(l=>l.id===lane)?.status??null;
}
export const priorityLabels:Record<string,string>={LOW:'Low',NORMAL:'Normal',HIGH:'High',URGENT:'Urgent'};
export function matchesTask(task:{title:string;description?:string|null;assigneeName?:string|null;priorityLevel?:string|null},query:string,priority:string){
  const q=query.trim().toLocaleLowerCase();
  return (priority==='all'||task.priorityLevel===priority) &&
    (!q||[task.title,task.description,task.assigneeName].some(v=>v?.toLocaleLowerCase().includes(q)));
}
export function isOverdue(task:{dueDate?:string|null;status:string},now=Date.now()){
  return !!task.dueDate && laneForStatus(task.status)!==null && task.status!=='COMPLETED' && Date.parse(task.dueDate)<now;
}
