import json,time, pathlib, base64, requests
from websockets.sync.client import connect
import os
if os.environ.get('PEBBLE_LIVE_QA') != '1': raise SystemExit('Run only against the isolated, fictional Pebble review stack: set PEBBLE_LIVE_QA=1')
qa_dir=pathlib.Path(os.environ['PEBBLE_QA_DIR']).resolve()
repo=pathlib.Path(__file__).resolve().parents[2]
if qa_dir.is_relative_to(repo) or not qa_dir.is_dir(): raise SystemExit('Use a pre-created QA output folder outside the source repository')
root=qa_dir; data=json.loads((root/'qa_demo_login.json').read_text()); base='http://127.0.0.1:13080'; s=requests.Session();s.trust_env=False
adapt=s.get('http://127.0.0.1:19222/json/list',timeout=10).json(); target=next(x for x in adapt if x['type']=='page'); results=[]; errors=[]; intercepted=[]
def check(name):results.append(name);print('PASS',name,flush=True)
with connect(target['webSocketDebuggerUrl'],open_timeout=10,max_size=20_000_000) as ws:
 seq=0
 def cdp(method,params=None):
  global seq
  seq+=1; ident=seq; ws.send(json.dumps({'id':ident,'method':method,'params':params or {}}))
  while True:
   message=json.loads(ws.recv(timeout=20))
   if message.get('id')==ident:
    if 'error' in message:raise RuntimeError(method+': '+str(message['error']))
    return message.get('result',{})
   if message.get('method')=='Runtime.exceptionThrown':errors.append('JS exception')
   if message.get('method')=='Log.entryAdded' and message['params']['entry'].get('level')=='error':
    txt=message['params']['entry'].get('text','');
    if 'Content Security Policy' in txt:errors.append('CSP: '+txt[:300])
   if message.get('method')=='Input.dragIntercepted':intercepted.append(message['params']['data'])
 def js(expr):
  r=cdp('Runtime.evaluate',{'expression':expr,'returnByValue':True,'awaitPromise':True});assert 'exceptionDetails' not in r, 'Browser evaluation failed';return r.get('result',{}).get('value')
 def wait(expr,seconds=25):
  deadline=time.monotonic()+seconds
  while time.monotonic()<deadline:
   if js(expr):return
   time.sleep(.25)
  raise AssertionError('Timed out: '+expr)
 def setval(selector,value):
  js(f'''(()=>{{const e=document.querySelector({json.dumps(selector)}); if(!e)throw Error('missing input');const proto=e instanceof HTMLSelectElement?HTMLSelectElement.prototype:HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(proto,'value').set.call(e,{json.dumps(value)});e.dispatchEvent(new Event('input',{{bubbles:true}}));e.dispatchEvent(new Event('change',{{bubbles:true}}));return true}})()''')
 def click(sel):js(f'document.querySelector({json.dumps(sel)}).click()')
 def textbutton(name):js(f'''Array.from(document.querySelectorAll('button')).find(x=>x.textContent.trim()==={json.dumps(name)}).click()''')
 def lane(label,task):return f'''Array.from(document.querySelectorAll('.pc-column')).some(x=>x.getAttribute('aria-label')==={json.dumps(label)} && [...x.querySelectorAll('.pc-task-title')].some(e=>e.textContent.trim()==={json.dumps(task)}))'''
 def screenshot(name):
  img=cdp('Page.captureScreenshot',{'format':'png','captureBeyondViewport':False});(root/name).write_bytes(base64.b64decode(img['data']))
 cdp('Page.enable');cdp('Runtime.enable');cdp('Log.enable');cdp('Emulation.setDeviceMetricsOverride',{'width':1440,'height':900,'deviceScaleFactor':1,'mobile':False})
 cdp('Page.navigate',{'url':base+'/'});wait('!!document.querySelector("input[type=email]")');
 setval('input[type=email]',data['email']);setval('input[type=password]',data['password']);textbutton('Sign in');wait('!!document.querySelector("select[aria-label=\\"Switch workspace\\"]")')
 wait(f'''Array.from(document.querySelectorAll('select[aria-label="Switch workspace"] option')).some(x=>x.textContent.includes({json.dumps(data['workspace'])}))''');option=js(f'''Array.from(document.querySelector('select[aria-label="Switch workspace"]').options).find(x=>x.textContent.includes({json.dumps(data['workspace'])})).value''');setval('select[aria-label="Switch workspace"]',option);wait(f'''Array.from(document.querySelectorAll('h1')).some(x=>x.textContent.trim()==={json.dumps(data['project'])}) && document.querySelectorAll('.pc-column').length===4''');wait(lane('In review',data['task']));check('real browser sign-in, workspace switch and four persisted lanes')
 screenshot('pebble-live-dark.png');click('button[aria-label="Switch to light mode"]');wait('document.getElementById("pebble-carbon").getAttribute("data-theme")==="light"');screenshot('pebble-live-light.png');click('button[aria-label="Switch to dark mode"]');check('dark/light theme against real backend')
 setval('select[aria-label="Move Live drag and drop to"]','done');wait(lane('Done',data['task']));wait('document.querySelector(".pc-workarea")?.getAttribute("aria-busy")==="false"');check('keyboard-compatible move persisted to Done')
 # Native Chromium drag events with the actual board card and Review lane.
 cdp('Input.setInterceptDrags',{'enabled':True})
 pos=js(f'''(()=>{{const c=[...document.querySelectorAll('.pc-task')].find(x=>x.querySelector('.pc-task-title')?.textContent.trim()==={json.dumps(data['task'])});const d=[...document.querySelectorAll('.pc-column')].find(x=>x.getAttribute('aria-label')==='In review');const a=c.getBoundingClientRect(),b=d.getBoundingClientRect();return {{x:a.left+12,y:a.top+12,dx:b.left+b.width/2,dy:b.top+70}}}})()''')
 x,y,dx,dy=[pos[k] for k in ('x','y','dx','dy')]
 cdp('Input.dispatchMouseEvent',{'type':'mouseMoved','x':x,'y':y});cdp('Input.dispatchMouseEvent',{'type':'mousePressed','x':x,'y':y,'button':'left','buttons':1,'clickCount':1});cdp('Input.dispatchMouseEvent',{'type':'mouseMoved','x':x-18,'y':y+12,'button':'left','buttons':1});time.sleep(.2);cdp('Input.dispatchMouseEvent',{'type':'mouseMoved','x':dx,'y':dy,'button':'left','buttons':1});time.sleep(.3);js('true')
 if intercepted:
  drag=intercepted[-1]
  for step in ('dragEnter','dragOver','drop'):cdp('Input.dispatchDragEvent',{'type':step,'x':dx,'y':dy,'data':drag})
 else:cdp('Input.dispatchMouseEvent',{'type':'mouseReleased','x':dx,'y':dy,'button':'left','clickCount':1})
 cdp('Input.setInterceptDrags',{'enabled':False});wait(lane('In review',data['task']));wait('document.querySelector(".pc-workarea")?.getAttribute("aria-busy")==="false"');check('native browser drag/drop from Done to Review')
 # Verify views and absence of client-side token persistence.
 for view in ('List','Schedule','Insights','Board'):textbutton(view);time.sleep(.2)
 textbutton('Reports');wait('document.body.textContent.includes("Enterprise delivery overview")');check('live enterprise reports')
 click('button[aria-label="Switch to light mode"]');click('button[aria-label="Sign out"]');wait('!!document.querySelector("input[type=email]")');cdp('Page.reload');wait('!!document.querySelector("input[type=email]")');assert js('document.getElementById("pebble-carbon").getAttribute("data-theme")')=='light';assert js('Object.keys(localStorage).sort()')==['pebble.ui.theme'];check('sign out, reload, theme-only localStorage')
 setval('input[type=email]',data['email']);setval('input[type=password]',data['password']);textbutton('Sign in');wait('!!document.querySelector("select[aria-label=\\"Switch workspace\\"]")');wait(f'''Array.from(document.querySelectorAll('select[aria-label="Switch workspace"] option')).some(x=>x.value==={json.dumps(option)})''');setval('select[aria-label="Switch workspace"]',option);wait(lane('In review',data['task']));check('status remains Review after real logout and new login')
 cdp('Emulation.setDeviceMetricsOverride',{'width':390,'height':844,'deviceScaleFactor':1,'mobile':True});time.sleep(.5);assert js('document.documentElement.scrollWidth<=innerWidth');screenshot('pebble-live-mobile.png');check('390px mobile layout without page overflow')
 assert not errors,errors
 (root/'live_browser_results.json').write_text(json.dumps({'checks':len(results),'passed':results},indent=2));print('RESULT',len(results),'browser checks passed',flush=True)
 try: cdp('Browser.close')
 except Exception: pass
