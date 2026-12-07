"""Ограниченное восстановление пропущенных QF в завершённой сетке семи пар."""
import argparse
import collections
import json
import os
from pathlib import Path
import subprocess
import uuid


class Refused(ValueError):
    pass


def require(value, message):
    if not value:
        raise Refused(message)


def integer(value):
    require(type(value) is int and value > 0, "invalid_identifier")
    return value


def literal(value):
    return "'" + str(value).replace("'", "''") + "'"


def json_sql(value):
    return literal(json.dumps(value, ensure_ascii=False, separators=(",", ":"))) + "::jsonb"


def snapshot_sql(event):
    event = integer(event)
    fields = []
    for key, table in (("teams", "americano_teams_db"), ("players", "americano_players_db"),
                       ("rounds", "americano_rounds_db"), ("matches", "americano_matches_db"),
                       ("registrations", "tournament_registrations_db")):
        fields.append(f"'{key}',(SELECT COALESCE(jsonb_agg(to_jsonb(r) ORDER BY id),'[]'::jsonb) "
                      f"FROM {table} r WHERE tournament_id={event})")
    return ("SELECT jsonb_build_object('tournament',to_jsonb(t)," + ",".join(fields)
            + f",'latestVersion',(SELECT COALESCE(max(id),0) FROM tournament_conduct_history "
              f"WHERE tournament_id={event})) FROM tournaments_db t WHERE id={event}")


def fingerprint_sql(expression):
    return f"encode(sha256(convert_to(({expression})::text,'UTF8')),'hex')"


class Database:
    def __init__(self, command=None, test_diagnostics=False):
        self.test_diagnostics = test_diagnostics
        self.command = command or ["docker", "exec", "-i", "padel-postgres", "sh", "-c",
            'exec psql -X -q -A -t -v ON_ERROR_STOP=1 -U "$POSTGRES_USER" -d "$POSTGRES_DB"']

    def execute(self, sql):
        result = subprocess.run(self.command, input="SET TIME ZONE 'UTC';\n" + sql,
                                text=True, capture_output=True, timeout=90)
        if result.returncode:
            if self.test_diagnostics:
                raise Refused(result.stderr)
            raise Refused("database_transaction_refused")
        lines = [line for line in result.stdout.splitlines() if line.startswith("{")]
        require(len(lines) == 1, "unexpected_database_response")
        return json.loads(lines[0])

    def snapshot(self, event):
        return self.execute("BEGIN READ ONLY ISOLATION LEVEL REPEATABLE READ;\n"
            f"WITH source AS ({snapshot_sql(event)}) SELECT jsonb_build_object("
            f"'data',source.jsonb_build_object,'fingerprint',"
            f"{fingerprint_sql('source.jsonb_build_object')}) FROM source;\nCOMMIT;")


