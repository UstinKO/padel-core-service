package com.padle.core.application.tournament;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Optional;

public record TournamentCard(Long id, Long ownerId, Long createdBy, LocalDateTime createdAt, LocalDateTime updatedAt,
                             Boolean isActive, Boolean testTournament, String cancellationDeadlineFormatted,
                             Integer pairTermsVersion, Fields fields) {

    public TournamentAccessContext accessContext() {
        return new TournamentAccessContext(id, ownerId, fields.clubId());
    }

    public TournamentListDetails.Key listKey() {
        return new TournamentListDetails.Key(id, fields.clubId(), fields.modalidad());
    }

    public static LocalDateTime effectiveCancellationDeadline(LocalDate date, LocalTime time, LocalDateTime deadline) {
        return Optional.ofNullable(deadline).orElseGet(() -> date.atTime(time).minusHours(24));
    }

    public record Fields(Long clubId, String nombre, LocalDate fechaInicio, LocalTime horaInicio,
                         String duracion, Integer durationMinutes, String timeZone,
                         GenderFormat generoFormato, Nivel categoriaNivel, TournamentType tipo, Modalidad modalidad,
                         Integer cupoMax, BigDecimal precio, String moneda, TournamentStatus estado,
                         LocalDateTime deadlineCancelacion, String infoDetallada, Contact contact,
                         String paymentInstructions, String faqUrl, Boolean mostrarNivel, TournamentVisibility visibilidad,
                         Boolean mostrarParticipantes) {
    }

    public record Contact(String contactoOrganizador, String organizerName, String organizerPhone,
                          String organizerCountry, String organizerContactOriginal) {
    }

    public static String generateName(GenderFormat gender, Nivel level) {
        if (gender == null) {
            return level == null ? "Torneo" : level.getDisplay();
        }
        return level == null ? gender.getValue() : gender.getValue() + " · " + level.getDisplay();
    }
}
