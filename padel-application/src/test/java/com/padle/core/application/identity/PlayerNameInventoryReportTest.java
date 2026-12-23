package com.padle.core.application.identity;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PlayerNameInventoryReportTest {
    @Test
    void proposesWithoutChangingLatinFieldsAndSeparatesProfilesWithoutIdentityMerge() {
        var snapshot = new PlayerNameInventory.Snapshot(List.of(
                profile(1, "Иван", "Иванов", true, false, false),
                profile(2, "Ivan", "Ivanov", true, false, false),
                profile(3, "Ivаn", "Peña", true, true, false),
                profile(4, "Евгений", "Петров", false, true, true)),
                List.of(new PlayerNameInventory.DetachedCandidate(2026, "TEST", "fixture", "Отдельный кандидат")));
        var report = PlayerNameInventoryReport.prepare(snapshot, Instant.EPOCH);
        assertThat(report.approvalStatus()).isEqualTo("REVIEW_REQUIRED");
        assertThat(report.ruleVersion()).endsWith("unapproved");
        assertThat(report.profiles()).extracting(PlayerNameInventoryReport.Row::id).containsExactly(1L, 3L, 4L);
        assertThat(report.profiles().get(0).firstNameProposal()).isEqualTo("Ivan");
        assertThat(report.profiles().get(0).sameProposedNameIds()).containsExactly(2L);
        assertThat(report.profiles().get(1).lastNameProposal()).isEqualTo("Peña");
        assertThat(report.profiles().get(2).firstNameProposal()).isEqualTo("Evgeniy");
        assertThat(report.profiles().get(2).reviewReasons()).contains("MERGED_SEPARATE_REVIEW");
        assertThat(report.summary().allProfiles()).isEqualTo(4);
        assertThat(report.summary().reviewProfiles()).isEqualTo(3);
        assertThat(report.detachedCandidates()).hasSize(1);
        assertThat(snapshot.profiles().get(0).firstName()).isEqualTo("Иван");
    }

    @Test
    void unsupportedEmptyAndLongNamesRemainForManualReview() {
        var snapshot = new PlayerNameInventory.Snapshot(List.of(
                profile(1, "张伟", "Unknown", true, false, false),
                profile(2, "", "", true, true, false),
                profile(3, "Ж".repeat(100), "Test", true, false, false)), List.of());
        var report = PlayerNameInventoryReport.prepare(snapshot, Instant.EPOCH);
        assertThat(report.profiles()).hasSize(3);
        assertThat(report.profiles()).allSatisfy(row -> assertThat(row.reviewReasons()).contains("FIRST_NAME_MANUAL"));
        assertThat(report.profiles().get(0).firstNameProposal()).isEqualTo("张伟");
    }

    @Test
    void latinSpellingAndAccentsAreNeverRewrittenByProposalTable() {
        assertThat(PlayerNameInventoryReport.suggest("Alexander")).isEqualTo("Alexander");
        assertThat(PlayerNameInventoryReport.suggest("Jose\u0301")).isEqualTo("Jose\u0301");
        assertThat(PlayerNameInventoryReport.suggest("Александр")).isEqualTo("Aleksandr");
        assertThat(PlayerNameInventoryReport.suggest("Женя")).isEqualTo("Zhenya");
    }

    private PlayerNameInventory.Profile profile(long id, String first, String last, boolean active, boolean guest, boolean merged) {
        return new PlayerNameInventory.Profile(id, first, last, active, guest, merged, 4);
    }
}
