"""Синтетический источник и настоящая PostgreSQL; реальные данные не используются."""
import json
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

from playoff_history import Database, Refused, apply, audit, validate


def fixture():
    teams = [{"id": 100 + n, "tournament_id": 42, "team_number": n, "status": "ACTIVE",
              "player1_id": 1000 + 2 * n, "player2_id": 1001 + 2 * n,
              "has_paid": True, "admin_comment": "private", "player2_phone": "private"} for n in range(1, 8)]
    rounds = [{"id": 501 + n, "tournament_id": 42, "round_number": n + 1, "status": "COMPLETED",
               "phase": "QUALIFICATION" if n == 0 else "PLAYOFF", "points_per_match": 7,
               "is_doubles": True, "courts": 3 if n == 0 else 2 if n == 1 else 1} for n in range(3)]
    def match(mid, rnd, a, b, games, stage):
        return {"id": mid, "tournament_id": 42, "round_id": rnd, "match_number": 1,
                "team1_id": 100 + a, "team2_id": 100 + b, "team1_games": games[0], "team2_games": games[1],
                "status": "COMPLETED", "playoff_stage": stage}
    qualification = [match(601 + n, 501, a, b, [6, 2], None)
                     for n, (a, b) in enumerate([(1, 2), (3, 4), (5, 6), (7, 1), (2, 3), (4, 5), (6, 7)])]
    data = {"tournament": {"id": 42, "tipo": "AMERICANO_TEAMS", "estado": "FINALIZADO", "americano_final_order": None},
            "teams": teams, "players": [], "rounds": rounds,
            "matches": qualification + [match(701, 502, 1, 6, [6, 4], "SEMI_FINAL"),
                                        match(702, 502, 5, 3, [6, 4], "SEMI_FINAL"),
                                        match(703, 503, 1, 5, [6, 2], "FINAL")],
            "registrations": [], "latestVersion": 10}
    plan = {"tournament": 42, "version": 10, "direct": 1,
            "quarters": [{"first": 5, "second": 4, "games": [6, 1], "next": 702, "slot": 1},
                         {"first": 3, "second": 2, "games": [6, 4], "next": 701, "slot": 2},
                         {"first": 6, "second": 7, "games": [6, 4], "next": 702, "slot": 2}],
            "semifinals": [{"id": 701, "first": 1, "second": 3, "games": [6, 2]},
                           {"id": 702, "first": 5, "second": 6, "games": [6, 5]}],
            "final": {"id": 703, "first": 1, "second": 5, "games": [6, 2]}}
    return data, plan


class ValidationTest(unittest.TestCase):
    def test_valid_source(self):
        data, plan = fixture()
        self.assertEqual(len(validate(data, plan)[0]), 7)

    def test_rejects_changed_version_final_and_inconsistent_winners(self):
        for mutation in (lambda p: p.update(version=9),
                         lambda p: p["final"].update(games=[6, 3]),
                         lambda p: p["semifinals"][0].update(second=4),
                         lambda p: p["quarters"][0].update(slot=2),
                         lambda p: p["quarters"][0].update(games=[6, 6]),
                         lambda p: p["quarters"][0].update(second=1)):
            with self.subTest(mutation=mutation):
                data, plan = fixture()
                mutation(plan)
                with self.assertRaises(Refused):
                    validate(data, plan)

    def test_rejects_other_states(self):
        for mutation in (lambda d: d["tournament"].update(estado="REGISTRO_ABIERTO"),
                         lambda d: d["teams"][0].update(status="NO_SHOW"),
                         lambda d: d["matches"][0].update(status="PENDING"),
                         lambda d: d["matches"][0].update(playoff_stage="QUARTER_FINAL")):
            data, plan = fixture()
            mutation(data)
            with self.assertRaises(Refused):
                validate(data, plan)


