import json,time,urllib.request,urllib.parse,http.cookiejar,datetime,argparse,re
from pathlib import Path
parser=argparse.ArgumentParser()
parser.add_argument('--fixture',type=Path,required=True)
parser.add_argument('--report',type=Path,default=Path('target/admin-session-qa/soak.json'))
parser.add_argument('--hours',type=int,choices=range(5,9),default=5)
parser.add_argument('--revision',required=True)
args=parser.parse_args()
f=json.loads(args.fixture.read_text());base=f['baseUrl']
assert re.fullmatch(r'http://127\.0\.0\.1:[0-9]+',base),'Only an isolated loopback server is allowed'
assert {a['role'] for a in f['accounts']}=={'SUPER_ADMIN','ADMIN','ORGANIZER','CLUB_ADMIN'}
report=args.report;report.parent.mkdir(parents=True,exist_ok=True)
start=time.monotonic();duration=args.hours*3600
state={'status':'running','durationRequiredSeconds':duration,'idleRequiredSeconds':3600,'startedAt':datetime.datetime.now(datetime.timezone.utc).isoformat(),'elapsedSeconds':0,'checks':[],'revision':args.revision}
def save():
 state['elapsedSeconds']=round(time.monotonic()-start);report.write_text(json.dumps(state,indent=2)+'\n')
def get(client):
 end=time.monotonic()+90
 while True:
  try:
   with client.open(base+'/api/auth/session',timeout=15) as r:
    data=json.load(r);deadline=r.headers.get('X-Admin-Session-Expires-At')
    assert data.get('authenticated') and data.get('userType')=='OWNER','authorization was lost'
    return deadline
  except AssertionError:raise
  except Exception:
   if time.monotonic()>end:raise
   time.sleep(5)
def login(account):
 assert account['email'].endswith('@example.test')
 jar=http.cookiejar.CookieJar();client=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
 with client.open(base+'/login',timeout=15) as r:r.read()
 csrf=next(c.value for c in jar if c.name=='XSRF-TOKEN')
 data=urllib.parse.urlencode({'username':account['email'],'password':f['password']}).encode()
 with client.open(urllib.request.Request(base+'/login',data=data,headers={'Accept':'application/json','X-XSRF-TOKEN':csrf}),timeout=15) as r:
  assert json.load(r)['success'],'initial login failed'
 return client,get(client)
try:
 active=[];idle=[]
 for account in f['accounts']:
  client,deadline=login(account);active.append((account['role'],client,deadline))
  client,deadline=login(account);idle.append((account['role'],client,deadline))
 start=time.monotonic();state['startedAt']=datetime.datetime.now(datetime.timezone.utc).isoformat()
 save();next_active=start+900;idle_done=False
 while time.monotonic()-start<duration:
  now=time.monotonic()
  if now>=next_active:
   for role,client,deadline in active:
    assert get(client)==deadline,'absolute deadline changed'
    state['checks'].append({'role':role,'kind':'active','elapsedSeconds':round(now-start)})
   next_active=now+900
  if not idle_done and now-start>=3600:
   for role,client,deadline in idle:
    assert get(client)==deadline,'idle deadline changed'
    state['checks'].append({'role':role,'kind':'idle-60m','elapsedSeconds':round(now-start)})
   idle_done=True
  save();time.sleep(min(30,max(1,duration-(time.monotonic()-start))))
 for role,client,deadline in active:
  assert get(client)==deadline,'final deadline changed'
  state['checks'].append({'role':role,'kind':'final-' + str(args.hours) + 'h','elapsedSeconds':round(time.monotonic()-start)})
 state['status']='passed';state['completedAt']=datetime.datetime.now(datetime.timezone.utc).isoformat();save()
except Exception as e:
 state['status']='failed';state['errorType']=type(e).__name__;save();raise

