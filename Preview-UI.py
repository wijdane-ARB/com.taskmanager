from http.server import ThreadingHTTPServer, SimpleHTTPRequestHandler
from pathlib import Path
import json, urllib.parse, uuid
ROOT=Path(__file__).resolve().parent/"frontend"/"dist"
USER="demo-owner"
def member(id,name,owner=False): return dict(userId=id,displayName=name,isOwner=owner)
teams=[dict(id="personal",name="Studio North",ownerId=USER,memberCount=3,edition="COLLABORATION"),dict(id="company",name="Atlas Technologies",ownerId=USER,memberCount=4,edition="ENTERPRISE")]
members={"personal":[member(USER,"Demo User",True),member("maya","Maya Chen"),member("leo","Leo Martin")],"company":[member(USER,"Demo User",True),member("sara","Sara Bennani"),member("omar","Omar Ali"),member("nina","Nina Park")]}
projects=[dict(id="launch",teamId="personal",name="Pebble launch",activeTaskCount=3),dict(id="study",teamId="personal",name="Study group",activeTaskCount=1),dict(id="delivery",teamId="company",name="Q1 product delivery",activeTaskCount=3),dict(id="security",teamId="company",name="Security review",activeTaskCount=1)]
def task(id,p,title,status,name,due=None,priority="NORMAL",description=""):
 team=next((x["teamId"] for x in projects if x["id"]==p),"")
 person=next((m for m in members.get(team,[]) if m["displayName"]==name),None)
 return dict(id=id,projectId=p,projectName=next((x["name"] for x in projects if x["id"]==p),""),title=title,status=status,assigneeName=name,assigneeId=person["userId"] if person else None,dueDate=due,version=0,priorityLevel=priority,description=description,isRecurring=False)
