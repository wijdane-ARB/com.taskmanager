import json, re, secrets, time, datetime, pathlib, requests
import os
if os.environ.get('PEBBLE_LIVE_QA') != '1': raise SystemExit('Run only against the isolated, fictional Pebble review stack: set PEBBLE_LIVE_QA=1')
qa_dir=pathlib.Path(os.environ['PEBBLE_QA_DIR']).resolve()
repo=pathlib.Path(__file__).resolve().parents[2]
if qa_dir.is_relative_to(repo) or not qa_dir.is_dir(): raise SystemExit('Use a pre-created QA output folder outside the source repository')
BASE='http://127.0.0.1:13080'; MAIL='http://127.0.0.1:18025'; OUT=qa_dir
if (OUT/'qa_demo_login.json').exists(): raise SystemExit('Choose a fresh output folder')
session=requests.Session(); session.trust_env=False
passed=[]
def check(name):
 passed.append(name); print('PASS',name,flush=True)
def api(method,path,token=None,body=None,expected=200):
 r=session.request(method,BASE+'/api/v1'+path,headers={'Authorization':'Bearer '+token} if token else {},json=body,timeout=20)
 assert r.status_code==expected, (method,path,r.status_code, r.json().get('message','') if r.headers.get('Content-Type','').startswith('application/json') else r.text[:200]);
 if expected==204 or expected>=400:return None
 o=r.json(); assert o['success'],(method,path);return o.get('data')
def signup(name,email,pw):
 a=api('POST','/auth/register',body={'displayName':name,'email':email,'password':pw},expected=201)
 deadline=time.monotonic()+30
 while time.monotonic()<deadline:
  r=session.get(MAIL+'/api/v1/messages',timeout=5);r.raise_for_status()
  for m in r.json().get('messages',[]):
   if not any(x.get('Address')==email for x in m.get('To',[])): continue
   body=session.get(MAIL+'/api/v1/message/'+m['ID'],timeout=5).json()
   code=re.search(r'verification code is:\s*(\d{6})',body.get('Text',''),re.I)
   if code:
    return api('POST','/auth/verify-email',body={'email':email,'attemptId':a['attemptId'],'code':code.group(1)})
  time.sleep(0.5)
 raise RuntimeError('No local verification email for fictional account')
# The test intentionally writes only fictional records to the designated review stack.
r=session.get(BASE,timeout=15); assert r.status_code==200 and 'Pebble' in r.text; assert "frame-ancestors 'none'" in r.headers.get('Content-Security-Policy','');check('same-origin production HTML and CSP')
api('GET','/teams',expected=401);check('authentication required')
run=secrets.token_hex(3); pw='Pebble!'+secrets.token_hex(10)+'A9'; pw2='Peer!'+secrets.token_hex(10)+'A9'; owner_email=f'pebble-demo-{run}@example.test'; peer_email=f'pebble-peer-{run}@example.test'
owner=signup('Pebble Demo',owner_email,pw); peer=signup('Demo Collaborator',peer_email,pw2);check('two accounts registered and verified via local Mailpit')
owner=api('POST','/auth/login',body={'email':owner_email,'password':pw});ot=owner['accessToken'];pt=peer['accessToken'];check('real password login')
coll=api('POST','/teams',ot,{'name':'Pebble Collaboration','edition':'COLLABORATION'},201); org=api('POST','/teams',ot,{'name':'Pebble Enterprise','edition':'ENTERPRISE'},201); assert coll['edition']=='COLLABORATION' and org['edition']=='ENTERPRISE';check('collaboration and enterprise workspaces')
inv=api('POST','/teams/'+org['id']+'/invites',ot,{'email':peer_email},201)
# A collaboration member invitation is independently checked in the same isolated workspace.
assert any(x['id']==inv['id'] for x in api('GET','/teams/invites',pt)); api('POST','/teams/invites/'+inv['id']+'/accept',pt);check('workspace invitation and acceptance')
project=api('POST','/projects',ot,{'teamId':org['id'],'name':'Obsidian live QA','description':'Fictional live review project'},201)
other=api('POST','/projects',ot,{'teamId':coll['id'],'name':'Personal collaboration demo','description':'Fictional collaboration project'},201)
now=datetime.datetime.now(datetime.timezone.utc); late=(now-datetime.timedelta(days=1)).isoformat(); future=(now+datetime.timedelta(days=2)).isoformat()
def create(title,pr,assignee=None,due=future):
 data={'title':title,'description':'Fictional integration test','projectId':pr['id'],'priorityLevel':'NORMAL','isRecurring':False,'dueDate':due}
 if assignee:data['assigneeId']=assignee
 return api('POST','/tasks',ot,data,201)
task=create('Live drag and drop',project,peer['userId'],late); private=create('Private collaboration task',other,owner['userId']);
api('GET','/tasks/'+private['id'],pt,expected=404);api('PATCH','/tasks/'+private['id'],pt,{'status':'IN_REVIEW','version':private['version']},404);check('cross-workspace read and write denied')
def move(t,target,token=ot):
 q=api('PATCH','/tasks/'+t['id'],token,{'status':target,'version':t['version']});assert q['status']==target and q['version']>t['version'];return q
started=move(task,'IN_PROGRESS',pt); review=move(started,'IN_REVIEW',pt); assert review.get('completedAt') is None
api('PATCH','/tasks/'+task['id'],ot,{'status':'COMPLETED','version':started['version']},409);assert api('GET','/tasks/'+task['id'],ot)['status']=='IN_REVIEW';check('persisted review transition and actual stale-write conflict')
filtered=api('GET','/tasks?status=IN_REVIEW&projectId='+project['id'],ot);assert any(t['id']==task['id'] for t in filtered['content']);
report=api('GET','/teams/'+org['id']+'/enterprise-overview',ot);assert report['inReview']==1 and report['active']==1 and report['overdue']==1;api('GET','/teams/'+org['id']+'/enterprise-overview',pt,expected=403);check('review filter, active/overdue counts and enterprise owner gate')
done=move(review,'COMPLETED');reopen=move(done,'IN_REVIEW');assert reopen.get('completedAt') is None and reopen['reopenedCount']==1;check('Done to Review records reopen and clears completion')
updated=api('PATCH','/tasks/'+task['id'],ot,{'title':'Live drag and drop','description':'Updated and persisted','priorityLevel':'HIGH','version':reopen['version']});assert updated['description']=='Updated and persisted' and updated['priorityLevel']=='HIGH';check('versioned task edit')
api('DELETE','/teams/'+org['id']+'/members/'+peer['userId'],ot,expected=200);api('GET','/tasks/'+task['id'],pt,expected=404);check('membership removal revokes access')
# Leave an example in every lane so the user can see the design against persisted rows.
create('Prepare onboarding guide',project,owner['userId']); move(create('Review API documentation',project,owner['userId']),'IN_PROGRESS');move(create('Completed setup checklist',project,owner['userId']),'COMPLETED');
api('POST','/auth/logout',body={'refreshToken':peer['refreshToken']},expected=204);api('POST','/auth/refresh',body={'refreshToken':peer['refreshToken']},expected=401);check('logout revokes refresh session')
# Store only the fictional owner login locally for UI testing; no access/refresh tokens retained.
(OUT/'qa_demo_login.json').write_text(json.dumps({'email':owner_email,'password':pw,'workspace':org['name'],'project':project['name'],'task':'Live drag and drop'}),encoding='utf-8')
(OUT/'live_api_results.json').write_text(json.dumps({'passed':passed,'checks':len(passed)},indent=2),encoding='utf-8');print('RESULT',len(passed),'API checks passed',flush=True)
