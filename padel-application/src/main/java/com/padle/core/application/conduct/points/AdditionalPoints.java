package com.padle.core.application.conduct.points;

import com.padle.core.application.tournament.TournamentType;

import java.util.List;
import java.util.UUID;

/** Корректировки счёта в проведении King of Court или в индивидуальном Americano. */
public interface AdditionalPoints {
    TournamentState state(long tournamentId);
    List<Player> players(Scope scope);
    List<Integer> rounds(Scope scope);
    ScoreSheet sheet(Scope scope);
    void save(long tournamentId, Long kingId, Entry entry);

    record Scope(long id, boolean king) {
        public static Scope forKing(long kingId) {
            return new Scope(kingId, true);
        }

        public static Scope forAmericano(long tournamentId) {
            return new Scope(tournamentId, false);
        }
    }

    record TournamentState(TournamentType type, String modalidad, String status, Long kingId, boolean finishedKing) {
        public boolean supported() {
            return type == TournamentType.KING_OF_COURT && kingId != null
                    || type == TournamentType.AMERICANO && "INDIVIDUAL".equals(modalidad);
        }
    }

    record Entry(UUID id, long playerId, int roundNumber, int delta, String note, boolean cancelled) {}
    record Player(long id, String name) {}
}
