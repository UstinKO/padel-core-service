package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.web.admin.AdminController;

import com.padle.core.application.tournament.EventFormat;

import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.service.ClubService;
import com.padle.core.padelcoreservice.service.OrganizerOrganizationService;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ui.ExtendedModelMap;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminTournamentListTest {
    private static final LocalDate FROM = LocalDate.of(2026, 11, 12);
    private static final LocalDate TO = LocalDate.of(2026, 11, 15);

    @Mock private TournamentService tournaments;
    @Mock private TournamentAccessService access;
    @Mock private ClubService clubs;
    @Mock private TeamPlayoffService playoff;
    @Mock private OrganizerOrganizationService organizations;
    @InjectMocks private AdminController controller;

    @Test
    void combinesClubAndFormatWithInclusiveStartDates() {
        Owner admin = owner(OwnerRole.SUPER_ADMIN);
        TournamentDto first = event(1, 3, 8, FROM, TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES);
        TournamentDto last = event(2, 3, 8, TO, TournamentType.AMERICANO, Modalidad.DOBLES);
        when(tournaments.getAllTournaments()).thenReturn(List.of(first, last,
                event(3, 3, 8, TO, TournamentType.AMERICANO, Modalidad.INDIVIDUAL),
                event(4, 9, 8, TO, TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES),
                event(5, 3, 8, TO.plusDays(1), TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES)));
        doCallRealMethod().when(access).canManage(any(), any(), any());

        var model = list(admin, 3L, EventFormat.AMERICANO_PAIRS, FROM, TO);
        assertThat(listed(model)).containsExactly(first, last);
        assertThat(model.get("resultCount")).isEqualTo(2);
    }

    @Test
    void supportsOpenBoundsAndRejectsReversedPeriod() {
        Owner admin = owner(OwnerRole.SUPER_ADMIN);
        TournamentDto first = event(1, 3, 8, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL);
        TournamentDto last = event(2, 3, 8, TO, TournamentType.KING_OF_COURT, Modalidad.INDIVIDUAL);
        when(tournaments.getAllTournaments()).thenReturn(List.of(first, last));
        doCallRealMethod().when(access).canManage(any(), any(), any());

        assertThat(listed(list(admin, null, null, TO, null))).containsExactly(last);
        assertThat(listed(list(admin, null, null, null, FROM))).containsExactly(first);
        var invalid = list(admin, null, null, TO, FROM);
        assertThat(invalid.get("invalidPeriod")).isEqualTo(true);
        assertThat(listed(invalid)).isEmpty();
    }

    @Test
    void clubScopeCannotBeExpandedByResetOrDirectQuery() {
        Owner clubAdmin = owner(OwnerRole.CLUB_ADMIN);
        clubAdmin.setClubId(3L);
        TournamentDto own = event(1, 3, 8, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL);
        when(tournaments.getTournamentsForOwner(clubAdmin.getId(), false)).thenReturn(List.of(own));
        doCallRealMethod().when(access).canManage(any(), any(), any());

        assertThat(listed(list(clubAdmin, null, null, null, null))).containsExactly(own);
        var foreign = list(clubAdmin, 9L, null, null, null);
        assertThat(listed(foreign)).isEmpty();
        assertThat(foreign.get("filterClubs")).isEqualTo(Map.of(3L, "Club 3"));
        verifyNoInteractions(clubs);
    }

    @Test
    void organizerOnlySeesManagedEventsEvenWithAllClubs() {
        Owner organizer = owner(OwnerRole.ORGANIZER);
        TournamentDto own = event(1, 3, 8, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL);
        when(tournaments.getAllTournaments()).thenReturn(List.of(own,
                event(2, 9, 11, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL)));
        doCallRealMethod().when(access).canManage(any(), any(), any());

        assertThat(listed(list(organizer, null, null, null, null))).containsExactly(own);
        assertThat(listed(list(organizer, 9L, null, null, null))).isEmpty();
    }

    @Test
    void matchesDeclaredLevelsAndCombinesAllFilters() {
        Owner admin = owner(OwnerRole.SUPER_ADMIN);
        TournamentDto single = pair(1, "C7", GenderFormat.MASCULINO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto upper = pair(2, "C8_C7", GenderFormat.MASCULINO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto lower = pair(3, "C7_C6", GenderFormat.MASCULINO, TournamentStatus.CANCELADO, false);
        TournamentDto adjacent = pair(4, "C6", GenderFormat.MASCULINO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto female = pair(5, "D7_D8", GenderFormat.FEMENINO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto sum = pair(6, "SUMA_16", GenderFormat.MIXTO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto all = pair(7, "TODOS", GenderFormat.MIXTO, TournamentStatus.REGISTRO_ABIERTO, true);
        TournamentDto past = pair(8, "C7", GenderFormat.MASCULINO, TournamentStatus.REGISTRO_ABIERTO, true);
        past.setFechaInicio(LocalDate.of(2020, 1, 1));
        when(tournaments.getAllTournaments()).thenReturn(List.of(single, upper, lower, adjacent, female, sum, all, past));
        doCallRealMethod().when(access).canManage(any(), any(), any());

        assertThat(listed(list(admin, null, null, null, null, null, Nivel.C7, null)))
                .containsExactly(single, upper, lower, past);
        assertThat(listed(list(admin, null, null, null, null, null, Nivel.D7, null))).containsExactly(female);
        assertThat(listed(list(admin, null, null, null, null, null, Nivel.TODOS, null))).containsExactly(all);
        assertThat(listed(list(admin, null, null, null, null, null, Nivel.C7_C6, null))).containsExactly(lower);
        assertThat(listed(list(admin, null, null, null, null, null, null, TournamentStatus.CANCELADO)))
                .containsExactly(lower);
        assertThat(listed(list(admin, null, null, null, null, null, null, TournamentStatus.REGISTRO_ABIERTO)))
                .contains(past);
        var model = list(admin, 3L, EventFormat.AMERICANO_PAIRS, FROM, TO,
                GenderFormat.MASCULINO, Nivel.C7, TournamentStatus.REGISTRO_ABIERTO);
        assertThat(listed(model)).containsExactly(single, upper);
        assertThat(model.get("resultCount")).isEqualTo(2);
    }

    @Test
    void completedTournamentKeepsConductActionOnlyWhenPlayoffWasSaved() {
        Owner organizer = owner(OwnerRole.ORGANIZER);
        TournamentDto finished = pair(1, "C6", GenderFormat.MASCULINO, TournamentStatus.FINALIZADO, true);
        TournamentDto withoutConduct = pair(2, "C6", GenderFormat.MASCULINO, TournamentStatus.FINALIZADO, true);
        TournamentDto deactivated = pair(3, "C6", GenderFormat.MASCULINO, TournamentStatus.FINALIZADO, false);
        TournamentDto foreign = pair(4, "C6", GenderFormat.MASCULINO, TournamentStatus.FINALIZADO, true);
        finished.setFechaInicio(LocalDate.of(2024, 1, 1));
        foreign.setOwnerId(9L);
        when(tournaments.getAllTournaments()).thenReturn(List.of(finished, withoutConduct, deactivated, foreign));
        doCallRealMethod().when(access).canManage(any(), any(), any());
        when(playoff.findConductIds(List.of(1L, 2L))).thenReturn(Set.of(1L));

        var model = list(organizer, null, null, null, null);
        assertThat(listed(model)).containsExactly(finished, withoutConduct, deactivated);
        assertThat((List<?>) model.get("tournaments")).extracting(row -> (Boolean) ((Map<?, ?>) row).get("teamPlayoffConduct"))
                .containsExactly(true, false, false);
    }

    @Test
    void organizerFilterUsesEventOwnerTogetherWithExistingFilters() {
        Owner admin = owner(OwnerRole.SUPER_ADMIN);
        TournamentDto selected = event(1, 3, 8, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL);
        when(tournaments.getAllTournaments()).thenReturn(List.of(selected,
                event(2, 3, 9, FROM, TournamentType.PADEL_CLINIC, Modalidad.INDIVIDUAL)));
        var model = new ExtendedModelMap();
        controller.listTournaments(model, admin, 3L, EventFormat.PADEL_CLINIC, FROM, TO,
                null, null, null, 8L);
        assertThat(listed(model)).containsExactly(selected);
        assertThat(model.get("selectedOrganizerId")).isEqualTo(8L);
        assertThat(model.get("filtersActive")).isEqualTo(true);
    }

    private static TournamentDto pair(long id, String level, GenderFormat gender, TournamentStatus status, boolean active) {
        TournamentDto event = event(id, 3, 8, FROM, TournamentType.AMERICANO_TEAMS, Modalidad.DOBLES);
        event.setCategoriaNivel(level);
        event.setGeneroFormato(gender);
        event.setEstado(status);
        event.setIsActive(active);
        return event;
    }

    private ExtendedModelMap list(Owner owner, Long clubId, EventFormat format, LocalDate from, LocalDate to) {
        return list(owner, clubId, format, from, to, null, null, null);
    }

    private ExtendedModelMap list(Owner owner, Long clubId, EventFormat format, LocalDate from, LocalDate to,
                                  GenderFormat gender, Nivel level, TournamentStatus status) {
        var model = new ExtendedModelMap();
        controller.listTournaments(model, owner, clubId, format, from, to, gender, level, status, null);
        return model;
    }

    private static List<TournamentDto> listed(ExtendedModelMap model) {
        return ((List<?>) model.get("tournaments")).stream()
                .map(row -> (TournamentDto) ((Map<?, ?>) row).get("tournament"))
                .toList();
    }

    private static Owner owner(OwnerRole role) {
        Owner owner = new Owner();
        owner.setId(8L);
        owner.setRole(role);
        return owner;
    }

    private static TournamentDto event(long id, long club, long owner, LocalDate date,
                                       TournamentType type, Modalidad modalidad) {
        return TournamentDto.builder().id(id).clubId(club).ownerId(owner).clubNombre("Club " + club)
                .fechaInicio(date).tipo(type).modalidad(modalidad).build();
    }
}
