export type Session = {accessToken:string; userId:string; displayName:string; refreshToken:string};
export type Edition = 'COLLABORATION'|'ENTERPRISE';
export type Team = {id:string; name:string; ownerId:string; memberCount:number; edition:Edition};
export type Invite = {id:string; teamId:string; teamName:string; invitedByDisplayName:string};
export type Overview = {active:number;completed:number;overdue:number;completedOnTime:number};
export type Project = {id:string; name:string; teamId:string; activeTaskCount:number};
export type Task = {id:string; title:string; status:string; version:number; dueDate?:string; priorityLevel?:string; assigneeName?:string; assigneeId?:string; description?:string};
export type Page<T> = {content:T[]; page?:{number:number;size:number;totalPages:number;totalElements:number}; totalPages?:number};
export type Member = {userId:string; displayName:string; isOwner:boolean};
export class ApiError extends Error { readonly status:number; constructor(status:number, message:string){super(message);this.status=status;} }
export async function request<T>(path:string,token?:string,method='GET',data?:unknown):Promise<T>{
  const res=await fetch('/api/v1'+path,{method,credentials:'omit',cache:'no-store',headers:{Accept:'application/json',...(token?{Authorization:'Bearer '+token}:{}),...(data!==undefined?{'Content-Type':'application/json'}:{})},...(data!==undefined?{body:JSON.stringify(data)}:{})});
  const body=await res.json().catch(()=>null);
  if(!res.ok||!body?.success)throw new ApiError(res.status,res.status===401?'Please sign in again.':(typeof body?.message==='string'?body.message:'Request failed. Try again.'));
  return body.data as T;
}

export async function revokeSession(refreshToken:string):Promise<void>{
 const res=await fetch('/api/v1/auth/logout',{method:'POST',credentials:'omit',cache:'no-store',headers:{'Content-Type':'application/json'},body:JSON.stringify({refreshToken})});
 if(!res.ok)throw new ApiError(res.status,'Server session could not be revoked.');
}
