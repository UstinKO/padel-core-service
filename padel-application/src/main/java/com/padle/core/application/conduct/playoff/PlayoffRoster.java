package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.EventState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.PairMember;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RegistrationState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.registration.RegistrationPairPositions;
import com.padle.core.application.registration.RegistrationSource;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;

/** Состав команд, приём пар из регистраций и связь отметок оплаты и явки с турниром. */
@RequiredArgsConstructor
public class PlayoffRoster {
    private static final System.Logger LOG = System.getLogger(PlayoffRoster.class.getName());
    private final TeamPlayoffWrites storage;
    private final TeamPlayoffParticipants participants;
    private final TournamentRegistrations registrationViews;
    private final SoloRosterTeams soloRosterTeams;

    /**
     * Ручное добавление команды через поиск игрока. Каждый из двух игроков — либо существующий
     * {@code id} (найденный через {@code GET .../players/search}), либо данные для создания нового
     * с дедупом по телефону ({@link TeamPlayoffParticipants#resolveGuest}).
     * Вместо прямого создания {@link TeamState} сначала строится пара
     * {@link RegistrationState} (как обычная парная регистрация с сайта), затем вызывается
     * {@link #addTeamFromRegistration} — так команда видна на странице «Оплаты и посещаемость»,
     * которая читает только {@code RegistrationState}.
     */
    TeamState addTeam(Long tournamentId, PlayoffTeamInput.NewTeam req) {
        EventState tournament = storage.lockTournament(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found: " + tournamentId));
        validateTournamentType(tournament);
        if (storage.hasCircleRounds(tournamentId)) {
            throw ConductCommandFailure.rejected("round_robin.error.format");
        }

        Participant player1 = resolvePlayerForNewTeam(req.getPlayer1Id(), req.getPlayer1Nombre(),
                req.getPlayer1Apellido(), req.getPlayer1Telefono(), "Jugador 1");
        Participant player2 = resolvePlayerForNewTeam(req.getPlayer2Id(), req.getPlayer2Nombre(),
                req.getPlayer2Apellido(), req.getPlayer2Telefono(), "Jugador 2");

        if (player1.getId().equals(player2.getId())) {
            throw ConductCommandFailure.rejected("Jugador 1 y Jugador 2 no pueden ser la misma persona");
        }
        if (isPlayerAlreadyOnActiveTeam(tournamentId, player1.getId())) {
            throw ConductCommandFailure.rejected("El jugador ya está registrado en otro equipo de este torneo");
        }
        // Проверка выше покрывает только player1 — без этой проверки игрок, уже стоящий player2
        // в другой команде, оказался бы сразу в двух активных командах.
        if (isPlayerAlreadyOnActiveTeam(tournamentId, player2.getId())) {
            throw ConductCommandFailure.rejected("El compañero ya está registrado en otro equipo de este torneo");
        }

        RegistrationState mainReg = createConfirmedPairRegistration(tournament, player1, player2);

        TeamState team = addTeamFromRegistration(tournamentId, mainReg.getId(),
                Boolean.TRUE.equals(req.getHasPaid()), Boolean.TRUE.equals(req.getAttended()));

        team.setRegistrationSource(parseSource(req.getRegistrationSource()));
        team.setAdminComment(req.getAdminComment());
        return storage.saveTeam(team);
    }

    private Participant resolvePlayerForNewTeam(Long id, String nombre, String apellido, String telefono, String label) {
        if (id != null) {
            return storage.participant(id)
                    .orElseThrow(() -> ConductCommandFailure.notFound(label + " not found: " + id));
        }
        if (isBlank(nombre) || isBlank(apellido) || isBlank(telefono)) {
            throw ConductCommandFailure.rejected(label + ": seleccione un jugador existente o complete nombre, apellido y teléfono");
        }
        return participants.resolveGuest(nombre.trim(), apellido.trim(), telefono.trim());
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    /**
     * Создаёт или восстанавливает пару {@link RegistrationState} (по одной записи на игрока, обе
     * {@code CONFIRMED}) — как обычная парная регистрация с сайта
     * ({@code DoubleTournamentRegistrationService.registerWithExistingPartner}), но без
     * писем веб-регистрации. Ручное добавление координатором учитывает лимит состава.
     */
    private RegistrationState createConfirmedPairRegistration(EventState tournament,
                                                                     Participant player1, Participant player2) {
        int occupied = Math.toIntExact(storage.confirmedPairs(tournament.getId()));
        if (occupied >= tournament.getCupoMax()) {
            throw ConductCommandFailure.rejected("registration.reserve.full");
        }
        int position = occupied + 1;
        UUID pairBookingId = UUID.randomUUID();
        LocalDateTime bookedAt = LocalDateTime.now();
        createOrRestorePairMember(tournament, player2, player1, player1.getId(), pairBookingId, position, bookedAt);
        return createOrRestorePairMember(tournament, player1, player2, player1.getId(), pairBookingId, position, bookedAt);
    }

    private RegistrationState createOrRestorePairMember(EventState tournament, Participant player,
                                                              Participant partner, Long mainPlayerId,
                                                              UUID pairBookingId, int position, LocalDateTime bookedAt) {
        var previous = storage.registration(tournament.getId(), player.getId());
        if (previous.filter(row -> Boolean.TRUE.equals(row.getIsActive())).isPresent()) {
            throw ConductCommandFailure.rejected(
                    player.getNombreCompleto() + " ya tiene una inscripción activa en este torneo");
        }
        var member = new PairMember(tournament, player, partner, mainPlayerId, pairBookingId, position, bookedAt);
        return storage.saveConfirmedMember(member, previous);
    }

    TeamState updateTeam(Long teamId, PlayoffTeamInput.EditTeam req) {
        TeamState team = storage.team(teamId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Team not found: " + teamId));
        storage.lockTournament(team.getTournament().getId());

        if (req.getPlayer2Id() != null || req.getPlayer2Name() != null || Boolean.FALSE.equals(req.getAttended())) {
            protectEarlyQualification(team.getTournament().getId());
        }
        if (req.getPlayer2Id() != null) {
            Participant player2 = storage.participant(req.getPlayer2Id())
                    .orElseThrow(() -> ConductCommandFailure.notFound("Player2 not found"));
            team.replacePlayer2(player2);
            team.setPlayer2Name(null);
            team.setPlayer2Phone(null);
        } else if (req.getPlayer2Name() != null) {
            team.replacePlayer2(null);
            team.setPlayer2Name(req.getPlayer2Name());
            team.setPlayer2Phone(req.getPlayer2Phone());
        }

        if (req.getRegistrationSource() != null) {
            team.setRegistrationSource(parseSource(req.getRegistrationSource()));
        }
        if (req.getHasPaid() != null) {
            team.setHasPaid(req.getHasPaid());
        }
        if (req.getAttended() != null) {
            boolean previouslyAttended = Boolean.TRUE.equals(team.getAttended());
            boolean hasStarted = storage.matches(team.getTournament().getId())
                    .stream().anyMatch(m -> (m.getStartedAt() != null || m.getCompletedAt() != null || m.isCompleted())
                            && (Objects.equals(team.getId(), m.getTeam1Id()) || Objects.equals(team.getId(), m.getTeam2Id())));
            if (!previouslyAttended && req.getAttended() && !hasStarted && team.getReadyAt() == null) team.setReadyAt(LocalDateTime.now());
            if (!req.getAttended() && !hasStarted) team.setReadyAt(null);
            team.setAttended(req.getAttended());
            soloRosterTeams.recordAttendance(team, req.getAttended());
        }
        if (req.getAdminComment() != null) {
            team.setAdminComment(req.getAdminComment());
        }

        return storage.saveTeam(team);
    }

    void removeTeam(Long teamId) {
        TeamState team = storage.team(teamId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Team not found: " + teamId));

        protectEarlyQualification(team.getTournament().getId());
        boolean hasMatches = !storage.matches(team.getTournament().getId())
                .stream()
                .filter(m -> team.getId().equals(m.getTeam1Id()) || team.getId().equals(m.getTeam2Id()))
                .toList().isEmpty();

        if (hasMatches) {
            throw ConductCommandFailure.rejected("No se puede eliminar un equipo que ya tiene partidos asignados");
        }

        storage.deleteTeam(team);
    }

    /** Отменяет {@link #markNoShow} — команда снова становится активной. */
    TeamState cancelNoShow(Long teamId) {
        TeamState team = storage.team(teamId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Team not found: " + teamId));
        protectEarlyQualification(team.getTournament().getId());
        if (team.getStatus() != AmericanoPlayerStatus.NO_SHOW) {
            throw ConductCommandFailure.rejected("El equipo " + team.getDisplayName() + " no está marcado como no presentado");
        }
        team.setStatus(AmericanoPlayerStatus.ACTIVE);
        return storage.saveTeam(team);
    }

    Optional<RoundState> findEarlyRound(Long tournamentId, String note) {
        return storage.rounds(tournamentId, TournamentPhase.PLAYOFF).stream()
                .filter(round -> note.equals(round.getNote())).findFirst();
    }

    void protectEarlyQualification(Long tournamentId) {
        if (findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE).isPresent()) {
            throw ConductCommandFailure.rejected("team_playoff.early.fixed");
        }
    }

    EventState getTournament(Long tournamentId) {
        return storage.tournament(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found: " + tournamentId));
    }

    void validateTournamentType(EventState t) {
        boolean isNewFormat = t.getTipo() == TournamentType.AMERICANO_TEAMS
                || (t.getTipo() == TournamentType.AMERICANO && t.getModalidad() == Modalidad.DOBLES);
        if (!isNewFormat) {
            throw ConductCommandFailure.rejected("El torneo no es de tipo Americano Parejas");
        }
    }

    /**
     * Импортирует подтверждённые пары из RegistrationState в TeamState.
     * Пропускает пары, которые уже зарегистрированы как команда (по player1).
     */
    int importFromRegistrations(Long tournamentId) {
        protectEarlyQualification(tournamentId);
        EventState tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        List<RegistrationState> allRegs = storage.orderedRegistrations(tournamentId)
                .stream()
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .filter(r -> Boolean.TRUE.equals(r.getIsDoubleRegistration())
                        && (r.getStatus() == RegistrationStatus.CONFIRMED
                        || r.getStatus() == RegistrationStatus.PARTNER_INVITED
                        || r.getStatus() == RegistrationStatus.PAIR_REGISTERED))
                .collect(Collectors.toList());

        // Если mainPlayerId == null — игрок сам является главным, используем его собственный ID
        Map<Long, List<RegistrationState>> byMain = allRegs.stream()
                .collect(Collectors.groupingBy(r ->
                        r.getMainPlayerId() != null ? r.getMainPlayerId() : r.getPlayer().getId()));

        var importedTeams = new HashSet<Long>();
        for (Map.Entry<Long, List<RegistrationState>> entry : byMain.entrySet()) {
            Long mainPlayerId = entry.getKey();
            List<RegistrationState> group = entry.getValue();

            RegistrationState mainReg = group.stream()
                    .filter(r -> r.getPlayer().getId().equals(mainPlayerId)
                            && (r.getStatus() == RegistrationStatus.CONFIRMED
                                || r.getStatus() == RegistrationStatus.PARTNER_INVITED
                                || r.getStatus() == RegistrationStatus.PAIR_REGISTERED))
                    .findFirst().orElse(null);

            if (mainReg == null) continue;
            if (isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId)) continue;

            RegistrationState partnerReg = group.stream()
                    .filter(r -> !r.getPlayer().getId().equals(mainPlayerId))
                    .findFirst().orElse(null);

            // Та же пара может вернуться с переставленными ролями (например, после отмены
            // и повторной регистрации) — проверяем и партнёра, чтобы не создать дубль команды.
            Long partnerId = partnerReg != null ? partnerReg.getPlayer().getId()
                    : (mainReg.getPartner() != null ? mainReg.getPartner().getId() : null);
            if (partnerId == null && (mainReg.getPartnerFirstName() == null || mainReg.getPartnerFirstName().isBlank())) continue;
            if (isPlayerAlreadyOnActiveTeam(tournamentId, partnerId)) {
                LOG.log(System.Logger.Level.WARNING, "Skipping import of pair (main player {0}) for tournament {1}: partner {2} already on another team",
                        mainPlayerId, tournamentId, partnerId);
                continue;
            }

            importedTeams.add(storage.saveTeam(buildTeamFromPair(tournament, mainReg, partnerReg, false, false)).getId());
        }

        soloRosterTeams.refreshImported(tournamentId, importedTeams);
        LOG.log(System.Logger.Level.INFO, "Импортировано {0} команд из регистраций турнира {1}", importedTeams.size(), tournamentId);
        return importedTeams.size();
    }

    /** Зарегистрирована ли уже пара с этим главным игроком как TeamState. */
    boolean isRegisteredAsTeam(Long tournamentId, Long mainPlayerId) {
        return isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId);
    }

    /** Синхронизирует команды после сохранения всех строк оплат и явки участников. */
    void syncPaymentStatusForTournament(Long tournamentId) {
        soloRosterTeams.refresh(tournamentId);
    }

    void syncPaymentStatusForTournament(Long tournamentId, Set<Long> presenceChanges) {
        soloRosterTeams.refresh(tournamentId, presenceChanges);
    }

    /**
     * Точечный аналог {@link #importFromRegistrations} для одной пары: координатор отмечает
     * оплату/присутствие на странице оплат и нажимает «Добавить команду». Массовый импорт
     * также сохраняет отметки регистраций; здесь начальные значения задаёт вызывающий код.
     */
    TeamState addTeamFromRegistration(Long tournamentId, Long registrationId,
                                                  boolean hasPaid, boolean attended) {
        protectEarlyQualification(tournamentId);
        EventState tournament = getTournament(tournamentId);
        validateTournamentType(tournament);

        RegistrationState mainReg = storage.registration(registrationId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Registration not found: " + registrationId));

        if (!Boolean.TRUE.equals(mainReg.getIsDoubleRegistration())) {
            throw ConductCommandFailure.rejected("La inscripción no es una pareja");
        }
        if (mainReg.getStatus() != RegistrationStatus.CONFIRMED
                && mainReg.getStatus() != RegistrationStatus.PARTNER_INVITED
                && mainReg.getStatus() != RegistrationStatus.PAIR_REGISTERED) {
            throw ConductCommandFailure.rejected("La inscripción no está confirmada");
        }

        Long mainPlayerId = mainReg.getPlayer().getId();
        if (isPlayerAlreadyOnActiveTeam(tournamentId, mainPlayerId)) {
            throw ConductCommandFailure.rejected("Este equipo ya fue agregado al torneo");
        }

        RegistrationState partnerReg = storage.orderedRegistrations(tournamentId)
                .stream()
                .filter(r -> mainPlayerId.equals(r.getMainPlayerId()) && !r.getPlayer().getId().equals(mainPlayerId))
                .filter(r -> Boolean.TRUE.equals(r.getIsActive()))
                .filter(r -> mainReg.getPairBookingId() == null || mainReg.getPairBookingId().equals(r.getPairBookingId()))
                .findFirst().orElse(null);

        // Проверяем и партнёра: проверка выше покрывает только главного игрока, а пара,
        // повторно записавшаяся с переставленными ролями, задублировалась бы, если партнёр
        // этой регистрации уже player1/player2 другой команды.
        Long partnerId = partnerReg != null ? partnerReg.getPlayer().getId()
                : (mainReg.getPartner() != null ? mainReg.getPartner().getId() : null);
        if (partnerId == null && (mainReg.getPartnerFirstName() == null || mainReg.getPartnerFirstName().isBlank())) {
            throw ConductCommandFailure.rejected("solo.error.single");
        }
        if (isPlayerAlreadyOnActiveTeam(tournamentId, partnerId)) {
            throw ConductCommandFailure.rejected("El compañero ya fue agregado a otro equipo de este torneo");
        }

        TeamState team = storage.saveTeam(buildTeamFromPair(tournament, mainReg, partnerReg, hasPaid, attended));
        LOG.log(System.Logger.Level.INFO, "Team added from registration {0} for tournament {1}: {2}", registrationId, tournamentId, team.getDisplayName());
        return team;
    }

    private TeamState buildTeamFromPair(EventState tournament, RegistrationState mainReg,
                                             RegistrationState partnerReg, boolean hasPaid, boolean attended) {
        Participant player2 = partnerReg != null ? partnerReg.getPlayer() : mainReg.getPartner();
        String p2Name = player2 == null ? buildPartnerName(mainReg) : null;
        String p2Phone = player2 == null ? mainReg.getPartnerPhone() : null;

        int nextNum = resolveTeamNumberFromRegistration(tournament.getId(), mainReg);
        boolean recordedInRegistrations = Boolean.TRUE.equals(mainReg.getAttended()) && (partnerReg == null
                ? Boolean.TRUE.equals(mainReg.getPartnerAttended()) : Boolean.TRUE.equals(partnerReg.getAttended()));
        LocalDateTime ready = recordedInRegistrations ? mainReg.pairReadyAt(partnerReg) : attended ? LocalDateTime.now() : null;

        return storage.createTeam(TeamDraft.builder()
                .tournament(tournament)
                .player1(mainReg.getPlayer())
                .player2(player2)
                .player2Name(p2Name)
                .player2Phone(p2Phone)
                .teamNumber(nextNum)
                .currentPosition(0)
                .status(AmericanoPlayerStatus.ACTIVE)
                .registrationSource(RegistrationSource.WEBSITE)
                .hasPaid(hasPaid)
                .attended(attended)
                .readyAt(ready)
                .build());
    }

    /**
     * Номер команды должен совпадать с «Posición» пары на странице оплат — не с сырым
     * {@link RegistrationState#getPosition()} (там возможны дубли и пропуски из-за отменённых
     * и пересозданных регистраций), а с тем же нормализованным номером, который видит
     * координатор ({@link RegistrationPairPositions}, общий с
     * {@code PaymentService.getPaymentManagementData}). Если у пары нет нормализованной позиции
     * (регистрация не в статусе, который показывается на странице оплат) или вычисленный номер
     * уже занят другой командой турнира (ручной {@link #addTeam} вперемешку с
     * {@link #addTeamFromRegistration}/{@link #importFromRegistrations}), берётся следующий
     * свободный номер по счётчику.
     */
    private int resolveTeamNumberFromRegistration(Long tournamentId, RegistrationState mainReg) {
        Integer position = RegistrationPairPositions.computeDisplayedPositions(registrationViews.orderedPairPositions(tournamentId))
                .get(storage.registrationGroup(mainReg));
        if (position != null && !storage.hasTeamNumber(tournamentId, position)) {
            return position;
        }
        if (position != null) {
            LOG.log(System.Logger.Level.WARNING, "Team number {0} for tournament {1} already taken — falling back to next free number", position, tournamentId);
        }
        return storage.maxTeamNumber(tournamentId).orElse(0) + 1;
    }

    /**
     * Игрок не может одновременно состоять в двух активных командах турнира. Проверяются
     * и {@code player1Id}, и {@code player2Id}: та же пара может перезаписаться с переставленными
     * ролями главного игрока и партнёра (например, после отмены и повторной регистрации).
     */
    private boolean isPlayerAlreadyOnActiveTeam(Long tournamentId, Long playerId) {
        if (playerId == null) {
            return false;
        }
        return storage.hasCaptain(tournamentId, playerId)
                || storage.hasPartner(tournamentId, playerId);
    }

    private String buildPartnerName(RegistrationState reg) {
        String first = reg.getPartnerFirstName() != null ? reg.getPartnerFirstName() : "";
        String last  = reg.getPartnerLastName()  != null ? reg.getPartnerLastName()  : "";
        return (first + " " + last).trim();
    }

    private RegistrationSource parseSource(String src) {
        if (src == null || src.isBlank()) return null;
        try {
            return RegistrationSource.valueOf(src.toUpperCase());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    TeamState getActiveTeam(Long teamId) {
        TeamState team = storage.team(teamId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Team not found: " + teamId));
        if (team.getStatus() != AmericanoPlayerStatus.ACTIVE) {
            throw ConductCommandFailure.rejected("El equipo no está activo: " + team.getDisplayName());
        }
        return team;
    }
}
