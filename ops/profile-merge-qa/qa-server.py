"""Разовая проверка только вновь созданных учебных профилей; не часть приложения."""
import html.parser
import http.cookiejar
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import urllib.parse
import urllib.request

ROOT = Path('/opt/padel-app')
BASE = 'https://1-padel.com'
MODE, SUFFIX = sys.argv[1:3]
if MODE not in ('preflight', 'seed', 'verify', 'cleanup') or not re.fullmatch('[a-f0-9]{10}', SUFFIX):
    raise SystemExit('Некорректный режим учебной проверки')
FOLDER = ROOT/'qa-profile-merge-1602'/SUFFIX
STATE = FOLDER/'state.json'


def quote(value):
    return "'" + str(value).replace("'", "''") + "'"


def db(sql):
    info = json.loads(subprocess.run(['docker','inspect','padel-postgres'],capture_output=True,text=True,check=True).stdout)[0]
    env = dict(x.split('=',1) for x in info['Config']['Env'] if '=' in x)
    p = subprocess.run(['docker','exec','-i','padel-postgres','psql','-U',env['POSTGRES_USER'],'-d',env['POSTGRES_DB'],'-v','ON_ERROR_STOP=1','-qAt'],input=sql,capture_output=True,text=True,timeout=30)
    if p.returncode:
        raise RuntimeError('Учебный SQL не выполнен; транзакция не принята')
    rows = [line for line in p.stdout.splitlines() if line.startswith('{')]
    return json.loads(rows[-1]) if rows else None


class Csrf(html.parser.HTMLParser):
    def __init__(self):
        super().__init__(); self.token = None
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if tag == 'input' and attrs.get('name') == '_csrf':
            self.token = attrs.get('value')


def client(name):
    path = FOLDER/(name+'.cookies')
    jar = http.cookiejar.MozillaCookieJar(str(path))
    if path.exists(): jar.load(ignore_discard=True,ignore_expires=True)
    opener = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
    opener.addheaders = [('User-Agent','1Padel-Synthetic-Merge-QA/1602')]
    return opener,jar


def authenticated(name):
    opener,jar = client(name)
    with opener.open(BASE+'/players/dashboard',timeout=25) as response:
        valid = urllib.parse.urlparse(response.url).path == '/players/dashboard'
    jar.save(ignore_discard=True,ignore_expires=True)
    Path(jar.filename).chmod(0o600)
    return valid


def login(name,email,password):
    opener,jar = client(name)
    with opener.open(BASE+'/login',timeout=25) as response:
        parser = Csrf(); parser.feed(response.read().decode())
    if not parser.token: raise RuntimeError('Нет CSRF учебной формы входа')
    data = urllib.parse.urlencode({'username':email,'password':password,'_csrf':parser.token}).encode()
    with opener.open(urllib.request.Request(BASE+'/login',data=data,headers={'Origin':BASE}),timeout=25) as response:
        response.read()
    jar.save(ignore_discard=True,ignore_expires=True)
    return authenticated(name)


def save(state):
    STATE.write_text(json.dumps(state)); STATE.chmod(0o600)


def sql_verify(state):
    source,main,opponent,event,registration,payment,match = [int(state[k]) for k in ['sourceId','mainId','opponentId','eventId','registrationId','paymentId','matchId']]
    return db(f"""SELECT json_build_object(
      'mainPreserved',(SELECT email={quote(state['mainEmail'])} AND password_hash={quote(state['hash'])} AND activo AND email_confirmado AND nivel_jugador='C7' AND playing_side='RIGHT' AND telefono IS NULL AND telegram_username={quote(''+'@qa_main_'+SUFFIX)} FROM player_padel_db WHERE id={main}),
      'sourceRetired',(SELECT NOT activo AND telefono IS NULL FROM player_padel_db WHERE id={source}),
      'registrationPreserved',(SELECT player_id={main} AND attended AND participation_confirmed AND status='CONFIRMED' AND position=1 FROM tournament_registrations_db WHERE id={registration}),
      'attendanceTimePreserved',(SELECT attended_at=TIMESTAMP '2035-01-01 11:45:00' FROM tournament_registrations_db WHERE id={registration}),
      'oneRegistration',(SELECT count(*)=1 FROM tournament_registrations_db WHERE tournament_id={event} AND player_id={main}),
      'paymentPreserved',(SELECT registration_id={registration} AND amount=1234.50 AND currency='ARS' AND payment_method='CASH' AND status='PAID' FROM payments_db WHERE id={payment}),
      'onePayment',(SELECT count(*)=1 FROM payments_db WHERE registration_id={registration}),
      'matchPreserved',(SELECT tournament_id={event} AND estado='FINALIZADO' AND player1_id={main} AND player2_id={opponent} AND ganador_id={main} AND perdedor_id={opponent} AND set1_equipo1=6 AND set1_equipo2=4 FROM matches_db WHERE id={match}),
      'oneMatch',(SELECT count(*)=1 FROM matches_db WHERE tournament_id={event}),
      'oneRanking',(SELECT count(*)<=1 FROM ranking_db WHERE player_id={main}),
      'oneAudit',(SELECT count(*)=1 AND bool_and(merge_snapshot IS NOT NULL AND approved_by IS NOT NULL AND approved_at IS NOT NULL) FROM guest_profile_claims WHERE guest_id={source} AND resolved_player_id={main} AND status='MERGED'),
      'testEventPrivate',(SELECT NOT is_active AND is_test_tournament AND visibilidad='SOLO_POR_ENLACE' FROM tournaments_db WHERE id={event})
    );""")


