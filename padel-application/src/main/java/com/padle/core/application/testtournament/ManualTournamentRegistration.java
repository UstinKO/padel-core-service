package com.padle.core.application.testtournament;

import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.testtournament.TestTournamentRoster.Stats;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public interface ManualTournamentRegistration {
    Result register(long tournamentId, List<Player> players, @Nullable UUID requestKey,
                    Supplier<String> guestPasswordHash);

    record Player(@Nullable Long id, @Nullable String nombre, @Nullable String apellido,
                  @Nullable String telefono, @Nullable PlayingSide playingSide) {
        public static Player existing(long id) {
            return new Player(id, null, null, null, null);
        }
    }

    sealed interface Result permits Registered, Rejected, Failed {}

    record Registered(long tournamentId, List<Long> playerIds, int position, Stats stats) implements Result {}

    record Rejected(Reason reason) implements Result {}

    record Failed(Throwable cause, @Nullable String sqlState) implements Result {}

    enum Reason {
        ALREADY_REGISTERED, AMBIGUOUS_PHONE, FULL, NAME_REQUIRED, PLAYER_MISSING, PREVIOUS_PAIR_ACTIVE,
        REQUEST_CONFLICT, REQUIRES_DOUBLES, REQUIRES_SINGLES, SAME_PLAYER, TOURNAMENT_MISSING
    }
}
