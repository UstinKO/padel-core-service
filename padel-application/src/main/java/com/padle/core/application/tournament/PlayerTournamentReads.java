package com.padle.core.application.tournament;

import com.padle.core.application.registration.RegistrationStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public interface PlayerTournamentReads {

    List<TournamentSnapshot> activeTournaments();

    List<Registration> activeRegistrations(long playerId);

    record Registration(Long id, TournamentSnapshot tournament, RegistrationStatus status,
                        Integer waitlistPosition, LocalDateTime registrationDate, boolean replacementNeeded) {}

    record TournamentSnapshot(Long id, Long clubId, Long ownerId, String nombre,
                              LocalDate fechaInicio, LocalTime horaInicio, String duracion,
                              Integer durationMinutes, String timeZone, GenderFormat generoFormato,
                              Nivel categoriaNivel, TournamentType tipo, Modalidad modalidad,
                              Integer cupoMax, BigDecimal precio, String moneda, TournamentStatus estado,
                              LocalDateTime deadlineCancelacion, String cancellationDeadlineFormatted,
                              String infoDetallada, String contactoOrganizador, String organizerName,
                              String organizerPhone, String organizerCountry, String organizerContactOriginal,
                              String paymentInstructions, String faqUrl, LocalDateTime createdAt,
                              LocalDateTime updatedAt, Long createdBy, Boolean isActive, Boolean testTournament,
                              Boolean mostrarNivel, TournamentVisibility visibilidad) {

        public TournamentListDetails.Key listKey() {
            return new TournamentListDetails.Key(id, clubId, modalidad);
        }
    }
}
