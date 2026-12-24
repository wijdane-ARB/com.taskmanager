import test from 'node:test';
import assert from 'node:assert/strict';
import {request,revokeSession,ApiError} from '../src/api.ts';

test('authorized requests use bearer token without persistent credentials or caching',async()=>{
 let observed;
 const old=globalThis.fetch;
 globalThis.fetch=async (url,opts)=>{observed={url,opts};return new Response(JSON.stringify({success:true,data:[{id:'fixture'}]}),{status:200});};
 try { assert.deepEqual(await request('/teams','fixture-token'),[{id:'fixture'}]);assert.equal(observed.url,'/api/v1/teams');assert.equal(observed.opts.headers.Authorization,'Bearer fixture-token');assert.equal(observed.opts.credentials,'omit');assert.equal(observed.opts.cache,'no-store'); }
 finally {globalThis.fetch=old}
});
test('401 exposes no authentication internals',async()=>{
 const old=globalThis.fetch;
 globalThis.fetch=async()=>new Response(JSON.stringify({success:false,message:'private diagnostic'}),{status:401});
 try { await assert.rejects(request('/teams','expired'),e=>e instanceof ApiError&&e.status===401&&e.message==='Please sign in again.'); }
 finally {globalThis.fetch=old}
});
test('logout supports empty 204 response and never passes refresh token in URL',async()=>{
 const old=globalThis.fetch;
 globalThis.fetch=async (url,opts)=>{assert.equal(url,'/api/v1/auth/logout');assert.equal(opts.method,'POST');assert.deepEqual(JSON.parse(opts.body),{refreshToken:'fictional'});return new Response(null,{status:204});};
 try{await revokeSession('fictional')}finally{globalThis.fetch=old}
});


test('versioned review PATCH carries exact status and version; conflict is surfaced',async()=>{
 const old=globalThis.fetch;
 globalThis.fetch=async (url,opts)=>{
  assert.equal(url,'/api/v1/tasks/fixture');
  assert.equal(opts.method,'PATCH');
  assert.deepEqual(JSON.parse(opts.body),{status:'IN_REVIEW',version:7});
  return new Response(JSON.stringify({success:false,message:'Stale version'}),{status:409});
 };
 try{await assert.rejects(request('/tasks/fixture','fixture-token','PATCH',{status:'IN_REVIEW',version:7}),e=>e instanceof ApiError&&e.status===409)}
 finally{globalThis.fetch=old}
});
test('today query sends browser time zone while retaining bearer authentication',async()=>{
 const old=globalThis.fetch;
 globalThis.fetch=async (url,opts)=>{
  assert.equal(opts.headers['X-Timezone'],Intl.DateTimeFormat().resolvedOptions().timeZone);
  assert.equal(opts.headers.Authorization,'Bearer fixture-token');
  return new Response(JSON.stringify({success:true,data:{content:[]}}),{status:200});
 };
 try{await request('/tasks/today?teamId=fixture','fixture-token')}
 finally{globalThis.fetch=old}
});
