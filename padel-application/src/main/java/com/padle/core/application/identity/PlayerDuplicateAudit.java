package com.padle.core.application.identity;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@RequiredArgsConstructor
public class PlayerDuplicateAudit {
    public enum Match { PHONE, TELEGRAM, NAME }
    public record Group(Match matchType, String matchKey, List<Profile> members) {}
    public record Summary(long totalRecords, long duplicateGroupsCount, long uniquePlayersEstimate,
                          Map<String, Long> recordsPerPlayerDistribution) {}
    public record Report(Summary summary, List<Group> exactDuplicates, List<Group> probableDuplicates,
                         List<Profile> partnerFlowSuspects, Map<String, Long> sourceBreakdown) {}

    private final PlayerDuplicateAuditSource source;
    private static final int NATIONAL_PHONE_DIGITS = 10;
    private static final int MIN_COMPARABLE_PHONE_DIGITS = 6;

    @Transactional(readOnly = true)
    public Report buildReport() {
        var snapshot = source.snapshot();
        var players = snapshot.profiles();
        var partnerInviteCreatedIds = snapshot.partnerInviteCreatedIds();

        List<Group> exactDuplicates = Stream.concat(
                        groupBy(players, this::normalizedPhone, Match.PHONE).stream(),
                        groupBy(players, this::normalizedTelegram, Match.TELEGRAM).stream())
                .toList();

        List<Group> probableDuplicates = groupBy(players, this::normalizedName, Match.NAME)
                .stream()
                .filter(nameGroup -> !fullyCoveredByAnyGroup(nameGroup, exactDuplicates))
                .toList();

        List<Profile> partnerFlowSuspects = players.stream()
                .filter(p -> partnerInviteCreatedIds.contains(p.id()))
                .toList();

        Map<String, Long> sourceBreakdown = players.stream()
                .collect(Collectors.groupingBy(p -> classifySource(p, partnerInviteCreatedIds), Collectors.counting()));

        Summary summary = buildSummary(players.size(), exactDuplicates, probableDuplicates);

        return new Report(summary, exactDuplicates, probableDuplicates, partnerFlowSuspects, sourceBreakdown);
    }

    private List<Group> groupBy(
            List<Profile> players,
            Function<Profile, Optional<String>> keyExtractor,
            Match matchType) {
        Map<String, List<Profile>> byKey = players.stream()
                .filter(p -> keyExtractor.apply(p).isPresent())
                .collect(Collectors.groupingBy(p -> keyExtractor.apply(p).orElseThrow()));

        return byKey.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> new Group(
                        matchType,
                        entry.getKey(),
                        entry.getValue()))
                .toList();
    }

    private boolean fullyCoveredByAnyGroup(Group group, List<Group> otherGroups) {
        Set<Long> memberIds = group.members().stream().map(Profile::id).collect(Collectors.toSet());
        return otherGroups.stream()
                .map(other -> other.members().stream().map(Profile::id).collect(Collectors.toSet()))
                .anyMatch(otherIds -> otherIds.containsAll(memberIds));
    }

    private Optional<String> normalizedPhone(Profile player) {
        String raw = player.telefono();
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() < MIN_COMPARABLE_PHONE_DIGITS) {
            return Optional.empty();
        }
        String normalized = digits.length() > NATIONAL_PHONE_DIGITS
                ? digits.substring(digits.length() - NATIONAL_PHONE_DIGITS)
                : digits;
        return Optional.of(normalized);
    }

    private Optional<String> normalizedTelegram(Profile player) {
        String raw = player.telegramUsername();
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(raw.trim().toLowerCase(Locale.ROOT));
    }

    private Optional<String> normalizedName(Profile player) {
        String nombre = player.nombre() == null ? "" : player.nombre();
        String apellido = player.apellido() == null ? "" : player.apellido();
        String combined = (nombre + " " + apellido).trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        return combined.isBlank() ? Optional.empty() : Optional.of(combined);
    }

    private String classifySource(Profile player, Set<Long> partnerInviteCreatedIds) {
        if (player.isGuestAccount()) {
            return "ADMIN_GUEST";
        }
        if (player.oauth2User()) {
            return "OAUTH2";
        }
        if (partnerInviteCreatedIds.contains(player.id())) {
            return "PARTNER_INVITE";
        }
        return "SELF_REGISTERED";
    }

    private Summary buildSummary(
            int totalRecords,
            List<Group> exactDuplicates,
            List<Group> probableDuplicates) {
        UnionFind unionFind = new UnionFind();
        Stream.concat(exactDuplicates.stream(), probableDuplicates.stream())
                .forEach(group -> unionFind.unionAll(group.members().stream().map(Profile::id).toList()));

        Collection<List<Long>> components = unionFind.components();
        long duplicateGroupsCount = components.size();
        long extraRecords = components.stream().mapToLong(members -> members.size() - 1L).sum();
        long uniquePlayersEstimate = totalRecords - extraRecords;

        Map<String, Long> distribution = components.stream()
                .collect(Collectors.groupingBy(
                        members -> members.size() >= 4 ? "4+" : String.valueOf(members.size()),
                        Collectors.counting()));

        return new Summary(totalRecords, duplicateGroupsCount, uniquePlayersEstimate, distribution);
    }

    /**
     * Простой union-find по id игроков — объединяет записи, попавшие в одну и ту же группу
     * (точную или вероятную), чтобы посчитать реальное число затронутых "людей", а не сумму
     * размеров пересекающихся групп.
     */
    private static final class UnionFind {
        private final Map<Long, Long> parent = new HashMap<>();

        long find(long id) {
            parent.putIfAbsent(id, id);
            long root = id;
            while (parent.get(root) != root) {
                root = parent.get(root);
            }
            parent.put(id, root);
            return root;
        }

        void unionAll(List<Long> ids) {
            if (ids.isEmpty()) {
                return;
            }
            long first = find(ids.get(0));
            for (Long id : ids) {
                parent.put(find(id), first);
            }
        }

        Collection<List<Long>> components() {
            return parent.keySet().stream()
                    .collect(Collectors.groupingBy(this::find))
                    .values();
        }
    }
}
