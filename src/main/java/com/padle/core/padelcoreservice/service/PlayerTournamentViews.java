package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.PlayerTournamentReads;
import com.padle.core.application.tournament.PlayerTournamentReads.Registration;
import com.padle.core.application.tournament.PlayerTournamentReads.TournamentSnapshot;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.mapper.PlayerTournamentViewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerTournamentViews {

    private static final Comparator<TournamentDto> BY_START = Comparator.comparing(TournamentDto::getFechaInicio)
            .thenComparing(TournamentDto::getHoraInicio);

    private final PlayerTournamentReads tournaments;
    private final TournamentListDetails details;
    private final ParticipationRequestStore requests;
    private final PlayerTournamentViewMapper mapper;

    @Timed(name = "tournament.dashboard.visible.time", tags = {"service=tournament", "operation=dashboardVisible"})
    public List<TournamentDto> getVisibleTournamentsForPlayer(Set<Long> activeRegistrationTournamentIds) {
        return toDtos(tournaments.activeTournaments().stream()
                .filter(tournament -> upcoming(tournament.estado()))
                .filter(tournament -> tournament.visibilidad() != TournamentVisibility.SOLO_POR_ENLACE
                        || activeRegistrationTournamentIds.contains(tournament.id()))
                .toList()).stream().sorted(BY_START).toList();
    }

    public record PlayerDashboardTournaments(List<TournamentDto> historical, List<Long> activeTournamentIds) {}

    @Timed(name = "tournament.dashboard.historical.time", tags = {"service=tournament", "operation=dashboardHistorical"})
    public PlayerDashboardTournaments getHistoricalAndActiveTournamentsByPlayer(long playerId) {
        var registrations = tournaments.activeRegistrations(playerId);
        return new PlayerDashboardTournaments(historical(registrations),
                registrations.stream().map(registration -> registration.tournament().id()).toList());
    }

    public record MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                     Integer waitlistPosition, LocalDateTime registrationDate,
                                     ParticipationStatus participationStatus, boolean replacementNeeded) {
        public MyTournamentEntry(TournamentDto tournament, RegistrationStatus registrationStatus,
                                 Integer waitlistPosition, LocalDateTime registrationDate) {
            this(tournament, registrationStatus, waitlistPosition, registrationDate,
                    ParticipationStatus.NOT_REQUIRED, false);
        }
    }

    public record PlayerTournamentsOverview(List<MyTournamentEntry> upcoming, List<TournamentDto> historical) {}

    @Timed(name = "tournament.my.tournaments.time", tags = {"service=tournament", "operation=myTournaments"})
    public PlayerTournamentsOverview getMyTournamentsOverview(long playerId) {
        var registrations = tournaments.activeRegistrations(playerId);
        var upcomingRegistrations = registrations.stream()
                .filter(registration -> upcoming(registration.tournament().estado())).toList();
        var upcomingDtos = toDtos(upcomingRegistrations.stream().map(Registration::tournament).toList())
                .stream().collect(Collectors.toMap(TournamentDto::getId, Function.identity()));
        var current = requests.findCurrent(upcomingRegistrations.stream().map(Registration::id).toList())
                .stream().collect(Collectors.toMap(Request::registrationId, Function.identity()));
        var upcoming = upcomingRegistrations.stream()
                .map(registration -> upcomingEntry(registration, upcomingDtos, current))
                .sorted(Comparator.comparing(entry -> entry.tournament().getFechaInicio()))
                .toList();
        return new PlayerTournamentsOverview(upcoming, historical(registrations));
    }

    private static MyTournamentEntry upcomingEntry(Registration registration, Map<Long, TournamentDto> tournaments,
                                                    Map<Long, Request> current) {
        return new MyTournamentEntry(tournaments.get(registration.tournament().id()), registration.status(),
                registration.waitlistPosition(), registration.registrationDate(),
                Optional.ofNullable(current.get(registration.id())).map(Request::status)
                        .orElse(ParticipationStatus.NOT_REQUIRED), registration.replacementNeeded());
    }

    private List<TournamentDto> historical(List<Registration> registrations) {
        var history = registrations.stream().map(Registration::tournament)
                .filter(tournament -> tournament.estado() == TournamentStatus.CERRADO
                        || tournament.estado() == TournamentStatus.FINALIZADO
                        || tournament.estado() == TournamentStatus.CANCELADO)
                .toList();
        return toDtos(history).stream().sorted(BY_START).toList();
    }

    private List<TournamentDto> toDtos(List<TournamentSnapshot> tournaments) {
        var byId = details.load(tournaments.stream().map(TournamentSnapshot::listKey).toList());
        return tournaments.stream().map(tournament -> mapper.toDto(tournament, byId.get(tournament.id()))).toList();
    }

    private static boolean upcoming(TournamentStatus status) {
        return status == TournamentStatus.REGISTRO_ABIERTO || status == TournamentStatus.PUBLICADO;
    }
}
