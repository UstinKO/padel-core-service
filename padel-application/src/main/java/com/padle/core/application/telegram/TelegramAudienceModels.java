package com.padle.core.application.telegram;

import com.padle.core.application.tournament.Nivel;
import java.util.List;
import java.util.Set;

public final class TelegramAudienceModels {
    private TelegramAudienceModels() {}
    public enum Group { ALL, MAIN, RESERVE, UNPAIRED, PENDING }
    public enum Availability { AVAILABLE, NOT_CONNECTED, WHATSAPP, GUEST, INACTIVE, OUTSIDE_PILOT, DISABLED }
    public record Candidate(long playerId, String name, Nivel category, Set<Group> groups, Availability availability, String language) {
        public Candidate(long playerId, String name, Nivel category, Set<Group> groups, Availability availability) {
            this(playerId, name, category, groups, availability, "es");
        }
    }
    public record Audience(Long tournamentId, String name, boolean globalAccess, List<Candidate> candidates) {}
    public record Selection(Long tournamentId,
            Set<Group> groups,
            Set<Nivel> categories,
            Set<Long> includedPlayerIds,
            Set<Long> excludedPlayerIds,
            String text) {}
    public record Preview(String text, List<Candidate> recipients, List<Candidate> unavailable,
                          int selectedCount, boolean sendingAvailable) {}
}