def validate(data, plan):
    integer(plan["tournament"])
    require(data is not None and data["tournament"]["id"] == plan["tournament"], "wrong_tournament")
    event = data["tournament"]
    require(event["tipo"] == "AMERICANO_TEAMS" and event["estado"] == "FINALIZADO", "not_finished_team_playoff")
    require(data["latestVersion"] == integer(plan["version"]), "stale_version")
    teams = {row["team_number"]: row for row in data["teams"]}
    require(len(teams) == len(data["teams"]) == 7 and all(t["status"] == "ACTIVE" for t in teams.values()),
            "requires_seven_active_teams")
    by_id = {team["id"]: number for number, team in teams.items()}
    matches = data["matches"]
    stages = collections.Counter(m["playoff_stage"] for m in matches if m["playoff_stage"] is not None)
    require(stages == {"SEMI_FINAL": 2, "FINAL": 1}, "unexpected_existing_stages")
    require(all(m["status"] == "COMPLETED" for m in matches), "unfinished_matches")
    played = collections.Counter(t for m in matches if m["playoff_stage"] is None
                                 for t in (m["team1_id"], m["team2_id"]))
    require(played == {team: 2 for team in by_id}, "qualification_not_complete")
    rounds = {r["id"]: r for r in data["rounds"]}
    require(len(rounds) == 3 and sum(r["phase"] == "QUALIFICATION" for r in rounds.values()) == 1,
            "unexpected_rounds")
    semi = [m for m in matches if m["playoff_stage"] == "SEMI_FINAL"]
    final = next(m for m in matches if m["playoff_stage"] == "FINAL")
    sf_round = rounds[semi[0]["round_id"]]
    final_round = rounds[final["round_id"]]
    require(all(m["round_id"] == sf_round["id"] for m in semi)
            and final_round["round_number"] == sf_round["round_number"] + 1
            and sf_round["round_number"] == max(r["round_number"] for r in rounds.values()
                                               if r["phase"] == "QUALIFICATION") + 1, "unexpected_round_order")
    require({m["id"] for m in plan["semifinals"]} == {m["id"] for m in semi}, "wrong_semifinal_ids")
    require(len(plan["quarters"]) == 3 and len(plan["semifinals"]) == 2, "wrong_target_size")
    rows = plan["quarters"] + plan["semifinals"] + [plan["final"]]
    for row in rows:
        require(row["first"] in teams and row["second"] in teams and row["first"] != row["second"], "wrong_teams")
        require(len(row["games"]) == 2 and all(type(g) is int and 0 <= g <= 7 for g in row["games"])
                and row["games"][0] != row["games"][1], "wrong_score")
    expected_final = plan["final"]
    require((final["id"], by_id[final["team1_id"]], by_id[final["team2_id"]],
             [final["team1_games"], final["team2_games"]]) ==
            (expected_final["id"], expected_final["first"], expected_final["second"], expected_final["games"]),
            "final_must_remain_unchanged")
    direct = integer(plan["direct"])
    quarter_teams = [t for m in plan["quarters"] for t in (m["first"], m["second"])]
    require(len(set(quarter_teams)) == 6 and set(quarter_teams) | {direct} == set(teams)
            and direct not in quarter_teams, "wrong_direct_pass")
    winner = lambda row: row["first"] if row["games"][0] > row["games"][1] else row["second"]
    sf_teams = [t for m in plan["semifinals"] for t in (m["first"], m["second"])]
    require(collections.Counter(sf_teams) == collections.Counter([direct] + [winner(m) for m in plan["quarters"]]),
            "inconsistent_semifinals")
    require({winner(m) for m in plan["semifinals"]} == {expected_final["first"], expected_final["second"]},
            "inconsistent_finalists")
    targets = {m["id"]: m for m in plan["semifinals"]}
    destinations = []
    for row in plan["quarters"]:
        dest, slot = row["next"], row["slot"]
        require(dest in targets and type(slot) is int and slot in (1, 2), "invalid_link")
        require(targets[dest]["first" if slot == 1 else "second"] == winner(row), "wrong_winner_link")
        destinations.append((dest, slot))
    require(len(set(destinations)) == 3, "duplicate_winner_destination")
    return teams, sf_round, final_round


def history(data, operation):
    excluded = {"has_paid", "admin_comment", "player2_phone"}
    return {"status": data["tournament"]["estado"],
            "americanoFinalOrder": data["tournament"].get("americano_final_order"),
            "americano_teams_db": [{k: v for k, v in t.items() if k not in excluded} for t in data["teams"]],
            "americano_players_db": data["players"], "americano_rounds_db": data["rounds"],
            "americano_matches_db": data["matches"],
            "maintenance": {"operation": operation, "source": "organizer_confirmed_historical_results"}}


def registrations(data):
    return [[r.get(k) for k in ("id", "player_id", "status", "partner_id", "main_player_id", "is_active")]
            for r in data["registrations"]]


def write_private(path, value):
    raw = json.dumps(value, ensure_ascii=False, indent=2).encode()
    with path.open("xb") as stream:
        os.chmod(path, 0o600)
        stream.write(raw)
        stream.flush()
        os.fsync(stream.fileno())


def audit(db, root, plan):
    state = db.snapshot(integer(plan["tournament"]))
    validate(state["data"], plan)
    operation = str(uuid.uuid4())
    folder = root / operation
    folder.mkdir(parents=True, mode=0o700)
    write_private(folder / "before.json", {"operation": operation, "plan": plan, **state})
    return {"mode": "audit", "databaseChanges": False, "operation": operation,
            "fingerprint": state["fingerprint"], "qualifiedTeams": 7,
            "quarterfinalsToAdd": 3, "semifinalsToCorrect": 2, "finalPreserved": True}


