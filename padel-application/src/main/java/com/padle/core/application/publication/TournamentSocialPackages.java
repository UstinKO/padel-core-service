package com.padle.core.application.publication;

import java.time.OffsetDateTime;
import java.util.Optional;

public interface TournamentSocialPackages {

    enum Format { TEAM_PLAYOFF, KING_OF_COURT, AMERICANO, GENERAL }

    enum Slot {
        PRIMARY, FINALIST, BRACKET;

        public String filename(Format format) {
            return switch (this) {
                case FINALIST -> "02-subcampeones.jpg";
                case BRACKET -> "03-cuadro-final.jpg";
                case PRIMARY -> switch (format) {
                    case TEAM_PLAYOFF -> "01-campeones.jpg";
                    case KING_OF_COURT -> "01-rey-de-la-cancha.jpg";
                    case AMERICANO -> "01-americano.jpg";
                    case GENERAL -> "01-evento.jpg";
                };
            };
        }

        public static Optional<Slot> fromFilename(String filename) {
            for (Slot slot : values()) {
                for (Format format : Format.values()) {
                    if (slot.filename(format).equals(filename)) {
                        return Optional.of(slot);
                    }
                }
            }
            return Optional.empty();
        }
    }

    record Metadata(long version, OffsetDateTime savedAt, String savedBy, Format format,
                    boolean hasFinalist, boolean hasBracket) {}

    record Content(Format format, String instagram, String telegram, byte[] primary, byte[] finalist, byte[] bracket) {
        public byte[] card(Slot slot) {
            return switch (slot) {
                case PRIMARY -> primary;
                case FINALIST -> finalist;
                case BRACKET -> bracket;
            };
        }
    }

    record Card(Format format, byte[] bytes) {}

    Optional<Metadata> findMetadata(long tournamentId);
    Optional<Metadata> save(long tournamentId, long expectedVersion, String author, Content content);
    Optional<Card> findCard(long tournamentId, long version, Slot slot);
    Optional<Content> findContent(long tournamentId, long version);
}
