package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.EventState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.Participant;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Fixture;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Pair;
import com.padle.core.engines.playoff.PlayoffFormat;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.engines.playoff.QualificationCompletion;
import com.padle.core.engines.playoff.QualificationSchedule;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayoffTournamentCommands implements PlayoffConduct, PlayoffMatchOperations {
    private static final System.Logger LOG = System.getLogger("com.padle.core.padelcoreservice.service.americano.TeamPlayoffService");
    private final PlayoffStageTransitions stages;
    private final TeamPlayoffWrites storage;
    private final TeamPlayoffMatchCommands matchCommands;
    private final TeamPlayoffParticipants participants;
    private final PlayoffRoster roster;
    private final PlayoffEvents events;
    private final PlayoffMatchingEngine matchingEngine;
    private final TeamQualificationScheduling qualificationScheduling;
    private final TeamPlayoffQuarterFinals quarterFinals;
    private final PlayoffPhaseQueries phases;
    private final TeamPlayoffReads reads;

    @Transactional
    @ConductChange(value = ConductAction.MATCH_PARTICIPANT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState linkHistoricalParticipant(Long matchId, int side, String expectedName, Long playerId,
                                                  String firstName, String lastName) {
        MatchState match = getHistoricalMatch(matchId);
        if (!unlinkedPartnerName(match, side).equals(expectedName)) {
            throw ConductCommandFailure.rejected("admin.playoff.participant.unavailable");
        }
        Participant player;
        if (playerId == null) {
            player = participants.createHistoricalGuest(firstName, lastName);
        } else {
            player = storage.participant(playerId).filter(Participant::isActivo)
                    .orElseThrow(() -> ConductCommandFailure.rejected("admin.playoff.participant.player_unavailable"));
        }
        boolean alreadyInMatch = Stream.of(match.getTeam1Player1(), match.getTeam1Player2(),
                        match.getTeam2Player1(), match.getTeam2Player2())
                .filter(Objects::nonNull).anyMatch(assigned -> assigned.getId().equals(player.getId()));
        if (alreadyInMatch) {
            throw ConductCommandFailure.rejected("admin.playoff.participant.already_in_match");
        }
        if (side == 1) {
            match.replaceTeam1Player2(player);
        } else {
            match.replaceTeam2Player2(player);
        }
        return storage.saveMatch(match);
    }

    private MatchState getHistoricalMatch(Long matchId) {
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found"));
        if (match.getTournament().getTipo() != TournamentType.AMERICANO_TEAMS || match.getRound().getPhase() == null
                || !match.isCompleted() || match.getTeam1Games() == null || match.getTeam2Games() == null) {
            throw ConductCommandFailure.rejected("admin.playoff.participant.unavailable");
        }
        return match;
    }

    private String unlinkedPartnerName(MatchState match, int side) {
        if (side != 1 && side != 2) {
            throw ConductCommandFailure.rejected("admin.playoff.participant.unavailable");
        }
        Participant assigned = side == 1 ? match.getTeam1Player2() : match.getTeam2Player2();
        Participant captain = side == 1 ? match.getTeam1Player1() : match.getTeam2Player1();
        Long teamId = side == 1 ? match.getTeam1Id() : match.getTeam2Id();
        if (assigned != null || captain == null || teamId == null) {
            throw ConductCommandFailure.rejected("admin.playoff.participant.unavailable");
        }
        return storage.team(teamId)
                .filter(team -> team.getTournament().getId().equals(match.getTournament().getId()))
                .filter(team -> team.getPlayer1() != null && team.getPlayer1().getId().equals(captain.getId()))
                .map(TeamState::getPlayer2Name).filter(name -> !name.isBlank())
                .orElseThrow(() -> ConductCommandFailure.rejected("admin.playoff.participant.unavailable"));
    }

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public TeamState addTeam(Long tournamentId, PlayoffTeamInput.NewTeam req) {
        return roster.addTeam(tournamentId, req);
    }

    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public TeamState updateTeam(Long teamId, PlayoffTeamInput.EditTeam req) {
        return roster.updateTeam(teamId, req);
    }

    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public void removeTeam(Long teamId) {
        roster.removeTeam(teamId);
    }

    /**
     * Отмечает команду как «не пришла»: она исключается из подсчёта активных команд
     * (квалификация/плей-офф), но не удаляется из базы и истории. Блокируется, если у команды
     * уже есть хотя бы один матч квалификации (неважно, завершён он или нет): не исключаем
     * задним числом команду, которая уже могла повлиять на результат соперника.
     */
    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public TeamState markNoShow(Long teamId) {
        TeamState team = roster.getActiveTeam(teamId);
        roster.protectEarlyQualification(team.getTournament().getId());

        if (!getTeamQualMatches(team.getTournament().getId(), teamId).isEmpty()) {
            throw ConductCommandFailure.rejected(
                    "El equipo " + team.getDisplayName() + " ya tiene partidos de calificación — no se puede marcar como no presentado");
        }

        team.setStatus(AmericanoPlayerStatus.NO_SHOW);
        TeamState saved = storage.saveTeam(team);
        tryAutoCompleteQualification(team.getTournament().getId());
        return saved;
    }

    @Transactional
    @ConductChange(value = ConductAction.ROSTER, subject = ConductSubject.AMERICANO_TEAM)
    public TeamState cancelNoShow(Long teamId) {
        return roster.cancelNoShow(teamId);
    }

    public List<Team> getTeams(Long tournamentId) {
        return reads.teams(tournamentId);
    }

    public Set<Long> findConductIds(List<Long> tournamentIds) {
        return reads.conductIds(tournamentIds);
    }

    public boolean isQualificationStarted(Long tournamentId) {
        return phases.isQualificationStarted(tournamentId);
    }

    public boolean isPlayoffStarted(Long tournamentId) {
        return phases.isPlayoffStarted(tournamentId);
    }

    /** Первичный посев после квалификации. Раннее назначение 1/8 выполняется отдельно для каждой пары. */
    public boolean canInitPlayoff(Long tournamentId) {
        return phases.canInitPlayoff(tournamentId);
    }

    /**
     * Отмечает фазу квалификации как готовую к старту.
     * Раунд квалификации — единый логический контейнер фазы (не пакет матчей):
     * матчи добавляются в него по одному, по мере готовности команд (см. {@link #createQualificationMatch}).
     * Идемпотентна — повторный вызов не ошибка, а no-op на уже созданном раунде.
     */
    @Transactional
    @ConductChange(ConductAction.QUALIFICATION)
    public RoundState initQualification(Long tournamentId, int courts) {
        if (storage.hasCircleRounds(tournamentId)) {
            throw ConductCommandFailure.rejected("round_robin.error.format");
        }

        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);

        return matchCommands.initializeQualification(tournament, courts);
    }

    /**
     * Точечное создание квалификационного матча координатором.
     * Не требует предварительной инициализации раунда — раунд фазы создаётся лениво при первом обращении.
     * Корт и соперников выбирает координатор; система только проверяет базовую доступность.
     */
    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber) {
        return createQualificationMatch(tournamentId, team1Id, team2Id, courtNumber, false, null);
    }

    @Transactional
    @ConductChange(ConductAction.CREATE_MATCH)
    public MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber, boolean approvedOverride, String overrideReason) {
        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);
        roster.protectEarlyQualification(tournamentId);

        if (team1Id.equals(team2Id)) {
            throw ConductCommandFailure.rejected("Un equipo no puede jugar contra sí mismo");
        }

        TeamState t1 = roster.getActiveTeam(team1Id);
        TeamState t2 = roster.getActiveTeam(team2Id);

        validateTeamAvailableForQualification(tournamentId, t1);
        validateTeamAvailableForQualification(tournamentId, t2);
        validateCourtFree(tournamentId, courtNumber);

        var saved = matchCommands.createQualificationMatch(tournament,
                t1, t2, courtNumber, approvedOverride ? overrideReason : null,
                () -> qualificationScheduling.validate(tournamentId, team1Id, team2Id, null,
                        approvedOverride, overrideReason));
        LOG.log(System.Logger.Level.INFO, "Qualification match created: {0} vs {1} on court {2}",
                t1.getDisplayName(), t2.getDisplayName(), courtNumber);
        events.created(tournamentId, storage.matchView(saved));
        return saved;
    }

    /**
     * Ставит в очередь пару квалификации без корта — когда все корты заняты, но следующий матч
     * между двумя свободными командами уже можно определить. С этого момента обе команды
     * считаются занятыми (см. {@link MatchState#isActive()}), как если бы уже играли.
     * Порядок очереди — по {@code createdAt}, см. {@link #getQueue}.
     */
    @Transactional
    @ConductChange(ConductAction.QUEUE_MATCH)
    public MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id) {
        return queueQualificationMatch(tournamentId, team1Id, team2Id, false, null);
    }

    @Transactional
    @ConductChange(ConductAction.QUEUE_MATCH)
    public MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, boolean approvedOverride, String overrideReason) {
        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);
        roster.protectEarlyQualification(tournamentId);

        if (team1Id.equals(team2Id)) {
            throw ConductCommandFailure.rejected("Un equipo no puede jugar contra sí mismo");
        }

        TeamState t1 = roster.getActiveTeam(team1Id);
        TeamState t2 = roster.getActiveTeam(team2Id);

        validateTeamAvailableForQualification(tournamentId, t1);
        validateTeamAvailableForQualification(tournamentId, t2);

        var saved = matchCommands.createQualificationMatch(tournament,
                t1, t2, null, approvedOverride ? overrideReason : null,
                () -> qualificationScheduling.validate(tournamentId, team1Id, team2Id, null,
                        approvedOverride, overrideReason));
        LOG.log(System.Logger.Level.INFO, "Qualification match queued (LFPT-367, no court yet): {0} vs {1}",
                t1.getDisplayName(), t2.getDisplayName());
        events.created(tournamentId, storage.matchView(saved));
        return saved;
    }

    /**
     * Назначает свободный корт матчу из очереди и переводит его в IN_PROGRESS. В отличие от
     * {@link #changeMatchCourt} (меняет корт уже идущего матча), это единственный способ
     * вывести матч из очереди ожидания.
     */
    @Transactional
    @ConductChange(value = ConductAction.COURT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState assignCourtToQueuedMatch(Long matchId, int courtNumber) {
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));
        if (!match.isQueued()) {
            throw ConductCommandFailure.rejected("Este partido no está en la cola de espera");
        }
        Long tournamentId = match.getTournament().getId();
        if (match.getPlayoffStage() != null) {
            validateQualificationPriority(tournamentId);
            quarterFinals.validateConfirmation(match);
            validateConfiguredCourt(tournamentId, courtNumber);
            validateParticipantsReady(match);
        }
        validateParticipantsReady(match);
        validateCourtFree(tournamentId, courtNumber);

        var saved = matchCommands.assignQueuedCourt(match, courtNumber);
        LOG.log(System.Logger.Level.INFO, "Queued match {0} assigned to court {1} (LFPT-367)", matchId, courtNumber);
        events.updated(tournamentId, storage.matchView(saved));
        return saved;
    }

    /**
     * Полностью убирает матч из очереди — обе команды возвращаются в пул свободных для новой
     * пары. Только пока матч в статусе {@code QUEUED}.
     */
    @Transactional
    @ConductChange(value = ConductAction.REMOVE_MATCH, subject = ConductSubject.AMERICANO_MATCH)
    public void removeFromQueue(Long matchId) {
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));
        long tournamentId = matchCommands.removeFromQueue(match, roster::protectEarlyQualification);
        LOG.log(System.Logger.Level.INFO, "Queued match {0} removed from queue (LFPT-367)", matchId);
        events.removed(tournamentId, matchId);
    }

    /**
     * Сохраняет результат квалификационного матча (в геймах, не в очках).
     * Обновляет статистику сетов/геймов обеих команд.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState submitQualResult(Long matchId, int team1Games, int team2Games) {
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));

        boolean changed = matchCommands.recordQualificationResult(
                match, team1Games, team2Games, () -> isPlayoffStarted(match.getTournament().getId()));
        if (!changed) {
            return match;
        }
        tryAutoCompleteQualification(match.getTournament().getId());
        events.completed(match.getTournament().getId(), storage.matchView(match));

        return match;
    }

    public EarlyPlayoff earlyPlayoff(Long tournamentId, Long firstId, Long secondId) {
        return phases.earlyPlayoff(tournamentId, firstId, secondId);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court) {
        return confirmEarlyPlayoff(tournamentId, firstId, secondId, court, false);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court,
                                             boolean approvedOverride) {
        return confirmEarlyPlayoff(tournamentId, firstId, secondId, court, approvedOverride, null);
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court,
                                             boolean approvedOverride, String overrideReason) {
        if (firstId == null || secondId == null || firstId.equals(secondId)) {
            throw ConductCommandFailure.rejected("team_playoff.early.manual.teams");
        }
        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);
        var round = roster.findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE);
        var prior = round.or(() -> roster.findEarlyRound(tournamentId, EarlyPlayoffSeeding.CLOSED_ROUND_NOTE))
                .stream().flatMap(value -> storage.matchesInRound(value.getId()).stream())
                .filter(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id()).equals(Pair.of(firstId, secondId)))
                .findFirst();
        if (prior.isPresent()) return prior.get();
        if (isQualificationDone(tournamentId)) {
            var previous = storage.matchesInStage(tournamentId, PlayoffStage.SEMI_FINAL)
                    .stream().filter(match -> match.getTeam1Id() != null && match.getTeam2Id() != null
                            && Pair.of(firstId, secondId).equals(Pair.of(match.getTeam1Id(), match.getTeam2Id())))
                    .findFirst();
            if (previous.isPresent()) return previous.get();
        }

        if (approvedOverride && (overrideReason == null || overrideReason.isBlank() || overrideReason.length() > 500)) {
            throw ConductCommandFailure.rejected("team_playoff.schedule.override_reason");
        }
        EarlyPlayoff state = earlyPlayoff(tournamentId, firstId, secondId);
        if (!state.available() || !("safe".equals(state.manualStatus())
                || (approvedOverride && ("override".equals(state.manualStatus()) || "remainder".equals(state.manualStatus()) || "rematch".equals(state.manualStatus()))
                    && overrideReason != null && !overrideReason.isBlank() && overrideReason.length() <= 500))) {
            throw ConductCommandFailure.rejected(state.manualStatus() == null ? "team_playoff.early.fixed"
                    : "team_playoff.early.manual." + state.manualStatus());
        }
        if (court != null) {
            validateQualificationPriority(tournamentId);
            validateConfiguredCourt(tournamentId, court);
            validateCourtFree(tournamentId, court);
        }

        TeamState first = roster.getActiveTeam(firstId);
        TeamState second = roster.getActiveTeam(secondId);
        MatchState match;
        if (state.semifinal()) {
            match = storage.matchesInStage(tournamentId, PlayoffStage.SEMI_FINAL)
                    .stream().filter(slot -> slot.getTeam1Id() == null && slot.getTeam2Id() == null)
                    .findFirst().orElseThrow();
            match.setTeam1Id(firstId);
            match.replaceTeam1Player1(first.getPlayer1());
            match.replaceTeam1Player2(first.getPlayer2());
            match.setTeam2Id(secondId);
            match.replaceTeam2Player1(second.getPlayer1());
            match.replaceTeam2Player2(second.getPlayer2());
            match.setNote(first.getDisplayName() + " vs " + second.getDisplayName());
            match.getRound().setStatus(AmericanoRoundStatus.IN_PROGRESS);
            storage.saveRound(match.getRound());
        } else {
            RoundState bracket = round.orElseGet(() -> stages.createRoundOf16(tournament,
                    storage.maxRoundNumber(tournamentId).orElse(0) + 1,
                    PlayoffFormat.playInTeams(stages.activePlayoffRanking(tournamentId).size()) / 2,
                    EarlyPlayoffSeeding.OPEN_ROUND_NOTE));
            match = stages.newRoundOf16Match(bracket, first, second, matchCommands.nextMatchNumber(bracket.getId()));
        }
        match.setPairingConfirmed(true);
        match.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        match.setCourtNumber(court);
        if (court == null) {
            stages.queuePlayoffMatch(match);
        } else {
            match.start();
            match.setPlayoffPlayStarted(true);
        }
        MatchState saved = storage.saveMatch(match);
        events.created(tournamentId, storage.matchView(saved));
        return saved;
    }

    public boolean hasEarlyBracket(Long tournamentId) {
        return phases.hasEarlyBracket(tournamentId);
    }

    private void validateConfiguredCourt(Long tournamentId, int court) {
        if (court < 1 || court > getConfiguredCourts(tournamentId)) {
            throw ConductCommandFailure.rejected("team_playoff.early.court");
        }
    }

    @Transactional
    @ConductChange(ConductAction.PLAYOFF)
    public void initPlayoff(Long tournamentId) {
        stages.initPlayoff(tournamentId);
    }

    @Transactional
    @ConductChange(ConductAction.REGENERATE_PLAYOFF)
    public void regeneratePlayoff(Long tournamentId) {
        stages.regeneratePlayoff(tournamentId);
    }

    /**
     * Сохраняет результат плей-офф матча и заполняет следующий раунд.
     */
    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState submitPlayoffResult(Long matchId, int team1Games, int team2Games) {
        return stages.savePlayoffResult(requireMatch(matchId), team1Games, team2Games);
    }

    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState submitPlayoffResultForPair(Long matchId, int team1Games, int team2Games,
                                                     Long expectedTeam1, Long expectedTeam2) {
        MatchState match = requireMatch(matchId);
        if ((Boolean.TRUE.equals(match.getPlayoffPairChanged()) || expectedTeam1 != null || expectedTeam2 != null)
                && (!Objects.equals(expectedTeam1, match.getTeam1Id()) || !Objects.equals(expectedTeam2, match.getTeam2Id()))) {
            throw ConductCommandFailure.rejected("conduct.history.stale");
        }
        return stages.savePlayoffResult(match, team1Games, team2Games);
    }

    private MatchState requireMatch(Long matchId) {
        return storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));
    }

    @Override
    public void advanceAfterPairCorrection(MatchState match) {
        stages.advanceAfterPairCorrection(match);
    }

    public List<Round> getQualRounds(Long tournamentId) {
        return phases.getQualRounds(tournamentId);
    }

    public List<Round> getPlayoffRounds(Long tournamentId) {
        return phases.getPlayoffRounds(tournamentId);
    }

    public List<Match> getPlayoffMatches(Long tournamentId) {
        return reads.matches(tournamentId, TournamentPhase.PLAYOFF);
    }

    public int getConfiguredCourts(Long tournamentId) {
        return phases.getConfiguredCourts(tournamentId);
    }

    public List<Match> getActiveMatches(Long tournamentId) {
        return phases.getActiveMatches(tournamentId);
    }

    private static java.time.OffsetDateTime waitingTimestamp(LocalDateTime time) {
        return time == null ? null : time.atZone(java.time.ZoneId.systemDefault()).toOffsetDateTime();
    }

    public SchedulingState qualificationSchedulingState(long tournamentId) {
        var state = qualificationScheduling.snapshot(tournamentId, null);
        var recommendations = QualificationSchedule.suggest(state.inputs(), state.meetings());
        var remaining = QualificationSchedule.remaining(state.inputs(), state.meetings());
        var selected = recommendations.stream().flatMap(p -> Stream.of(p.first(), p.second())).collect(Collectors.toSet());
        var waits = state.teams().stream().map(entity -> {
            var wait = state.waiting().get(entity.getId());
            boolean ready = state.inputs().stream().anyMatch(t -> t.id() == entity.getId() && t.ready());
            String reason = "finished".equals(wait.state()) ? "finished" : !PlayoffPhaseQueries.isAttended(entity) ? "not_arrived" : !ready ? "unavailable"
                    : !remaining.safe() ? "manual_required" : selected.contains(entity.getId()) ? "recommended" : "preserve_remainder";
            return new TeamWait(entity.getId(), entity.getTeamNumber(), wait.currentSeconds(), wait.maximumSeconds(),
                    wait.totalSeconds(), wait.since(), reason, wait.firstSeconds(), wait.complete(), wait.state(),
                    wait.intervals().stream().map(p -> new TeamPause(p.previousMatchId(), p.nextMatchId(), p.fromStage(),
                            p.toStage(), waitingTimestamp(p.since()), waitingTimestamp(p.until()), p.seconds(), p.current())).toList());
        }).toList();
        var affected = state.inputs().stream().filter(team -> remaining.stranded().contains(team.id()))
                .map(team -> (long) team.number()).sorted().toList();
        return new SchedulingState(LocalDateTime.now(), waits, remaining.safe(), affected);
    }

    @Override
    public PairSafety playoffPairSafety(long tournamentId, PlayoffStage stage, Set<Long> replaced,
                                List<PlayoffPairs.Pair> proposed) {
        var pairs = proposed.stream().map(p -> QualificationCompletion.Pair.of(p.first().id(), p.second().id()))
                .collect(Collectors.toSet());
        var opponents = stages.buildPriorOpponentsMap(tournamentId);
        boolean safe = pairs.stream().noneMatch(p -> opponents.getOrDefault(p.first(), Set.of()).contains(p.second()));
        if (safe && stage == PlayoffStage.QUARTER_FINAL) safe = quarterFinals.safeChanges(tournamentId, replaced, pairs);
        if (safe && stage == PlayoffStage.ROUND_OF_16) {
            var fixed = storage.matchesInStage(tournamentId, stage).stream()
                    .filter(m -> !replaced.contains(m.getId()) && Boolean.TRUE.equals(m.getPairingConfirmed()))
                    .map(m -> Pair.of(m.getTeam1Id(), m.getTeam2Id())).collect(Collectors.toSet());
            pairs.forEach(p -> fixed.add(Pair.of(p.first(), p.second())));
            var engine = new EarlyPlayoffSeeding(matchingEngine);
            var teams = stages.activePlayoffRanking(tournamentId);
            var pending = storage.matchesInPhase(tournamentId, TournamentPhase.QUALIFICATION)
                    .stream().filter(m -> !m.isCompleted()).map(m -> new Fixture(m.getId(), m.getTeam1Id(), m.getTeam2Id())).toList();
            if (isQualificationDone(tournamentId)) {
                safe = engine.roundOf16(stages.standings(teams), opponents, fixed).stream()
                        .noneMatch(p -> opponents.getOrDefault(p.team1Id(), Set.of()).contains(p.team2Id()));
            } else {
                var result = engine.evaluate(stages.standings(teams), pending, opponents, fixed, null, fixed);
                safe = result.exhaustive() && !result.limited() && !result.manualRemainderUnsafe();
            }
        }
        return new PairSafety(safe, safe ? List.of() : proposed.stream()
                .flatMap(p -> Stream.of(p.first().number().longValue(), p.second().number().longValue())).distinct().sorted().toList());
    }

    @Override
    public void validateParticipantsReady(MatchState match) {
        if (!isAttended(roster.getActiveTeam(match.getTeam1Id())) || !isAttended(roster.getActiveTeam(match.getTeam2Id()))) {
            throw ConductCommandFailure.rejected("team_playoff.early.manual.teams");
        }
    }

    @Override
    public void validatePlayoffStart(MatchState match) {
        validateQualificationPriority(match.getTournament().getId());
        quarterFinals.validateConfirmation(match);
    }

    public void validateQualificationPriority(long tournamentId) {
        if (!isQualificationDone(tournamentId) && (qualificationScheduling.hasSuggestions(tournamentId)
                || storage.matches(tournamentId).stream()
                    .anyMatch(m -> m.getPlayoffStage() == null && m.isQueued()
                            && isAttended(roster.getActiveTeam(m.getTeam1Id())) && isAttended(roster.getActiveTeam(m.getTeam2Id()))))) {
            throw ConductCommandFailure.rejected("team_playoff.schedule.qualification_priority");
        }
    }

    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState confirmPlayoffPair(Long matchId, boolean approvedOverride, String reason) {
        var match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found"));
        if (match.isCompleted() || Boolean.TRUE.equals(match.getPlayoffPlayStarted()) || match.getPlayoffStage() == null
                || match.getTeam1Id() == null || match.getTeam2Id() == null) {
            throw ConductCommandFailure.rejected("team_playoff.early.fixed");
        }
        if (approvedOverride) {
            if (reason == null || reason.isBlank() || reason.length() > 500) {
                throw ConductCommandFailure.rejected("team_playoff.schedule.override_reason");
            }
            match.setPairingOverrideReason(reason);
        }
        quarterFinals.validateConfirmation(match);
        match.setPairingConfirmed(true);
        if (match.getStatus() == AmericanoRoundStatus.PENDING) {
            match.setStatus(AmericanoRoundStatus.QUEUED);
            match.setCourtNumber(null);
        }
        return storage.saveMatch(match);
    }

    public PlayoffConduct.QualificationPreview qualificationPreview(Long tournamentId, Long first, Long second, Long matchId) {
        return qualificationScheduling.preview(tournamentId, first, second, matchId);
    }

    /**
     * Активные команды, ещё не начавшие ни одного квалификационного матча — по возрастанию
     * {@code teamNumber} для предсказуемого, воспроизводимого порядка распределения.
     */
    private List<TeamState> teamsWithoutQualMatch(Long tournamentId) {
        return storage.teams(tournamentId, AmericanoPlayerStatus.ACTIVE)
                .stream()
                .filter(this::isAttended)
                .filter(t -> getTeamQualMatches(tournamentId, t.getId()).isEmpty())
                .sorted(Comparator.comparing(TeamState::getTeamNumber))
                .toList();
    }

    /**
     * "Дополнительная" команда при нечётном числе участников: активна, ещё не сыграла
     * и не начала ни одного квалификационного матча. Ровно одна — если нетронутых команд несколько
     * (координатор ещё не назначил всем первые матчи), правило пока не применяется: которая из них
     * окажется "дополнительной", определится позже, по факту (это не конкретный номер команды).
     */
    private Optional<TeamState> extraTeam(Long tournamentId) {
        List<TeamState> untouched = teamsWithoutQualMatch(tournamentId);
        return untouched.size() == 1 ? Optional.of(untouched.get(0)) : Optional.empty();
    }

    /**
     * Меняет корт ещё не завершённого матча — координатор может в любой момент переназначить
     * корт вручную, автоматическое назначение остаётся лишь рекомендацией.
     */
    @Transactional
    @ConductChange(value = ConductAction.COURT, subject = ConductSubject.AMERICANO_MATCH)
    public MatchState changeMatchCourt(Long matchId, int newCourtNumber) {
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));
        if (match.isCompleted()) {
            throw ConductCommandFailure.rejected("No se puede cambiar la cancha de un partido ya finalizado");
        }
        Long tournamentId = match.getTournament().getId();

        if (match.getPlayoffStage() != null && hasEarlyBracket(tournamentId)) {
            validateConfiguredCourt(tournamentId, newCourtNumber);
        }
        if (match.isQueued()) {
            throw ConductCommandFailure.rejected("team_playoff.early.use_queue");
        }
        if (match.getPlayoffStage() != null && !Boolean.TRUE.equals(match.getPlayoffPlayStarted())) {
            validatePlayoffStart(match);
            match.setPairingConfirmed(true);
            if (match.getStatus() == AmericanoRoundStatus.PENDING) match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        }
        boolean occupiedByAnother = storage.matches(tournamentId)
                .stream()
                .anyMatch(m -> !m.getId().equals(matchId) && m.isInProgress()
                        && Objects.equals(m.getCourtNumber(), newCourtNumber));
        if (occupiedByAnother) {
            throw ConductCommandFailure.rejected("La cancha " + newCourtNumber + " está ocupada");
        }

        match.setCourtNumber(newCourtNumber);
        MatchState saved = storage.saveMatch(match);
        events.updated(tournamentId, storage.matchView(saved));
        return saved;
    }

    /**
     * Заменяет команду в паре ещё не завершённого матча — координатор может заменить любого
     * соперника вручную. Не блокирует повторную встречу, только предупреждает —
     * автоматические рекомендации не должны ограничивать координатора.
     */
    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId) {
        return changeMatchTeam(matchId, slot, newTeamId, false, null);
    }

    @Transactional
    @ConductChange(value = ConductAction.MATCH_TEAMS, subject = ConductSubject.AMERICANO_MATCH)
    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId,
                                                boolean approvedOverride, String overrideReason) {
        if (slot != 1 && slot != 2) {
            throw ConductCommandFailure.rejected("Slot inválido: " + slot);
        }
        MatchState match = storage.match(matchId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Match not found: " + matchId));
        if (match.isCompleted()) {
            throw ConductCommandFailure.rejected("No se puede cambiar el equipo de un partido ya finalizado");
        }
        if (match.getPlayoffStage() != null || match.getRound().getPhase() == TournamentPhase.PLAYOFF) {
            throw ConductCommandFailure.rejected("admin.playoff.swap.use_exchange");
        }
        Long tournamentId = match.getTournament().getId();
        roster.protectEarlyQualification(tournamentId);
        TeamState newTeam = roster.getActiveTeam(newTeamId);

        Long otherTeamId = slot == 1 ? match.getTeam2Id() : match.getTeam1Id();
        if (newTeamId.equals(otherTeamId)) {
            throw ConductCommandFailure.rejected("Un equipo no puede jugar contra sí mismo");
        }

        boolean busyElsewhere = storage.matches(tournamentId)
                .stream()
                .anyMatch(m -> !m.getId().equals(matchId) && m.isActive()
                        && (newTeamId.equals(m.getTeam1Id()) || newTeamId.equals(m.getTeam2Id())));
        if (busyElsewhere) {
            throw ConductCommandFailure.rejected("El equipo " + newTeam.getDisplayName() + " ya está jugando otro partido");
        }

        if (!isAttended(newTeam)) throw ConductCommandFailure.rejected("team_playoff.early.manual.teams");
        qualificationScheduling.validate(tournamentId, newTeamId, otherTeamId, matchId, approvedOverride, overrideReason);
        match.setPairingConfirmed(true);
        match.setPairingOverrideReason(approvedOverride ? overrideReason : null);
        String warning = null;
        if (otherTeamId != null && stages.buildPriorOpponentsMap(tournamentId)
                .getOrDefault(newTeamId, Set.of()).contains(otherTeamId)) {
            warning = "Estos equipos ya jugaron entre sí anteriormente.";
        }

        setMatchSlot(match, slot, newTeam);
        match.setNote(buildMatchNote(match, "TBD"));

        MatchState saved = storage.saveMatch(match);
        events.updated(tournamentId, storage.matchView(saved));
        return new MatchTeamChangeResult(saved, warning);
    }

    private void setMatchSlot(MatchState match, int slot, TeamState team) {
        if (slot == 1) {
            match.setTeam1Id(team.getId());
            match.replaceTeam1Player1(team.getPlayer1());
            match.replaceTeam1Player2(team.getPlayer2());
        } else {
            match.setTeam2Id(team.getId());
            match.replaceTeam2Player1(team.getPlayer1());
            match.replaceTeam2Player2(team.getPlayer2());
        }
    }

    private String teamDisplayName(Long teamId) {
        return storage.team(teamId).map(TeamState::getDisplayName).orElse("—");
    }

    private String buildMatchNote(MatchState match, String tbdLabel) {
        TeamState t1 = match.getTeam1Id() != null ? storage.team(match.getTeam1Id()).orElse(null) : null;
        TeamState t2 = match.getTeam2Id() != null ? storage.team(match.getTeam2Id()).orElse(null) : null;
        return (t1 != null ? t1.getDisplayName() : tbdLabel) + " vs " + (t2 != null ? t2.getDisplayName() : tbdLabel);
    }

    /** Команда, ожидающая 2-й матч, обязательно имеет ровно один завершённый — берём его результат. */
    private boolean wonFirstQualMatch(Long tournamentId, Long teamId) {
        MatchState firstMatch = getTeamQualMatches(tournamentId, teamId).stream()
                .filter(MatchState::isCompleted)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Team " + teamId + " expected to have exactly 1 completed qual match"));
        return isMatchWinner(firstMatch, teamId);
    }

    private boolean isMatchWinner(MatchState match, Long teamId) {
        if (match.getTeam1Games() == null || match.getTeam2Games() == null) return false;
        boolean isTeam1 = teamId.equals(match.getTeam1Id());
        return isTeam1
                ? match.getTeam1Games() > match.getTeam2Games()
                : match.getTeam2Games() > match.getTeam1Games();
    }

    private List<MatchState> getTeamQualMatches(Long tournamentId, Long teamId) {
        return storage.matchesInPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(m -> teamId.equals(m.getTeam1Id()) || teamId.equals(m.getTeam2Id()))
                .toList();
    }

    private void validateTeamAvailableForQualification(Long tournamentId, TeamState team) {
        if (!tournamentId.equals(team.getTournament().getId())) {
            throw ConductCommandFailure.rejected("team_playoff.schedule.invalid");
        }
        if (!isAttended(team)) {
            throw ConductCommandFailure.rejected(
                    "El equipo " + team.getDisplayName() + " no está marcado como presente");
        }

        List<MatchState> teamQualMatches = getTeamQualMatches(tournamentId, team.getId());

        if (teamQualMatches.stream().anyMatch(MatchState::isActive)) {
            throw ConductCommandFailure.rejected("El equipo " + team.getDisplayName() + " ya está jugando otro partido o está en la cola de espera");
        }
        if (teamQualMatches.size() >= 2) {
            throw ConductCommandFailure.rejected(
                    "El equipo " + team.getDisplayName() + " ya completó sus 2 partidos de calificación");
        }
    }

    /**
     * Готовая команда может играть после отметки явки обоих участников.
     * Оплата (hasPaid) — информационное поле в таблице команд и на доступность не влияет:
     * координатор отмечает присутствие по факту в день турнира.
     */
    private boolean isAttended(TeamState t) {
        return Boolean.TRUE.equals(t.getAttended()) && (t.getPlayer2() != null
                || (t.getPlayer2Name() != null && !t.getPlayer2Name().isBlank()));
    }

    private void validateCourtFree(Long tournamentId, int courtNumber) {
        if (isCourtOccupied(tournamentId, courtNumber)) {
            throw ConductCommandFailure.rejected("La cancha " + courtNumber + " está ocupada");
        }
    }

    private boolean isCourtOccupied(Long tournamentId, int courtNumber) {
        return storage.matches(tournamentId)
                .stream()
                .anyMatch(m -> m.isInProgress() && Objects.equals(m.getCourtNumber(), courtNumber));
    }

    /**
     * В court-driven модели раунд квалификации пополняется матчами постепенно,
     * поэтому завершение фазы определяется не по набору матчей раунда на момент проверки,
     * а по тому, что каждая активная команда сыграла ровно 2 квалификационных матча.
     */
    private void tryAutoCompleteQualification(Long tournamentId) {
        if (qualificationScheduling.hasPendingRoster(tournamentId)) return;
        List<TeamState> activeTeams = storage.teams(
                tournamentId, AmericanoPlayerStatus.ACTIVE);
        if (activeTeams.isEmpty()) return;

        List<MatchState> completedQualMatches = storage.matchesInPhase(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(MatchState::isCompleted)
                .toList();

        Map<Long, Long> completedByTeam = Stream.concat(
                        completedQualMatches.stream().map(MatchState::getTeam1Id),
                        completedQualMatches.stream().map(MatchState::getTeam2Id))
                .collect(Collectors.groupingBy(id -> id, Collectors.counting()));

        boolean allDone = activeTeams.stream()
                .allMatch(t -> completedByTeam.getOrDefault(t.getId(), 0L) >= 2);
        if (!allDone) return;

        storage.rounds(tournamentId, TournamentPhase.QUALIFICATION)
                .stream()
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .forEach(r -> {
                    r.complete();
                    storage.saveRound(r);
                    LOG.log(System.Logger.Level.INFO, "Qualification phase auto-completed for tournament {0}", tournamentId);
                });

        var earlyRound = roster.findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE);
        if (earlyRound.isPresent()) {
            stages.finishEarlyBracket(earlyRound.get(), stages.activePlayoffRanking(tournamentId));
        } else if (isPlayoffStarted(tournamentId)) {
            stages.backfillFirstPlayoffStage(tournamentId);
        }
    }

    public boolean isQualificationDone(Long tournamentId) {
        return phases.isQualificationDone(tournamentId);
    }

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public int importFromRegistrations(Long tournamentId) {
        return roster.importFromRegistrations(tournamentId);
    }

    public boolean isRegisteredAsTeam(Long tournamentId, Long mainPlayerId) {
        return roster.isRegisteredAsTeam(tournamentId, mainPlayerId);
    }

    @Transactional
    public void syncPaymentStatusForTournament(Long tournamentId) {
        roster.syncPaymentStatusForTournament(tournamentId);
    }

    @Transactional
    public void syncPaymentStatusForTournament(Long tournamentId, Set<Long> presenceChanges) {
        roster.syncPaymentStatusForTournament(tournamentId, presenceChanges);
    }

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public TeamState addTeamFromRegistration(Long tournamentId, Long registrationId, boolean hasPaid, boolean attended) {
        return roster.addTeamFromRegistration(tournamentId, registrationId, hasPaid, attended);
    }

    @Override
    public void notifyAfterCommit(MatchState... matches) {
        for (var match : matches) {
            var view = storage.matchView(match);
            events.updated(view.getTournamentId(), view);
        }
    }
}
