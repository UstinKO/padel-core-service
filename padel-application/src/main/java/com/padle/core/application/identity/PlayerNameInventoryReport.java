package com.padle.core.application.identity;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** Предложения для ручной проверки. Этот тип не является разрешением на применение. */
public final class PlayerNameInventoryReport {
    public static final String RULE_VERSION = "ru-proposal-v1-unapproved";
    private static final String CYRILLIC = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя";
    private static final List<String> LATIN = List.of("a", "b", "v", "g", "d", "e", "yo", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p", "r", "s", "t", "u", "f", "kh", "ts", "ch", "sh", "shch", "", "y", "", "e", "yu", "ya");
    private static final Map<Integer, String> TABLE = IntStream.range(0, CYRILLIC.length()).boxed()
            .collect(Collectors.toUnmodifiableMap(CYRILLIC::codePointAt, LATIN::get));

    private PlayerNameInventoryReport() {}

    public static Report prepare(PlayerNameInventory.Snapshot snapshot, Instant generatedAt) {
        var proposals = snapshot.profiles().stream().map(profile -> new Proposal(profile,
                suggest(profile.firstName()), suggest(profile.lastName()))).toList();
        var names = proposals.stream().filter(proposal -> valid(proposal.first()) && valid(proposal.last()))
                .collect(Collectors.groupingBy(PlayerNameInventoryReport::key,
                        Collectors.mapping(proposal -> proposal.profile().id(), Collectors.toList())));
        var rows = proposals.stream().filter(proposal -> needsReview(proposal.profile()))
                .map(proposal -> row(proposal, names.getOrDefault(key(proposal), List.of())))
                .toList();
        var profiles = snapshot.profiles();
        return new Report(generatedAt, RULE_VERSION, "REVIEW_REQUIRED", new Summary(profiles.size(), rows.size(),
                profiles.stream().filter(PlayerNameInventory.Profile::active).count(),
                profiles.stream().filter(PlayerNameInventory.Profile::guest).count(),
                profiles.stream().filter(profile -> !profile.active()).count(),
                profiles.stream().filter(PlayerNameInventory.Profile::merged).count()), rows,
                snapshot.detachedCandidates());
    }

    static String suggest(String value) {
        if (PlayerNameRules.latin(value)) return value;
        var chars = PlayerNameRules.normalize(value).codePoints().toArray();
        var result = new StringBuilder();
        for (int i = 0; i < chars.length; i++) {
            var code = chars[i];
            var replacement = TABLE.get(Character.toLowerCase(code));
            if (replacement == null) {
                result.appendCodePoint(code);
            } else if (Character.isUpperCase(code) && !replacement.isEmpty()) {
                boolean title = i + 1 < chars.length && Character.isLowerCase(chars[i + 1]);
                result.append(title ? replacement.substring(0, 1).toUpperCase(Locale.ROOT) + replacement.substring(1)
                        : replacement.toUpperCase(Locale.ROOT));
            } else result.append(replacement);
        }
        return result.toString();
    }

    private static boolean valid(String value) {
        return value != null && !value.isBlank() && value.length() <= 100 && PlayerNameRules.latin(value);
    }

    private static boolean needsReview(PlayerNameInventory.Profile profile) {
        return !valid(profile.firstName()) || !valid(profile.lastName());
    }

    private static String key(Proposal proposal) {
        return (PlayerNameRules.normalize(Objects.requireNonNullElse(proposal.first(), "")).strip() + "\u0000"
                + PlayerNameRules.normalize(Objects.requireNonNullElse(proposal.last(), "")).strip()).toLowerCase(Locale.ROOT);
    }

    private static Row row(Proposal proposal, List<Long> matches) {
        var profile = proposal.profile();
        var collisions = matches.stream().filter(id -> id != profile.id()).toList();
        var reasons = Stream.of("REVIEW_REQUIRED",
                        !valid(proposal.first()) ? "FIRST_NAME_MANUAL" : "",
                        !valid(proposal.last()) ? "LAST_NAME_MANUAL" : "",
                        !collisions.isEmpty() ? "NAME_COLLISION_NO_MERGE" : "",
                        profile.merged() ? "MERGED_SEPARATE_REVIEW" : !profile.active() ? "INACTIVE_SEPARATE_REVIEW" : "")
                .filter(reason -> !reason.isEmpty()).toList();
        return new Row(profile.id(), profile.firstName(), profile.lastName(), proposal.first(), proposal.last(),
                profile.active(), profile.guest(), profile.merged(), profile.registrations(), reasons, collisions);
    }

    private record Proposal(PlayerNameInventory.Profile profile, String first, String last) {}
    public record Summary(long allProfiles, long reviewProfiles, long activeProfiles, long guestProfiles,
                          long inactiveProfiles, long mergedProfiles) {}
    public record Row(long id, String firstNameBefore, String lastNameBefore, String firstNameProposal,
                      String lastNameProposal, boolean active, boolean guest, boolean merged, long registrations,
                      List<String> reviewReasons, List<Long> sameProposedNameIds) {}
    public record Report(Instant generatedAt, String ruleVersion, String approvalStatus, Summary summary,
                         List<Row> profiles, List<PlayerNameInventory.DetachedCandidate> detachedCandidates) {}
}
