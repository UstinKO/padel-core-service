SET LOCAL lock_timeout='5s';
WITH source AS (
 INSERT INTO player_padel_db(nombre,apellido,email,telefono,telegram_username,password_hash,activo,email_confirmado,nivel_jugador,preferred_locale,playing_side)
 VALUES ('QA1602','Source __SUFFIX__','qa1602-source-__SUFFIX__@example.test','@QA__SUFFIX__','@qa_source___SUFFIX__',__HASH__,true,true,'C6','ru','LEFT') RETURNING id
), account AS (
 INSERT INTO player_padel_db(nombre,apellido,email,telegram_username,password_hash,activo,email_confirmado,nivel_jugador,preferred_locale,playing_side)
 VALUES ('QA1602','Main __SUFFIX__','qa1602-main-__SUFFIX__@example.test','@qa_main___SUFFIX__',__HASH__,true,true,'C7','ru','RIGHT') RETURNING id
), opponent AS (
 INSERT INTO player_padel_db(nombre,apellido,email,password_hash,activo,email_confirmado,nivel_jugador,preferred_locale,playing_side)
 VALUES ('QA1602','Opponent __SUFFIX__','qa1602-opponent-__SUFFIX__@example.test',__HASH__,false,true,'C7','ru','EITHER') RETURNING id
), event AS (
 INSERT INTO tournaments_db(club_id,nombre,fecha_inicio,hora_inicio,genero_formato,categoria_nivel,tipo,modalidad,cupo_max,precio,moneda,estado,contacto_organizador,is_active,visibilidad,is_test_tournament,owner_id)
 VALUES ((SELECT min(id) FROM club_db),'QA1602 merge __SUFFIX__','2035-01-01','12:00','MIXTO','C7','AMERICANO','INDIVIDUAL',8,0,'ARS','BORRADOR','QA1602 no messages',false,'SOLO_POR_ENLACE',true,(SELECT min(id) FROM owners_db WHERE role='SUPER_ADMIN' AND is_active=true)) RETURNING id
), registration AS (
 INSERT INTO tournament_registrations_db(tournament_id,player_id,status,position,attended,participation_confirmed,attended_at)
 SELECT event.id,source.id,'CONFIRMED',1,true,true,TIMESTAMP '2035-01-01 11:45:00' FROM event,source RETURNING id
), payment AS (
 INSERT INTO payments_db(registration_id,amount,currency,status,payment_method,notes)
 SELECT id,1234.50,'ARS','PAID','CASH','QA1602 synthetic bookkeeping; no transaction' FROM registration RETURNING id
), match AS (
 INSERT INTO matches_db(tournament_id,ronda,partido_numero,tipo,player1_id,player2_id,ganador_id,perdedor_id,set1_equipo1,set1_equipo2,estado,fecha_fin)
 SELECT event.id,1,1,'INDIVIDUAL',source.id,opponent.id,source.id,opponent.id,6,4,'FINALIZADO',CURRENT_TIMESTAMP FROM event,source,opponent RETURNING id
)
SELECT json_build_object('sourceId',source.id,'mainId',account.id,'opponentId',opponent.id,'eventId',event.id,'registrationId',registration.id,'paymentId',payment.id,'matchId',match.id)
FROM source,account,opponent,event,registration,payment,match;
