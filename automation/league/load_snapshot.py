"""Load a verified 1-PADEL SQLite snapshot into the site PostgreSQL database."""

import argparse
import json
from pathlib import Path
import sqlite3
import subprocess
import sys


def text(value):
    if value is None:
        return "NULL"
    return f"convert_from(decode('{str(value).encode().hex()}', 'hex'), 'UTF8')"


def array(values):
    return f"ARRAY[{','.join(values)}]"


def inserts(table, columns, rows, output):
    for row in rows:
        print(f"INSERT INTO {table} ({columns}) SELECT {', '.join(row)} WHERE "
              "NOT EXISTS (SELECT 1 FROM community_league_snapshot);", file=output)


def statements(snapshot, output):
    with sqlite3.connect(snapshot.resolve().as_uri() + "?mode=ro", uri=True) as db:
        db.row_factory = sqlite3.Row
        metadata, = db.execute("SELECT * FROM snapshot").fetchall()
        players = db.execute("SELECT * FROM ratings").fetchall()
        refs = {(row["format"], row["legacy_player_id"]): row["ref"] for row in players}
        events = db.execute("SELECT * FROM rating_events ORDER BY position").fetchall()

        print("BEGIN;\nLOCK TABLE community_league_snapshot IN SHARE ROW EXCLUSIVE MODE;", file=output)
        print(f"""
DO $league$
BEGIN
  IF EXISTS (SELECT 1 FROM community_league_snapshot WHERE source_sha256 <> {text(metadata['source_sha256'])}) THEN
    RAISE EXCEPTION 'A different league snapshot is already loaded';
  END IF;
END
$league$;
""", file=output)

        inserts("community_league_player", "ref, label, league, baseline, archived", (
            (text(row["ref"]), text(row["label"]), str(row["league"]) if row["league"] else "NULL",
             str(row["rating"]), "TRUE" if row["archived"] else "FALSE") for row in players
        ), output)
        archive = db.execute("SELECT * FROM match_archive ORDER BY played_at, legacy_id").fetchall()
        positions = {row["legacy_id"]: row["position"] for row in events if row["kind"] == "game"}
        for row in archive:
            if not row["counted"]:
                continue
            game = json.loads(row["payload"])
            initial = array(map(str, game["result"]["before"]))
            final = array(map(str, game["result"]["after"]))
            participants = array(text(refs[(row["format"], player)]) for player in game["players"])
            legacy_day = (game.get("legacy_day") or {}).get("id")
            inserts("community_league_game",
                    "id, position, played_at, players, score_a, score_b, opening, closing, archive_day",
                    [(text(row["legacy_id"]), str(positions[row["legacy_id"]]), text(row["played_at"]) + "::timestamptz",
                      participants, *map(str, game["score"]), initial, final, text(legacy_day))], output)

        sections = [
            ("source", [metadata]),
            ("players", players),
            ("rating", events),
            ("matches", archive),
            ("records", db.execute("SELECT * FROM archive_records ORDER BY position").fetchall()),
        ]
        for section, rows in sections:
            inserts("community_league_archive", "section, position, payload", (
                (text(section), str(position), text(row["payload"]) + "::jsonb")
                for position, row in enumerate(rows, 1)
            ), output)

        inserts("community_league_snapshot", "singleton, cutoff, source_sha256",
                [("TRUE", text(metadata["as_of"]) + "::timestamptz", text(metadata["source_sha256"]))], output)
        print("COMMIT;", file=output)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("snapshot", type=Path)
    parser.add_argument("--sql", action="store_true", help="Output SQL to standard output")
    args = parser.parse_args()
    if args.sql:
        statements(args.snapshot, sys.stdout)
        return

    # PGDATABASE, PGHOST and authentication use the operator's existing psql configuration.
    with subprocess.Popen(["psql", "-X", "--quiet", "--set", "ON_ERROR_STOP=1"], stdin=subprocess.PIPE,
                          encoding="utf-8") as connection:
        try:
            statements(args.snapshot, connection.stdin)
        except (OSError, ValueError, sqlite3.Error, KeyError):
            connection.stdin.close()
            raise
        connection.stdin.close()
        if connection.wait():
            raise SystemExit(connection.returncode)


if __name__ == "__main__":
    main()