tasks=[task("t1","launch","Finalize landing page","PENDING","Maya Chen","2026-12-28T12:00:00Z"),task("t2","launch","Review design system","IN_PROGRESS","Leo Martin","2026-12-26T16:00:00Z"),task("t3","launch","Prepare launch checklist","PENDING","Demo User","2026-12-29T10:00:00Z"),task("t4","launch","Create project brief","COMPLETED","Demo User"),task("t5","study","Share revision notes","PENDING","Maya Chen"),task("t6","delivery","Prepare release candidate","PENDING","Sara Bennani","2026-12-29T12:00:00Z"),task("t7","delivery","Review API contracts","IN_PROGRESS","Omar Ali","2026-12-25T12:00:00Z"),task("t8","delivery","Validate deployment checklist","PENDING","Nina Park","2026-12-23T12:00:00Z"),task("t9","delivery","Agree sprint scope","COMPLETED","Demo User"),task("t10","security","Review access rules","PENDING","Omar Ali")]
# Fictional tasks exercise every lane of the integrated client.
tasks.extend([
 task("t11","launch","Validate the component library","IN_REVIEW","Maya Chen","2026-12-28T12:00:00Z","HIGH"),
 task("t12","launch","Test task status updates","IN_REVIEW","Leo Martin","2026-12-27T12:00:00Z","NORMAL"),
 task("t13","launch","Create responsive navigation","IN_PROGRESS","Demo User","2026-12-27T12:00:00Z","HIGH"),
 task("t14","launch","Define project scope","COMPLETED","Maya Chen","2026-12-22T12:00:00Z","LOW"),
 task("t15","launch","Prepare workspace onboarding","PENDING","Leo Martin","2026-12-30T12:00:00Z","LOW"),
 task("t16","delivery","Approve QA sign-off","IN_REVIEW","Nina Park","2026-12-28T12:00:00Z","URGENT"),
])
def page_rows(rows,p):
 q=urllib.parse.parse_qs(p.query)
 page=max(0,int(q.get("page",["0"])[0]));size=max(1,min(50,int(q.get("size",["20"])[0])))
 return dict(content=rows[page*size:(page+1)*size],page=dict(number=page,size=size,totalPages=(len(rows)+size-1)//size,totalElements=len(rows)))
class Handler(SimpleHTTPRequestHandler):
 def __init__(self,*a,**kw): super().__init__(*a,directory=str(ROOT),**kw)
 def log_message(self,*a): pass
 def reply(self,data=None,status=200,message=None):
  b=json.dumps({"success":status<400,"data":data,"message":message}).encode()
  self.send_response(status);self.send_header("Content-Type","application/json");self.send_header("Content-Length",str(len(b)));self.send_header("Cache-Control","no-store");self.end_headers();self.wfile.write(b)
 def do_GET(self):
  p=urllib.parse.urlsplit(self.path); path=p.path
  if path=="/":
   b=(ROOT/"index.html").read_text(encoding="utf-8").replace('<div id="root"></div>','<div style="background:#fff1c7;padding:8px 16px;text-align:center;font:600 13px system-ui">LOCAL INTERFACE PREVIEW · Fictional data only · Login: demo@example.test / preview-only · No real data is saved</div><div id="root"></div>').encode()
   self.send_response(200);self.send_header("Content-Type","text/html; charset=utf-8");self.send_header("Content-Length",str(len(b)));self.send_header("Cache-Control","no-store");self.end_headers();self.wfile.write(b);return
  if not path.startswith("/api/v1/"): return super().do_GET()
  if path=="/api/v1/teams":
   for t in teams:t["memberCount"]=len(members[t["id"]])
   return self.reply(teams)
  if path=="/api/v1/teams/invites":return self.reply([])
  if path.endswith("/members"):
   return self.reply(members.get(path.split("/")[-2],[]))
  if path.endswith("/enterprise-overview"):
   tid=path.split("/")[-2]
   if not any(t["id"]==tid and t["edition"]=="ENTERPRISE" for t in teams):return self.reply(None,403,"Enterprise preview only")
   rows=[t for t in tasks if any(x["id"]==t["projectId"] and x["teamId"]==tid for x in projects)]
   return self.reply(dict(active=sum(t["status"]!="COMPLETED" for t in rows),completed=sum(t["status"]=="COMPLETED" for t in rows),inReview=sum(t["status"]=="IN_REVIEW" for t in rows),overdue=sum(t["status"]!="COMPLETED" and bool(t["dueDate"]) and t["dueDate"]<"2026-12-24" for t in rows),completedOnTime=sum(t["status"]=="COMPLETED" for t in rows)))
  if path.endswith("/messages"):
   tid=path.split("/")[-2]
   return self.reply([dict(id="message-1",teamId=tid,senderId=USER,senderName="Demo User",content="Welcome to the fictional interface preview.",timestamp="2026-12-24T10:00:00Z")])
  if path in ("/api/v1/tasks/today","/api/v1/tasks/overdue"):
   tid=urllib.parse.parse_qs(p.query).get("teamId",[""])[0]
   rows=[t for t in tasks if t["assigneeId"]==USER and t["status"]!="COMPLETED" and t["dueDate"] and any(x["id"]==t["projectId"] and x["teamId"]==tid for x in projects)]
   rows=[t for t in rows if (t["dueDate"].startswith("2026-12-24") if path.endswith("/today") else t["dueDate"]<"2026-12-24")]
   return self.reply(page_rows(rows,p))
  if path=="/api/v1/projects":
   team=urllib.parse.parse_qs(p.query).get("teamId",[""])[0]
   for v in projects:v["activeTaskCount"]=sum(t["projectId"]==v["id"] and t["status"]!="COMPLETED" for t in tasks)
   return self.reply([x for x in projects if x["teamId"]==team])
  if path.startswith("/api/v1/tasks/project/"):
   pid=path.split("/")[-1]; tid=urllib.parse.parse_qs(p.query).get("teamId",[""])[0]; rows=[x for x in tasks if x["projectId"]==pid and any(v["id"]==pid and v["teamId"]==tid for v in projects)];return self.reply(page_rows(rows,p))
  return self.reply(None,404,"Not available in preview")
 def do_POST(self):
  p=urllib.parse.urlsplit(self.path).path
  try: data=json.loads(self.rfile.read(int(self.headers.get("Content-Length","0"))) or "{}")
  except Exception: return self.reply(None,400,"Invalid request")
  if p=="/api/v1/auth/login":
   if data.get("email")!="demo@example.test" or data.get("password")!="preview-only":return self.reply(None,401,"Use the fictional preview account")
   return self.reply(dict(accessToken="preview",refreshToken="preview",userId=USER,displayName="Demo User"))
  if p=="/api/v1/auth/logout":return self.reply()
  if p=="/api/v1/teams":
   id=uuid.uuid4().hex; t=dict(id=id,name=str(data.get("name",""))[:150],ownerId=USER,memberCount=1,edition=data.get("edition","COLLABORATION"));teams.append(t);members[id]=[member(USER,"Demo User",True)];return self.reply(t)
  if p=="/api/v1/projects":
   id=uuid.uuid4().hex;t=dict(id=id,teamId=data.get("teamId"),name=str(data.get("name",""))[:150],activeTaskCount=0,description=data.get("description"));projects.append(t);return self.reply(t)
  if p=="/api/v1/tasks":
   pid=data.get("projectId"); team=next((x["teamId"] for x in projects if x["id"]==pid),""); name=next((m["displayName"] for m in members.get(team,[]) if m["userId"]==data.get("assigneeId")),None)
   t=task(uuid.uuid4().hex,pid,str(data.get("title",""))[:255],"PENDING",name,data.get("dueDate"),data.get("priorityLevel","NORMAL"),data.get("description",""));tasks.append(t);return self.reply(t)
  if p.endswith("/complete") or p.endswith("/reopen"):
   id=p.split("/")[-2];t=next((x for x in tasks if x["id"]==id),None)
   if t:t["status"]="COMPLETED" if p.endswith("/complete") else "REOPENED";return self.reply(t)
  if p.endswith("/invites"):return self.reply(None,403,"No emails are sent from this fictional interface preview.")
  return self.reply(None,403,"Not available in preview")
 def do_PATCH(self):
  p=urllib.parse.urlsplit(self.path).path
  try:data=json.loads(self.rfile.read(int(self.headers.get("Content-Length","0"))) or "{}")
  except Exception:return self.reply(None,400,"Invalid request")
  t=next((x for x in tasks if p=="/api/v1/tasks/"+x["id"]),None)
  if not t:return self.reply(None,404,"Task not found")
  if t["version"]!=data.get("version"):return self.reply(None,409,"Refresh and try again")
  target=data.get("status",t["status"])
  if target not in ("PENDING","IN_PROGRESS","IN_REVIEW","COMPLETED","REOPENED") or (target=="REOPENED" and t["status"]!="COMPLETED" and t["status"]!="REOPENED"):return self.reply(None,400,"Invalid transition")
  if t["status"]=="COMPLETED" and target!="COMPLETED":
   t["reopenedCount"]=t.get("reopenedCount",0)+1;t["completedAt"]=None
  t["status"]=target
  for key in ("title","description","priorityLevel","dueDate"):
   if data.get(key) is not None:t[key]=data[key]
  if data.get("clearAssignee"):t["assigneeId"]=None;t["assigneeName"]=None
  elif data.get("assigneeId"):
   team=next((x["teamId"] for x in projects if x["id"]==t["projectId"]),"")
   m=next((m for m in members.get(team,[]) if m["userId"]==data["assigneeId"]),None)
   if not m:return self.reply(None,400,"Unknown assignee")
   t["assigneeId"]=m["userId"];t["assigneeName"]=m["displayName"]
  t["version"]+=1;return self.reply(t)
 def do_DELETE(self):return self.reply(None,403,"Member removal disabled in interface preview.")
if __name__=="__main__": ThreadingHTTPServer(("127.0.0.1",13181),Handler).serve_forever()