def main():
    if MODE == 'preflight':
        report=db("""BEGIN READ ONLY; SET LOCAL statement_timeout='5s';
          SELECT json_build_object(
          'todayEvents',(SELECT count(*) FROM tournaments_db WHERE is_active AND NOT COALESCE(is_test_tournament,false)
             AND fecha_inicio=(CURRENT_TIMESTAMP AT TIME ZONE 'America/Argentina/Buenos_Aires')::date
             AND estado NOT IN ('BORRADOR','CANCELADO','FINALIZADO')),
          'recentAmericanoMatches',(SELECT count(*) FROM americano_matches_db m JOIN tournaments_db t ON t.id=m.tournament_id
             WHERE t.is_active AND NOT COALESCE(t.is_test_tournament,false) AND m.status='IN_PROGRESS'
             AND m.started_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'America/Argentina/Buenos_Aires')-INTERVAL '12 hours'),
          'recentClassicMatches',(SELECT count(*) FROM matches_db m JOIN tournaments_db t ON t.id=m.tournament_id
             WHERE t.is_active AND NOT COALESCE(t.is_test_tournament,false) AND m.estado='EN_CURSO'
             AND m.fecha_inicio >= (CURRENT_TIMESTAMP AT TIME ZONE 'America/Argentina/Buenos_Aires')-INTERVAL '12 hours'),
          'recentKingEvents',(SELECT count(*) FROM tournament_king_of_court_db k JOIN tournaments_db t ON t.id=k.tournament_id
             WHERE t.is_active AND NOT COALESCE(t.is_test_tournament,false) AND k.is_active AND NOT k.is_finished
             AND k.started_at >= (CURRENT_TIMESTAMP AT TIME ZONE 'America/Argentina/Buenos_Aires')-INTERVAL '12 hours')
          ); ROLLBACK;""")
        report['pendingRelease']=(ROOT/'release-state'/'pending.json').exists()
        value=(ROOT/'current_version.txt').read_text().strip()
        report['revision']=value if re.fullmatch('[0-9a-f]{40}',value) else None
        print('QA_PREFLIGHT='+json.dumps(report,sort_keys=True))
        if report['pendingRelease'] or not report['revision'] or any(report.get(k)!=0 for k in
                ('todayEvents','recentAmericanoMatches','recentClassicMatches','recentKingEvents')):
            raise RuntimeError('Сейчас нет подтверждённого окна выпуска')
        return
    if MODE == 'seed':
        if STATE.exists():
            state=json.loads(STATE.read_text())
            print('QA_SEEDED='+json.dumps({k:state[k] for k in ['sourceId','mainId','opponentId','eventId','registrationId','paymentId','matchId','sourceEmail','mainEmail']})); return
        with urllib.request.urlopen(urllib.request.Request(BASE+'/actuator/health/readiness', headers={'User-Agent':'1Padel-Synthetic-Merge-QA/1602'}),timeout=25) as response:
            if response.status != 200 or response.headers.get('X-Release-Revision') != os.environ['EXPECTED_REVISION']:
                raise RuntimeError('Ожидаемый окончательный выпуск не подтверждён')
        import crypt, secrets
        password = secrets.token_urlsafe(24)
        hashed = crypt.crypt(password,crypt.mksalt(crypt.METHOD_BLOWFISH))
        if len(password)<24 or not re.fullmatch(r'\$2[aby]\$[0-9]{2}\$[A-Za-z0-9./]{53}',hashed): raise RuntimeError('Нет учебных случайных учётных данных')
        FOLDER.mkdir(parents=True,mode=0o700,exist_ok=False)
        FOLDER.parent.chmod(0o700)
        sql=Path(__file__).with_name('qa-seed.sql').read_text().replace('__SUFFIX__',SUFFIX).replace('__HASH__',quote(hashed))
        state=db('BEGIN;\n'+sql+'\nCOMMIT;')
        if not state or not all(isinstance(v,int) and v>0 for v in state.values()): raise RuntimeError('Не подтверждены идентификаторы учебных строк')
        state.update(suffix=SUFFIX,hash=hashed,password=password,sourceEmail=f'qa1602-source-{SUFFIX}@example.test',mainEmail=f'qa1602-main-{SUFFIX}@example.test')
        save(state)
        state['sourceLoginBefore']=login('source',state['sourceEmail'],password)
        state['mainLoginBefore']=login('main',state['mainEmail'],password)
        save(state)
        if not state['sourceLoginBefore'] or not state['mainLoginBefore']: raise RuntimeError('Учебный вход до объединения не подтверждён')
        print('QA_SEEDED='+json.dumps({k:state[k] for k in ['sourceId','mainId','opponentId','eventId','registrationId','paymentId','matchId','sourceEmail','mainEmail','sourceLoginBefore','mainLoginBefore']}))
        return
    state=json.loads(STATE.read_text())
    if state.get('suffix') != SUFFIX: raise RuntimeError('Другие учебные данные')
    if MODE == 'verify':
        report=sql_verify(state)
        report.update(sourceSessionRevoked=not authenticated('source'),mainSessionPreserved=authenticated('main'),
                      oldSourcePasswordRejected=not login('source-retry',state['sourceEmail'],state['password']),
                      mainPasswordPreserved=login('main-retry',state['mainEmail'],state['password']))
        state['verified']=bool(report) and all(value is True for value in report.values())
        save(state)
        print('QA_VERIFIED='+json.dumps(report,sort_keys=True))
        if not state['verified']: raise RuntimeError('Учебная приёмка не пройдена')
        return
    if not state.get('verified'): raise RuntimeError('Очистка без успешной приёмки запрещена')
    if state.get('cleaned'):
        print('QA_CLEANED=already'); return
    if not all(value is True for value in sql_verify(state).values()): raise RuntimeError('Учебные строки изменились перед очисткой')
    source,main,opponent,event,registration,payment,match = [int(state[k]) for k in ['sourceId','mainId','opponentId','eventId','registrationId','paymentId','matchId']]
    ids=f'{source},{main},{opponent}'
    expected = {'sourceId':1126,'mainId':1127,'opponentId':1128,'eventId':235,
                'registrationId':3733,'paymentId':2417,'matchId':1}
    if SUFFIX != '691c51dac1' or any(state.get(key) != value for key,value in expected.items()):
        raise RuntimeError('Очистка разрешена только для подтверждённого учебного набора')
    sql=f"""BEGIN; SET LOCAL lock_timeout='5s';
    SELECT id FROM player_padel_db WHERE id IN ({ids}) FOR UPDATE;
    SELECT id FROM tournaments_db WHERE id={event} FOR UPDATE;
    SELECT id FROM tournament_registrations_db WHERE id={registration} FOR UPDATE;
    DO $$ DECLARE link RECORD; has_links BOOLEAN; BEGIN
      IF (SELECT count(*) FROM player_padel_db WHERE id IN ({ids}) AND email LIKE 'qa1602-%-{SUFFIX}@example.test' AND nombre='QA1602'
           AND apellido IN ('Source {SUFFIX}','Main {SUFFIX}','Opponent {SUFFIX}'))<>3
         OR (SELECT count(*) FROM tournaments_db WHERE id={event} AND nombre='QA1602 merge {SUFFIX}' AND NOT is_active AND is_test_tournament)<>1
         OR (SELECT count(*) FROM tournament_registrations_db WHERE tournament_id={event})<>1
         OR (SELECT count(*) FROM matches_db WHERE tournament_id={event})<>1 THEN
        RAISE EXCEPTION 'Учебный состав изменился; очистка отменена';
      END IF;
      IF EXISTS (SELECT 1 FROM tournament_registrations_db
          WHERE (player_id IN ({ids}) OR partner_id IN ({ids})) AND id<>{registration})
         OR EXISTS (SELECT 1 FROM matches_db WHERE
          (player1_id IN ({ids}) OR player2_id IN ({ids}) OR player3_id IN ({ids}) OR player4_id IN ({ids})
           OR ganador_id IN ({ids}) OR perdedor_id IN ({ids})) AND id<>{match})
         OR EXISTS (SELECT 1 FROM guest_profile_claims WHERE
          (guest_id IN ({ids}) OR account_id IN ({ids}) OR resolved_player_id IN ({ids}) OR rejected_account_id IN ({ids}))
          AND ((guest_id={source} AND resolved_player_id={main} AND status='MERGED') IS NOT TRUE)) THEN
        RAISE EXCEPTION 'Найдены записи за пределами учебного набора';
      END IF;
      FOR link IN SELECT n.nspname AS schema_name,t.relname AS table_name,a.attname AS field_name
          FROM pg_constraint c JOIN pg_class t ON t.oid=c.conrelid JOIN pg_namespace n ON n.oid=t.relnamespace
          JOIN pg_attribute a ON a.attrelid=c.conrelid AND a.attnum=ANY(c.conkey)
          WHERE c.contype='f' AND c.confrelid='public.player_padel_db'::regclass LOOP
        IF link.schema_name<>'public' OR link.table_name NOT IN ('tournament_registrations_db','matches_db','guest_profile_claims',
            'player_telegram_tokens','player_telegram_onboarding','player_telegram_connections','player_contact_preferences',
            'password_reset_tokens_db','ranking_db','marketing_acquisition_db') THEN
          EXECUTE format('SELECT EXISTS(SELECT 1 FROM %I.%I WHERE %I=ANY($1))',
                         link.schema_name,link.table_name,link.field_name)
            INTO has_links USING ARRAY[{ids}]::bigint[];
          IF has_links THEN RAISE EXCEPTION 'Найдена внешняя связь учебного профиля'; END IF;
        END IF;
      END LOOP;
    END $$;
    DELETE FROM spring_session WHERE principal_name IN ({quote(state['sourceEmail'])},{quote(state['mainEmail'])});
    DELETE FROM payments_db WHERE id={payment} AND registration_id={registration};
    DELETE FROM tournament_registrations_db WHERE id={registration} AND tournament_id={event};
    DELETE FROM matches_db WHERE id={match} AND tournament_id={event};
    DELETE FROM guest_profile_claims WHERE guest_id={source} AND resolved_player_id={main};
    DELETE FROM tournaments_db WHERE id={event} AND is_test_tournament;
    """
    for table in ['player_telegram_tokens','player_telegram_onboarding','player_telegram_connections','player_contact_preferences','password_reset_tokens_db','ranking_db','marketing_acquisition_db']:
        sql+=f'DELETE FROM {table} WHERE player_id IN ({ids});\n'
    sql+=f"DELETE FROM player_padel_db WHERE id IN ({ids}) AND email LIKE 'qa1602-%-{SUFFIX}@example.test';\nCOMMIT;"
    db(sql)
    remaining=db(f"""SELECT json_build_object(
      'profiles',(SELECT count(*) FROM player_padel_db WHERE id IN ({ids})),
      'event',(SELECT count(*) FROM tournaments_db WHERE id={event}),
      'registration',(SELECT count(*) FROM tournament_registrations_db WHERE id={registration}),
      'payment',(SELECT count(*) FROM payments_db WHERE id={payment}),
      'match',(SELECT count(*) FROM matches_db WHERE id={match}),
      'audit',(SELECT count(*) FROM guest_profile_claims WHERE guest_id={source} AND resolved_player_id={main}));""")
    if any(value != 0 for value in remaining.values()): raise RuntimeError('Очистка не подтверждена')
    for jar in FOLDER.glob('*.cookies'): jar.unlink()
    state.pop('password',None); state.pop('hash',None); state['cleaned']=True; save(state)
    print('QA_CLEANED='+json.dumps({'profiles':3,'events':1,'registrations':1,'payments':1,'matches':1,'backupCreated':False,'verifiedEmpty':True}))

try:
    main()
except Exception as error:
    print('QA_ERROR='+type(error).__name__)
    raise SystemExit(1)
