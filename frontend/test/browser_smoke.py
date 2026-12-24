from playwright.sync_api import sync_playwright, expect
import json, os
from pathlib import Path

# Run against a fresh fictional Preview-UI.py process, never a live server.
shots=os.getenv("PEBBLE_QA_SCREENSHOTS")
if shots: Path(shots).mkdir(parents=True,exist_ok=True)
def screenshot(page,name):
 if shots: page.screenshot(path=str(Path(shots)/name),full_page=True)
with sync_playwright() as p:
 browser=p.chromium.launch(executable_path=os.getenv('PEBBLE_CHROMIUM_PATH') or None,headless=True,args=['--no-sandbox'])
 page=browser.new_page(viewport={'width':1440,'height':900})
 page.set_default_timeout(10000)
 errors=[]
 page.on('pageerror',lambda e:errors.append(str(e)))
 patches=[]
 page.on('request',lambda r:patches.append(r.post_data_json) if r.method=='PATCH' and '/api/v1/tasks/' in r.url else None)
 page.goto('http://127.0.0.1:13181/')
 page.get_by_label('Email',exact=True).fill('demo@example.test')
 page.get_by_label('Password',exact=True).fill('preview-only')
 page.get_by_role('button',name='Sign in',exact=True).click()
 expect(page.get_by_role('heading',name='Pebble launch',exact=True)).to_be_visible()
 expect(page.locator('.pc-task')).to_have_count(9)
 expect(page.locator('.pc-column')).to_have_count(4)
 screenshot(page,'dark.png')
 page.get_by_role('button', name='Switch to light mode').click()
 expect(page.locator('#pebble-carbon')).to_have_attribute('data-theme','light')
 screenshot(page,'light.png')
 page.get_by_role('button',name='Switch to dark mode').click()
 # Project tree corrected lines.
 assert page.locator('.pc-projects button.active').evaluate("(el)=>getComputedStyle(el,'::before').borderTopWidth")=='0px'
 assert page.locator('.pc-projects button.active').evaluate("(el)=>getComputedStyle(el,'::before').borderRightWidth")=='0px'
 # Keyboard/touch move.
 page.get_by_label('Move Create project brief to',exact=True).select_option('review')
 expect(page.get_by_role('region',name='In review',exact=True).get_by_role('button',name='Create project brief',exact=True)).to_be_visible()
 expect(page.locator('.pc-workarea')).to_have_attribute('aria-busy','false')
 assert patches[-1]=={'status':'IN_REVIEW','version':0},patches
 # Real native browser drag/drop from Review to Done.
 card=page.locator('.pc-task').filter(has=page.get_by_role('button',name='Create project brief',exact=True))
 card.drag_to(page.get_by_role('region',name='Done',exact=True))
 expect(page.get_by_role('region',name='Done',exact=True).get_by_role('button',name='Create project brief',exact=True)).to_be_visible(timeout=10000)
 expect(page.locator('.pc-workarea')).to_have_attribute('aria-busy','false')
 assert patches[-1]=={'status':'COMPLETED','version':1},patches
 # Simulate a version conflict through the HTTP response; no optimistic visual move.
 def conflict(route):
  if route.request.method=='PATCH':route.fulfill(status=409,content_type='application/json',body=json.dumps({'success':False,'message':'Stale version'}))
  else:route.continue_()
 page.route('**/api/v1/tasks/t11',conflict)
 page.get_by_label('Move Validate the component library to',exact=True).select_option('done')
 expect(page.get_by_role('alert').filter(has_text='This task changed elsewhere')).to_be_visible()
 expect(page.get_by_role('region',name='In review',exact=True).get_by_role('button',name='Validate the component library',exact=True)).to_be_visible()
 page.unroute('**/api/v1/tasks/t11',conflict)
 expect(page.locator('.pc-workarea')).to_have_attribute('aria-busy','false')
 # Create task, edit data, search and filter.
 page.get_by_role('button',name='New task',exact=True).click()
 expect(page.get_by_role('dialog',name='New task')).to_be_visible()
 page.get_by_label('Task name').fill('Integration check')
 page.get_by_label('Description').fill('Fictional smoke test')
 page.get_by_label('Priority',exact=True).select_option('URGENT')
 page.get_by_label('Assigned to').select_option('maya')
 page.get_by_role('button',name='Create task',exact=True).click()
 expect(page.get_by_role('button',name='Integration check',exact=True)).to_be_visible()
 expect(page.locator('.pc-workarea')).to_have_attribute('aria-busy','false')
 page.get_by_role('button',name='Integration check',exact=True).click()
 expect(page.get_by_role('dialog',name='Task details')).to_be_visible()
 expect(page.get_by_label('Assigned to')).to_have_value('maya')
 page.get_by_label('Task name').fill('Integration verified')
 page.get_by_label('Status',exact=True).select_option('review')
 page.get_by_role('button',name='Save task').click()
 expect(page.get_by_role('region',name='In review',exact=True).get_by_role('button',name='Integration verified',exact=True)).to_be_visible()
 expect(page.locator('.pc-workarea')).to_have_attribute('aria-busy','false')
 page.get_by_label('Search tasks on this page').fill('Integration verified')
 expect(page.locator('.pc-task')).to_have_count(1)
 page.get_by_label('Filter tasks on this page by priority').select_option('LOW')
 expect(page.locator('.pc-task')).to_have_count(0)
 page.get_by_label('Filter tasks on this page by priority').select_option('all')
 page.get_by_label('Search tasks on this page').fill('')
 # Views and workspace switching.
 for name in ['List','Schedule','Insights','Board']:
  page.get_by_role('button',name=name,exact=True).click()
 page.get_by_role('button',name='Messages',exact=True).click()
 expect(page.get_by_text('Welcome to the fictional interface preview.')).to_be_visible()
 page.get_by_role('button',name='My tasks',exact=True).click()
 expect(page.get_by_role('button',name='Today',exact=True)).to_be_visible()
 page.get_by_role('button',name='Team',exact=True).click()
 expect(page.get_by_role('button',name='Send invitation')).to_be_visible()
 page.get_by_label('Switch workspace').select_option('company')
 expect(page.get_by_role('heading',name='Q1 product delivery',exact=True)).to_be_visible()
 page.get_by_role('button',name='Reports',exact=True).click()
 expect(page.get_by_text('Enterprise delivery overview')).to_be_visible()
 expect(page.get_by_text('In review',exact=True)).to_be_visible()
 page.get_by_label('Switch workspace').select_option('personal')
 expect(page.get_by_role('heading',name='Pebble launch',exact=True)).to_be_visible()
 # Light persistence on sign-out + reload.
 page.get_by_role('button',name='Switch to light mode').click()
 page.get_by_role('button',name='Sign out').click()
 expect(page.get_by_role('heading',name='Welcome back')).to_be_visible()
 page.reload()
 expect(page.locator('#pebble-carbon')).to_have_attribute('data-theme','light')
 assert page.evaluate("Object.keys(localStorage)")==['pebble.ui.theme']
 page.get_by_label('Email',exact=True).fill('demo@example.test')
 page.get_by_label('Password',exact=True).fill('preview-only')
 page.get_by_role('button',name='Sign in',exact=True).click()
 expect(page.get_by_role('heading',name='Pebble launch',exact=True)).to_be_visible()
 page.set_viewport_size({'width':390,'height':844})
 expect(page.locator('.pc-column')).to_have_count(4)
 screenshot(page,'mobile.png')
 assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), 'mobile page overflow'
 assert not errors,errors
 print('PASS: browser login, four lanes, corrected connectors, both themes, versioned keyboard move and drag/drop, stale-version recovery, task creation/edit, search/filter, views, workspace switching, messages, enterprise metrics, sign-out, theme persistence and mobile no-overflow.')
 browser.close()