def apply_sql(saved):
    data, plan, operation = saved["data"], saved["plan"], saved["operation"]
    teams, sf_round, final_round = validate(data, plan)
    event = integer(plan["tournament"])
    text = ["BEGIN; SET LOCAL lock_timeout='10s'; SET LOCAL statement_timeout='45s';",
            "DO $repair$ DECLARE before_state jsonb; after_state jsonb; qf_round bigint; "
            "added_ids bigint[] := '{}'; new_match bigint; already_done boolean; BEGIN",
            f"PERFORM id FROM tournaments_db WHERE id={event} FOR UPDATE;",
            f"SELECT EXISTS(SELECT 1 FROM tournament_conduct_history WHERE tournament_id={event} "
            f"AND request_key={literal(operation)}::uuid AND action='FINISHED_RESULTS') INTO already_done;",
            "IF already_done THEN RETURN; END IF;",
            f"PERFORM id FROM americano_matches_db WHERE tournament_id={event} ORDER BY id FOR UPDATE;",
            f"PERFORM id FROM americano_rounds_db WHERE tournament_id={event} ORDER BY id FOR UPDATE;",
            f"PERFORM id FROM americano_teams_db WHERE tournament_id={event} ORDER BY id FOR UPDATE;",
            f"SELECT source.jsonb_build_object INTO before_state FROM ({snapshot_sql(event)}) source;",
            f"IF {fingerprint_sql('before_state')} <> {literal(saved['fingerprint'])} "
            "THEN RAISE EXCEPTION 'stale_repair_snapshot'; END IF;",
            f"INSERT INTO tournament_conduct_history(tournament_id,action,actor_name,snapshot,registrations) "
            f"VALUES({event},'CHECKPOINT_FINISHED_RESULTS','Восстановление истории',"
            f"{json_sql(history(data, operation))},{json_sql(registrations(data))});",
            f"UPDATE americano_rounds_db SET round_number=round_number+1,updated_at=localtimestamp "
            f"WHERE id={integer(final_round['id'])} AND tournament_id={event};",
            f"UPDATE americano_rounds_db SET round_number=round_number+1,updated_at=localtimestamp "
            f"WHERE id={integer(sf_round['id'])} AND tournament_id={event};",
            "INSERT INTO americano_rounds_db(tournament_id,round_number,status,points_per_match,is_doubles,courts,phase,created_at,updated_at) "
            f"VALUES({event},{sf_round['round_number']},'COMPLETED',{sf_round['points_per_match']},true,3,'PLAYOFF',localtimestamp,localtimestamp) "
            "RETURNING id INTO qf_round;"]
    for number, row in enumerate(plan["quarters"], 1):
        first, second = teams[row["first"]], teams[row["second"]]
        a, b = row["games"]
        values = ["qf_round", str(event), str(number),
                  str(first["id"]), str(second["id"]), str(first["player1_id"]),
                  str(first.get("player2_id") or "NULL"), str(second["player1_id"]), str(second.get("player2_id") or "NULL"),
                  str(a), str(b), str(int(a > b)), str(int(b > a)), "true", "'COMPLETED'", "'QUARTER_FINAL'",
                  "true", "true", "false", "false", str(row["next"]), str(row["slot"]), "localtimestamp", "localtimestamp"]
        text.append("INSERT INTO americano_matches_db(round_id,tournament_id,match_number,team1_id,team2_id,"
                    "team1_player1_id,team1_player2_id,team2_player1_id,team2_player2_id,team1_games,team2_games,"
                    "team1_score,team2_score,is_doubles,status,playoff_stage,pairing_confirmed,playoff_play_started,"
                    "playoff_pair_changed,priority,next_match_id,next_match_slot,created_at,updated_at) VALUES("
                    + ",".join(values) + ") RETURNING id INTO new_match; added_ids:=array_append(added_ids,new_match);")
    for row in plan["semifinals"]:
        first, second = teams[row["first"]], teams[row["second"]]
        a, b = row["games"]
        finalist = row["first"] if a > b else row["second"]
        slot = 1 if finalist == plan["final"]["first"] else 2
        fields = {"team1_id": first["id"], "team2_id": second["id"], "team1_player1_id": first["player1_id"],
                  "team1_player2_id": first.get("player2_id"), "team2_player1_id": second["player1_id"],
                  "team2_player2_id": second.get("player2_id"), "team1_games": a, "team2_games": b,
                  "team1_score": int(a > b), "team2_score": int(b > a),
                  "next_match_id": plan["final"]["id"], "next_match_slot": slot}
        assignments = [f"{k}={v if v is not None else 'NULL'}" for k, v in fields.items()]
        assignments += ["playoff_pair_changed=true", "pairing_confirmed=true", "note=NULL", "updated_at=localtimestamp"]
        text.append("UPDATE americano_matches_db SET " + ",".join(assignments)
                    + f" WHERE id={integer(row['id'])} AND tournament_id={event};")
    # Эти проверки выполняются до COMMIT, а не после потенциально частичной записи.
    text += [f"SELECT source.jsonb_build_object INTO after_state FROM ({snapshot_sql(event)}) source;",
             "IF before_state->'tournament' <> after_state->'tournament' "
             "OR before_state->'teams' <> after_state->'teams' OR before_state->'players' <> after_state->'players' "
             "OR before_state->'registrations' <> after_state->'registrations' THEN RAISE EXCEPTION 'protected_rows_changed'; END IF;",
             "IF (SELECT jsonb_agg(m ORDER BY (m->>'id')::bigint) FROM jsonb_array_elements(before_state->'matches') m "
             "WHERE m->>'playoff_stage' IS NULL OR m->>'playoff_stage'='FINAL') <> "
             "(SELECT jsonb_agg(m ORDER BY (m->>'id')::bigint) FROM jsonb_array_elements(after_state->'matches') m "
             "WHERE m->>'playoff_stage' IS NULL OR m->>'playoff_stage'='FINAL') THEN RAISE EXCEPTION 'qualification_or_final_changed'; END IF;",
             "IF jsonb_array_length(after_state->'matches') <> jsonb_array_length(before_state->'matches')+3 "
             "OR cardinality(added_ids)<>3 OR jsonb_array_length(after_state->'rounds')<>4 "
             "THEN RAISE EXCEPTION 'wrong_restored_counts'; END IF;",
             f"INSERT INTO tournament_conduct_history(tournament_id,action,actor_name,snapshot,registrations,request_key) "
             f"SELECT {event},'FINISHED_RESULTS','Восстановление истории',jsonb_build_object("
             "'status',after_state->'tournament'->>'estado','americanoFinalOrder',after_state->'tournament'->'americano_final_order',"
             "'americano_rounds_db',after_state->'rounds','americano_matches_db',after_state->'matches',"
             "'americano_players_db',after_state->'players','americano_teams_db',"
             "(SELECT jsonb_agg(t - '{has_paid,admin_comment,player2_phone}'::text[] ORDER BY (t->>'id')::bigint) "
             "FROM jsonb_array_elements(after_state->'teams') t),"
             f"'maintenance',{json_sql({'operation': operation, 'source': 'organizer_confirmed_historical_results'})}),"
             f"{json_sql(registrations(data))},{literal(operation)}::uuid;",
             "END $repair$; COMMIT;",
             f"SELECT jsonb_build_object('applied',true,'historyVersion',max(id)) FROM tournament_conduct_history "
             f"WHERE tournament_id={event} AND request_key={literal(operation)}::uuid AND action='FINISHED_RESULTS';"]
    return "\n".join(text)


