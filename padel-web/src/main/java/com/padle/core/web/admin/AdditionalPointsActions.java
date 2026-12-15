package com.padle.core.web.admin;

import com.padle.core.application.conduct.history.ConductVersions.PointsAuditEntry;
import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.conduct.points.AdditionalPoints.Player;
import org.springframework.security.core.Authentication;

import java.util.List;
import java.util.UUID;

public interface AdditionalPointsActions {
    Editor editor(Long tournamentId, boolean finishedResults, Authentication authentication);

    void add(Long tournamentId, boolean finishedResults, Change change, Authentication authentication);

    void edit(Long tournamentId, boolean finishedResults, UUID id, Change change, Authentication authentication);

    void cancel(Long tournamentId, boolean finishedResults, UUID id, Authentication authentication);

    record Editor(long conductVersion, List<Player> players, List<Integer> rounds,
                  List<Entry> entries, List<PointsAuditEntry> history) {}

    record Change(long playerId, int roundNumber, int delta, String note) {}
}
