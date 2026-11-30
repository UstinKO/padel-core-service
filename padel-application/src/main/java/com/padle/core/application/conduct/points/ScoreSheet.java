package com.padle.core.application.conduct.points;

import com.padle.core.application.conduct.points.AdditionalPoints.Entry;
import com.padle.core.application.conduct.points.AdditionalPoints.Scope;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

public record ScoreSheet(List<Entry> entries, Map<Long, PointsTotal> totals, Set<Long> legacyPlayers) {
    public static final int LEGACY_PENALTY = -10;

    public static ScoreSheet from(Scope scope, List<Entry> stored, List<Long> legacy) {
        var entries = new ArrayList<>(stored);
        var storedIds = stored.stream().map(Entry::id).collect(Collectors.toSet());
        for (long playerId : legacy) {
            UUID key = legacyId(scope, playerId);
            if (!storedIds.contains(key)) {
                entries.add(new Entry(key, playerId, 0, LEGACY_PENALTY, "", false));
            }
        }
        return new ScoreSheet(List.copyOf(entries), summarize(entries), Set.copyOf(legacy));
    }

    private static UUID legacyId(Scope scope, long playerId) {
        String key = "late-arrival/" + (scope.king() ? "king/" : "americano/") + scope.id() + "/" + playerId;
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<Long, PointsTotal> summarize(List<Entry> entries) {
        var stages = new HashMap<Long, TreeMap<Integer, Long>>();
        for (Entry entry : entries) {
            if (!entry.cancelled()) {
                stages.computeIfAbsent(entry.playerId(), key -> new TreeMap<>())
                        .merge(entry.roundNumber(), (long) entry.delta(), Long::sum);
            }
        }
        return stages.entrySet().stream().collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, item -> {
            var byStage = item.getValue().entrySet().stream()
                    .map(stage -> new PointsTotal.Stage(stage.getKey(), stage.getValue())).toList();
            return new PointsTotal(byStage.stream().mapToLong(PointsTotal.Stage::points).sum(), byStage);
        }));
    }

    public PointsTotal points(long playerId) {
        return totals.getOrDefault(playerId, PointsTotal.EMPTY);
    }

    public long base(long playerId, int previousTotal) {
        return (long) previousTotal - (legacyPlayers.contains(playerId) ? LEGACY_PENALTY : 0);
    }

    public long total(long playerId, int previousTotal) {
        return base(playerId, previousTotal) + points(playerId).total();
    }
}