@unittest.skipUnless(os.getenv("REPAIR_TEST_DSN"), "Нужна отдельная синтетическая PostgreSQL")
class PostgreSQLTest(unittest.TestCase):
    def raw(self, sql):
        result = subprocess.run(self.command, input=sql, text=True, capture_output=True, timeout=30)
        self.assertEqual(result.returncode, 0, result.stderr)
        return result.stdout

    def setUp(self):
        dsn = os.environ["REPAIR_TEST_DSN"]
        self.assertIn("repair_history_test", dsn, "Тестам запрещена production-база")
        self.command = ["psql", dsn, "-X", "-qAt", "-v", "ON_ERROR_STOP=1"]
        self.db = Database(self.command, test_diagnostics=True)
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.addCleanup(self.tmp.cleanup)
        self.raw("""
            DROP SCHEMA public CASCADE; CREATE SCHEMA public;
            CREATE TABLE tournaments_db(id bigint PRIMARY KEY,tipo text,estado text,americano_final_order text);
            CREATE TABLE americano_teams_db(id bigint PRIMARY KEY,tournament_id bigint,team_number integer,status text,
                player1_id bigint,player2_id bigint,has_paid boolean,admin_comment text,player2_phone text);
            CREATE TABLE americano_players_db(id bigint PRIMARY KEY,tournament_id bigint);
            CREATE TABLE tournament_registrations_db(id bigint PRIMARY KEY,tournament_id bigint);
            CREATE TABLE americano_rounds_db(id bigserial PRIMARY KEY,tournament_id bigint,round_number integer,status text,
                points_per_match integer,is_doubles boolean,courts integer,phase text,created_at timestamp,updated_at timestamp,
                started_at timestamp,completed_at timestamp,note text,scoring_mode text);
            CREATE TABLE americano_matches_db(id bigserial PRIMARY KEY,tournament_id bigint,round_id bigint REFERENCES americano_rounds_db,
                match_number integer,team1_id bigint,team2_id bigint,team1_player1_id bigint,team1_player2_id bigint,
                team2_player1_id bigint,team2_player2_id bigint,team1_games integer,team2_games integer,team1_score integer,team2_score integer,
                is_doubles boolean,status text,playoff_stage text,pairing_confirmed boolean,playoff_play_started boolean,
                playoff_pair_changed boolean,priority boolean,next_match_id bigint,next_match_slot integer,
                created_at timestamp,updated_at timestamp,started_at timestamp,completed_at timestamp,court_number integer,
                note text,extra_untouched text DEFAULT 'original');
            CREATE TABLE tournament_conduct_history(id bigserial PRIMARY KEY,tournament_id bigint,action text,
                actor_name text,snapshot jsonb,registrations jsonb,request_key uuid);
        """)
        data, self.plan = fixture()
        for key, table in (("teams", "americano_teams_db"), ("rounds", "americano_rounds_db"),
                           ("matches", "americano_matches_db")):
            for row in data[key]:
                cols = ",".join(row)
                js = json.dumps([row]).replace("'", "''")
                self.raw(f"INSERT INTO {table}({cols}) SELECT {cols} FROM jsonb_populate_recordset(NULL::{table},'{js}'::jsonb);")
        self.raw("""
            INSERT INTO tournaments_db VALUES(42,'AMERICANO_TEAMS','FINALIZADO',NULL),(99,'AMERICANO_TEAMS','FINALIZADO','other');
            INSERT INTO tournament_conduct_history(id,tournament_id,action,snapshot,registrations) VALUES(10,42,'FINISH','{}','[]');
            SELECT setval('tournament_conduct_history_id_seq',10);
            SELECT setval('americano_rounds_db_id_seq',503);
            SELECT setval('americano_matches_db_id_seq',703);
        """)

    def test_adds_three_matches_preserves_protected_rows_and_is_idempotent(self):
        before = self.db.snapshot(42)
        other = self.db.snapshot(99)
        preview = audit(self.db, self.root, self.plan)
        self.assertEqual(before, self.db.snapshot(42), "Подготовка не меняет базу")
        backup = self.root / preview["operation"] / "before.json"
        self.assertEqual(backup.stat().st_mode & 0o777, 0o600)
        result = apply(self.db, self.root, preview["operation"])
        after = self.db.snapshot(42)
        self.assertTrue(result["applied"])
        for key in ("tournament", "teams", "players", "registrations"):
            self.assertEqual(before["data"][key], after["data"][key])
        for old in before["data"]["matches"]:
            if old["playoff_stage"] in (None, "FINAL"):
                self.assertIn(old, after["data"]["matches"])
        quarters = [m for m in after["data"]["matches"] if m["playoff_stage"] == "QUARTER_FINAL"]
        self.assertEqual(len(quarters), 3)
        self.assertTrue(all(m["court_number"] is None and m["started_at"] is None and m["completed_at"] is None for m in quarters))
        self.assertEqual([(m["team1_id"],m["team2_id"],m["team1_games"],m["team2_games"])
                          for m in quarters], [(105,104,6,1),(103,102,6,4),(106,107,6,4)])
        semifinal = next(m for m in after["data"]["matches"] if m["id"] == 701)
        self.assertEqual((semifinal["team2_id"],semifinal["team2_player1_id"],semifinal["team2_games"]),(103,1006,2))
        self.assertEqual(after, self.db.snapshot(42))
        self.assertEqual(result, apply(self.db, self.root, preview["operation"]))
        self.assertEqual(after, self.db.snapshot(42), "Повтор не создаёт новых строк")
        self.assertEqual(other, self.db.snapshot(99))
        audit_json = self.raw("SELECT snapshot::text FROM tournament_conduct_history WHERE action='FINISHED_RESULTS';")
        self.assertNotIn('"admin_comment"', audit_json)
        self.assertNotIn('"player2_phone"', audit_json)

    def test_refuses_stale_source_without_partial_changes(self):
        preview = audit(self.db, self.root, self.plan)
        self.raw("UPDATE americano_matches_db SET team2_games=3 WHERE id=701;")
        changed = self.db.snapshot(42)
        with self.assertRaises(Refused):
            apply(self.db, self.root, preview["operation"])
        self.assertEqual(changed, self.db.snapshot(42))

    def test_sql_error_rolls_back_checkpoint_rounds_and_partial_inserts(self):
        preview = audit(self.db, self.root, self.plan)
        before = self.db.snapshot(42)
        self.raw("""CREATE FUNCTION refuse_qf() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN IF NEW.playoff_stage='QUARTER_FINAL' THEN RAISE EXCEPTION 'synthetic failure'; END IF; RETURN NEW; END $$;
            CREATE TRIGGER reject_qf BEFORE INSERT ON americano_matches_db FOR EACH ROW EXECUTE FUNCTION refuse_qf();""")
        with self.assertRaises(Refused):
            apply(self.db, self.root, preview["operation"])
        self.assertEqual(before, self.db.snapshot(42))


if __name__ == "__main__":
    unittest.main()