def apply(db, root, operation):
    require(str(uuid.UUID(operation)) == operation, "invalid_operation")
    folder = root / operation
    saved = json.loads((folder / "before.json").read_text())
    require(saved["operation"] == operation, "wrong_operation")
    if (folder / "after.json").exists():
        recorded = json.loads((folder / "after.json").read_text())
        require(db.snapshot(saved["plan"]["tournament"]) == recorded, "restored_state_has_changed")
    result = db.execute(apply_sql(saved))
    require(result.get("applied") and result.get("historyVersion"), "missing_audit_record")
    after = db.snapshot(saved["plan"]["tournament"])
    if not (folder / "after.json").exists():
        write_private(folder / "after.json", after)
    return {"mode": "apply", "operation": operation, **result,
            "quarterfinals": 3, "semifinals": 2, "final": 1, "finalPreserved": True}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("audit", "apply"))
    parser.add_argument("--operation")
    args = parser.parse_args()
    root = Path("/opt/padel-app/maintenance/playoff-history")
    root.mkdir(parents=True, exist_ok=True, mode=0o700)
    root.chmod(0o700)
    db = Database()
    try:
        require(args.mode != "apply" or args.operation is not None, "operation_required")
        raw_plan = os.environ.get("REPAIR_PLAN", "")
        require(len(raw_plan) <= 8192, "plan_too_large")
        result = audit(db, root, json.loads(raw_plan)) if args.mode == "audit" else apply(db, root, args.operation)
        print("PLAYOFF_HISTORY=" + json.dumps(result, sort_keys=True))
    except (Refused, ValueError, KeyError, OSError, subprocess.SubprocessError) as error:
        print("PLAYOFF_HISTORY_REFUSED: состояние или план требуют проверки; данные и SQL не выводятся")
        if isinstance(error, Refused):
            print("REASON=" + str(error))
        raise SystemExit(1)


if __name__ == "__main__":
    main()
