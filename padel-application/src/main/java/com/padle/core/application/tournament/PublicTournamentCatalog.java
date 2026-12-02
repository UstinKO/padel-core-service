package com.padle.core.application.tournament;

import com.padle.core.application.registration.RegistrationStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

public interface PublicTournamentCatalog {
    record Event(Long id, Long clubId, Long ownerId, String nombre, LocalDate fechaInicio, LocalTime horaInicio,
                 String timeZone, String duracion, GenderFormat generoFormato, String categoriaNivel,
                 TournamentType tipo, Modalidad modalidad, Integer cupoMax, BigDecimal precio, String moneda,
                 TournamentStatus estado, LocalDateTime deadlineCancelacion, String infoDetallada,
                 TournamentListDetails.Details details) {
        public boolean registrationOpen() {
            return estado == TournamentStatus.REGISTRO_ABIERTO;
        }

        public int available() {
            return cupoMax == null || details.inscritosActuales() == null ? 0 : Math.max(0, cupoMax - details.inscritosActuales());
        }
    }

    record Page(List<Event> events, long totalElements, int totalPages) {
        public Page { events = List.copyOf(events); }
    }

    record Participation(Long eventId, RegistrationStatus status) {}

    Page page(PublicCatalogFilter filter, int page, int size);

    Page upcoming(LocalDate today, int limit);

    List<Event> calendar(LocalDate from, LocalDate to);

    List<Participation> participation(long playerId, LocalDate from, LocalDate to);
}
