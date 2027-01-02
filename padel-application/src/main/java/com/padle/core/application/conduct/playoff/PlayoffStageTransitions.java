package com.padle.core.application.conduct.playoff;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands.PlayoffScoreChange;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.EventState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundDraft;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Pair;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Standing;
import com.padle.core.engines.playoff.PlayoffFormat;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;

/** Посев сетки, переходы победителей между этапами и итоговые места команд. */
@RequiredArgsConstructor
public class PlayoffStageTransitions {
    private static final System.Logger LOG = System.getLogger("com.padle.core.padelcoreservice.service.americano.TeamPlayoffService");
    private final TeamPlayoffWrites storage;
    private final TeamPlayoffMatchCommands matchCommands;
    private final PlayoffRoster roster;
    private final PlayoffEvents events;
    private final PlayoffMatchingEngine matchingEngine;
    private final TeamPlayoffQuarterFinals quarterFinals;
    private final PlayoffPhaseQueries phases;

    /**
     * {@code TeamPlayoffWrites.rankedTeams} не фильтрует по
     * статусу — команда NO_SHOW/DROPPED_OUT/DISQUALIFIED попала бы и в общий подсчёт, и в посев
     * плей-офф. Всё, что определяет размер сетки или посев, использует этот метод, а не сырой
     * запрос к репозиторию.
     */
    List<TeamState> activePlayoffRanking(Long tournamentId) {
        return storage.rankedTeams(tournamentId).stream()
                .filter(t -> t.getStatus() == AmericanoPlayerStatus.ACTIVE)
                .toList();
    }

    RoundState createRoundOf16(EventState tournament, int number, int matchCount, String note) {
        return storage.saveRound(storage.createRound(RoundDraft.builder().tournament(tournament).roundNumber(number)
                .status(AmericanoRoundStatus.IN_PROGRESS).pointsPerMatch(1).isDoubles(true)
                .courts(Math.min(matchCount, phases.getConfiguredCourts(tournament.getId())))
                .phase(TournamentPhase.PLAYOFF).note(note).build()));
    }

    MatchState newRoundOf16Match(RoundState round, TeamState first, TeamState second,
                                             int matchNumber) {
        return storage.createMatch(MatchDraft.builder().round(round).tournament(round.getTournament()).matchNumber(matchNumber)
                .team1Id(first.getId()).team2Id(second.getId())
                .team1Player1(first.getPlayer1()).team1Player2(first.getPlayer2())
                .team2Player1(second.getPlayer1()).team2Player2(second.getPlayer2())
                .isDoubles(true).playoffStage(PlayoffStage.ROUND_OF_16).priority(true)
                .note(first.getDisplayName() + " vs " + second.getDisplayName()).build());
    }

    List<Standing> standings(List<TeamState> teams) {
        return teams.stream().map(t -> new Standing(t.getId(), t.getSetsWon(), t.getGamesWon(), t.getGamesLost()))
                .toList();
    }

    private Set<Pair> fixedEarlyPairs(Long tournamentId) {
        return roster.findEarlyRound(tournamentId, EarlyPlayoffSeeding.OPEN_ROUND_NOTE)
                .or(() -> roster.findEarlyRound(tournamentId, EarlyPlayoffSeeding.CLOSED_ROUND_NOTE))
                .stream().flatMap(round -> storage.matchesInRound(round.getId()).stream())
                .map(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id())).collect(Collectors.toSet());
    }

    private List<PlayoffMatchingEngine.Pairing> seedRoundOf16(Long tournamentId, List<TeamState> teams) {
        var qualification = storage.matchesInPhase(tournamentId, TournamentPhase.QUALIFICATION);
        var completed = qualification.stream().filter(MatchState::isCompleted)
                .filter(match -> match.getTeam1Id() != null && match.getTeam2Id() != null)
                .map(match -> Pair.of(match.getTeam1Id(), match.getTeam2Id()));
        return new EarlyPlayoffSeeding(matchingEngine).roundOf16(
                standings(teams), phases.opponentsForPairs(completed), fixedEarlyPairs(tournamentId));
    }

    private List<MatchState> placeRoundOf16Matches(RoundState round, List<TeamState> ranked,
            List<PlayoffMatchingEngine.Pairing> pairs, boolean reuse) {
        var teams = ranked.stream().collect(Collectors.toMap(TeamState::getId, Function.identity()));
        var existing = new HashMap<Pair, MatchState>();
        if (reuse) {
            storage.matchesInRound(round.getId()).forEach(
                    match -> existing.put(Pair.of(match.getTeam1Id(), match.getTeam2Id()), match));
            if (!pairs.stream().map(Pair::of).collect(Collectors.toSet()).containsAll(existing.keySet())) {
                throw ConductCommandFailure.rejected("team_playoff.early.fixed");
            }
        }
        List<MatchState> matches = new ArrayList<>();
        int nextNumber = existing.values().stream().mapToInt(MatchState::getMatchNumber).max().orElse(0) + 1;
        for (var pair : pairs) {
            var confirmed = existing.get(Pair.of(pair));
            if (confirmed != null) {
                matches.add(confirmed);
                continue;
            }
            var match = newRoundOf16Match(round, teams.get(pair.team1Id()), teams.get(pair.team2Id()),
                    reuse ? nextNumber++ : matches.size() + 1);
            if (!reuse) match.setPairingConfirmed(true);
            if (reuse || match.getMatchNumber() > phases.getConfiguredCourts(round.getTournament().getId())) {
                queuePlayoffMatch(match);
            } else {
                match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                match.setCourtNumber(match.getMatchNumber());
            }
            matches.add(match);
        }
        return matches;
    }

    void finishEarlyBracket(RoundState round, List<TeamState> ranked) {
        round.setNote(EarlyPlayoffSeeding.CLOSED_ROUND_NOTE);
        storage.saveRound(round);
        EventState tournament = round.getTournament();
        if (ranked.size() < PlayoffFormat.MAX_TEAMS_WITH_TABLE) {
            initPlayoffWithPlayIn(tournament, ranked, round.getRoundNumber(), round);
        } else {
            var completedBracket = placeRoundOf16Matches(round, ranked, seedRoundOf16(tournament.getId(), ranked), true);
            storage.saveMatches(completedBracket);
            createTbdPlayoffRounds(tournament, PlayoffStage.QUARTER_FINAL, round.getRoundNumber() + 1, 4);
        }
        tryAutoCompleteRound(round.getId());
    }

    void queuePlayoffMatch(MatchState match) {
        match.setCourtNumber(null);
        match.setStatus(AmericanoRoundStatus.QUEUED);
    }

    private void makePlayoffMatchReady(MatchState match) {
        if (roster.findEarlyRound(match.getTournament().getId(), EarlyPlayoffSeeding.CLOSED_ROUND_NOTE).isPresent()) {
            queuePlayoffMatch(match);
        } else {
            match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
        }
    }

    /**
     * Инициализирует плей-офф на основе квалификационного рейтинга.
     * Для семи команд первое место проходит в полуфинал, остальные играют четвертьфинал.
     */
    void initPlayoff(Long tournamentId) {
        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);

        if (phases.isPlayoffStarted(tournamentId)) {
            throw ConductCommandFailure.rejected("El playoff ya fue inicializado");
        }

        if (!phases.canInitPlayoff(tournamentId)) {
            throw ConductCommandFailure.rejected("Aún no hay suficientes equipos clasificados para iniciar el playoff");
        }

        List<TeamState> ranked = activePlayoffRanking(tournamentId);
        int total = ranked.size();
        int qualRounds = storage.maxRoundNumber(tournamentId).orElse(0);
        int roundNumber = qualRounds + 1;

        if (total == 7) {
            initSevenTeamPlayoff(tournament, ranked, roundNumber);
            return;
        }

        // Для 9–15 команд часть проходит в 1/4 напрямую, остальные — через play-in
        // (1/8 финала). 8 и 16 команд — точные степени двойки, укладываются в схему ниже.
        if (total > PlayoffFormat.MIN_TEAMS_WITH_TABLE && total < PlayoffFormat.MAX_TEAMS_WITH_TABLE) {
            initPlayoffWithPlayIn(tournament, ranked, roundNumber, null);
            return;
        }

        int n = largestPowerOf2(total);
        if (n < 2) {
            throw ConductCommandFailure.rejected("Se necesitan al menos 2 equipos para el playoff");
        }

        List<TeamState> seeded = ranked.subList(0, n);
        LOG.log(System.Logger.Level.INFO, "Playoff: {0} teams seeded (top {1} of {2})", n, n, total);

        // Определяем стадию первого раунда
        PlayoffStage firstStage = playoffStageFor(n);

        // Создаём все матчи плей-офф (BYE-матчи тоже, с TBD)
        createPlayoffRound(tournament, seeded, firstStage, roundNumber);
    }

    private void initSevenTeamPlayoff(EventState tournament, List<TeamState> ranked, int roundNumber) {
        createPlayoffRound(tournament, ranked.subList(1, ranked.size()), PlayoffStage.QUARTER_FINAL, roundNumber);
        var semifinal = storage.matchesInStage(tournament.getId(), PlayoffStage.SEMI_FINAL)
                .stream().min(Comparator.comparing(MatchState::getMatchNumber)).orElseThrow();
        var direct = ranked.get(0);
        semifinal.setTeam1Id(direct.getId());
        semifinal.replaceTeam1Player1(direct.getPlayer1());
        semifinal.replaceTeam1Player2(direct.getPlayer2());
        semifinal.setCourtNumber(null);
        storage.saveMatch(semifinal);
    }

    /**
     * Пересобирает плей-офф заново по актуальному квалификационному рейтингу. Нужно, потому что
     * {@link PlayoffTournamentCommands#submitQualResult} (исправление уже сохранённого результата квалификации) не трогает
     * созданные PLAYOFF-матчи: если координатор исправил счёт после формирования плей-офф, сетка
     * осталась бы построена по старым посевным местам. Доступно, только пока ни один матч
     * плей-офф не завершён — иначе пришлось бы стирать реально сыгранный результат.
     */
    void regeneratePlayoff(Long tournamentId) {
        EventState tournament = roster.getTournament(tournamentId);
        roster.validateTournamentType(tournament);
        roster.protectEarlyQualification(tournamentId);

        if (!phases.isPlayoffStarted(tournamentId)) {
            throw ConductCommandFailure.rejected("El playoff aún no fue inicializado");
        }

        List<MatchState> playoffMatches = storage.matchesInPhase(tournamentId, TournamentPhase.PLAYOFF);
        if (playoffMatches.stream().anyMatch(PlayoffPairCommands::scoredOrStarted)) {
            throw ConductCommandFailure.rejected("admin.playoff.swap.regen_blocked");
        }

        List<RoundState> playoffRounds = storage.rounds(tournamentId, TournamentPhase.PLAYOFF);

        storage.deleteMatches(playoffMatches);
        storage.deleteRounds(playoffRounds);
        LOG.log(System.Logger.Level.INFO, "Playoff regenerated for tournament {0}: removed {1} rounds / {2} matches, re-seeding",
                tournamentId, playoffRounds.size(), playoffMatches.size());

        initPlayoff(tournamentId);
    }

    /**
     * Плей-офф для 9–15 команд: часть команд проходит в четвертьфинал напрямую по итогам
     * квалификации, остальные сначала играют 1/8 финала (play-in). Каждый play-in матч сразу
     * привязан к конкретному свободному слоту четвертьфинала (nextMatchId/nextMatchSlot вместо
     * ожидания всей стадии, как в {@link #tryFormNextPlayoffStage}).
     * Четвертьфинал всегда даёт ровно 8 слотов: direct + playInTeams/2 == 8.
     */
    private void initPlayoffWithPlayIn(EventState tournament, List<TeamState> ranked, int roundNumber,
                                           RoundState existingRound) {
        Long tournamentId = tournament.getId();
        int total = ranked.size();
        int direct = PlayoffFormat.directToQuarterFinal(total);
        List<TeamState> directTeams = ranked.subList(0, direct);
        int playInCount = PlayoffFormat.playInTeams(total);
        LOG.log(System.Logger.Level.INFO, "Playoff con play-in: {0} equipos, {1} directo a 1/4, {2} en 1/8 ({3} partidos)",
                total, direct, playInCount, playInCount / 2);

        // 8 виртуальных посевных слотов: 1..direct — реальные команды, остальные — TBD (победитель 1/8).
        TeamState[] slotTeam = new TeamState[9]; // индексы 1..8
        for (int i = 0; i < direct; i++) {
            slotTeam[i + 1] = directTeams.get(i);
        }
        warnAboutDirectPairRematches(tournamentId, slotTeam, direct);

        RoundState qfRound = storage.createRound(RoundDraft.builder()
                .tournament(tournament)
                .roundNumber(roundNumber + 1)
                .status(AmericanoRoundStatus.PENDING)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(4)
                .phase(TournamentPhase.PLAYOFF)
                .note(PlayoffStage.QUARTER_FINAL.name())
                .build());
        qfRound = storage.saveRound(qfRound);

        // Базовая модель посева — 1-е место с 8-м, 2-е с 7-м, 3-е с 6-м, 4-е с 5-м.
        int[][] crossing = {{1, 8}, {2, 7}, {3, 6}, {4, 5}};
        Map<Integer, MatchState> qfMatchBySlot = new HashMap<>();
        Map<Integer, Integer> qfSlotNumBySlot = new HashMap<>();
        List<MatchState> qfMatches = new ArrayList<>();

        for (int i = 0; i < crossing.length; i++) {
            int seedA = crossing[i][0];
            int seedB = crossing[i][1];
            TeamState a = slotTeam[seedA];
            TeamState b = slotTeam[seedB];

            MatchState match = storage.createMatch(MatchDraft.builder()
                    .round(qfRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(null)
                    .playoffStage(PlayoffStage.QUARTER_FINAL)
                    .note((a != null ? a.getDisplayName() : "TBD — Ganador 1/8")
                            + " vs " + (b != null ? b.getDisplayName() : "TBD — Ganador 1/8"))
                    .build());
            if (a != null) {
                match.setTeam1Id(a.getId());
                match.replaceTeam1Player1(a.getPlayer1());
                match.replaceTeam1Player2(a.getPlayer2());
            }
            if (b != null) {
                match.setTeam2Id(b.getId());
                match.replaceTeam2Player1(b.getPlayer1());
                match.replaceTeam2Player2(b.getPlayer2());
            }
            qfMatches.add(match);
            qfMatchBySlot.put(seedA, match);
            qfSlotNumBySlot.put(seedA, 1);
            qfMatchBySlot.put(seedB, match);
            qfSlotNumBySlot.put(seedB, 2);
        }
        if (existingRound != null) {
            qfMatches.stream().filter(MatchState::isInProgress).forEach(this::queuePlayoffMatch);
            if (qfMatches.stream().anyMatch(MatchState::isQueued)) {
                qfRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                storage.saveRound(qfRound);
            }
        }
        storage.saveMatches(qfMatches);
        if (qfMatches.stream().anyMatch(MatchState::isInProgress)) {
            qfRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            storage.saveRound(qfRound);
        }

        // Play-in (1/8 финала): пары — тем же движком, что и обычный QF-посев (анти-реванш, посев).
        // Победитель каждой пары привязывается к конкретному QF-слоту: сильнейшая play-in-команда
        // получает лучший из оставшихся слотов.
        List<PlayoffMatchingEngine.Pairing> orderedPairings = seedRoundOf16(tournamentId, ranked);

        RoundState playInRound = existingRound == null
                ? createRoundOf16(tournament, roundNumber, orderedPairings.size(), PlayoffStage.ROUND_OF_16.name())
                : existingRound;

        List<MatchState> playInMatches = placeRoundOf16Matches(playInRound, ranked, orderedPairings,
                existingRound != null);
        for (int i = 0; i < playInMatches.size(); i++) {
            int seed = direct + 1 + i;
            MatchState match = playInMatches.get(i);
            match.setNextMatchId(qfMatchBySlot.get(seed).getId());
            match.setNextMatchSlot(qfSlotNumBySlot.get(seed));
        }
        storage.saveMatches(playInMatches);
        quarterFinals.refresh(tournamentId);
        if (existingRound != null) {
            playInMatches.stream().filter(MatchState::isCompleted).forEach(this::advanceToLinkedSlot);
        }

        // Полуфинал и финал — полностью TBD, как и в обычной схеме; заполняются движком после QF
        // (см. tryFormNextPlayoffStage/seedNextPlayoffStage — эта часть цепочки не меняется).
        createTbdPlayoffRounds(tournament, PlayoffStage.SEMI_FINAL, roundNumber + 2, 2);
    }

    /**
     * Предупреждает координатора, если пара из двух напрямую прошедших команд
     * (оба слота известны сразу при посеве QF) уже встречалась в квалификации. В отличие от
     * play-in-пар и переходов QF→SF/SF→Final, эти пары фиксируются сразу при посеве и не
     * пересчитываются движком подбора соперников — координатор может вручную поменять команду
     * в матче ({@link #changeMatchTeam}), если предупреждение того требует.
     */
    private void warnAboutDirectPairRematches(Long tournamentId, TeamState[] slotTeam, int direct) {
        Map<Long, Set<Long>> priorOpponents = buildPriorOpponentsMap(tournamentId);
        int[][] crossing = {{1, 8}, {2, 7}, {3, 6}, {4, 5}};
        for (int[] pair : crossing) {
            if (pair[0] > direct || pair[1] > direct) continue;
            TeamState a = slotTeam[pair[0]];
            TeamState b = slotTeam[pair[1]];
            if (priorOpponents.getOrDefault(a.getId(), Set.of()).contains(b.getId())) {
                LOG.log(System.Logger.Level.WARNING, "Playoff QF seeding for tournament {0}: direct pair {1} vs {2} already played in qualification",
                        tournamentId, a.getDisplayName(), b.getDisplayName());
            }
        }
    }

    MatchState savePlayoffResult(MatchState match, int team1Games, int team2Games) {
        var change = matchCommands.recordPlayoffResult(
                match, team1Games, team2Games, () -> hasSeededDependentMatch(match));
        if (change == PlayoffScoreChange.UNCHANGED) {
            return match;
        }
        events.completed(match.getTournament().getId(), storage.matchView(match));

        if (change == PlayoffScoreChange.SAME_WINNER) {
            return match;
        }
        if (EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(match.getRound().getNote())) {
            return match;
        }
        if (match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) {
            quarterFinals.refresh(match.getTournament().getId());
        } else if (match.getNextMatchId() != null) {
            // Play-in матч: слот в четвертьфинале уже зафиксирован при посеве — не ждём
            // остальные play-in матчи.
            advanceToLinkedSlot(match);
        } else {
            // Как только все матчи текущей стадии сыграны — формируем пары следующей стадии
            tryFormNextPlayoffStage(match);
        }

        tryAutoCompleteRound(match.getRound().getId());

        return match;
    }

    void advanceAfterPairCorrection(MatchState match) {
        if (match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) quarterFinals.refresh(match.getTournament().getId());
        else tryFormNextPlayoffStage(match);
        tryAutoCompleteRound(match.getRound().getId());
    }

    private boolean hasSeededDependentMatch(MatchState match) {
        if (match.getNextMatchId() != null) {
            return true;
        }
        PlayoffStage stage = match.getPlayoffStage();
        PlayoffStage next = stage == null ? null : nextStage(stage);
        return next != null && storage.matchesInStage(match.getTournament().getId(), next)
                .stream().anyMatch(nextMatch -> (nextMatch.getTeam1Id() != null || nextMatch.getTeam2Id() != null)
                        && !hasDirectSemifinalTeam(nextMatch));
    }

    /**
     * Play-in матч завершён — переносит победителя в заранее привязанный слот четвертьфинала
     * (nextMatchId/nextMatchSlot), не дожидаясь остальных play-in матчей. Перед этим проверяет,
     * не повторная ли это встреча с ожидающей командой, и если да — пытается обменять её местами
     * с другой уже укомплектованной парой четвертьфинала.
     */
    private void advanceToLinkedSlot(MatchState playInMatch) {
        quarterFinals.refresh(playInMatch.getTournament().getId());
    }

    /**
     * Квалификация только что полностью завершилась (все команды сыграли оба матча). Если
     * первый этап плей-офф был создан раньше срока (см. {@link #createPlayoffRound}), в нём могут
     * остаться TBD-слоты — команды, которые на момент создания этапа ещё не определились. Теперь
     * определились все, поэтому оставшиеся (не попавшие ни в один матч этапа) рассаживаются
     * по свободным слотам тем же движком посева, что и при обычном создании. Уже заполненные
     * матчи этапа не трогаются.
     */
    void backfillFirstPlayoffStage(Long tournamentId) {
        List<MatchState> pendingSlots = storage.matchesInPhase(tournamentId, TournamentPhase.PLAYOFF)
                .stream()
                .filter(m -> m.getRound().getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .filter(m -> m.getTeam1Id() == null || m.getTeam2Id() == null)
                .sorted(Comparator.comparing(MatchState::getCourtNumber))
                .toList();
        if (pendingSlots.isEmpty()) {
            return;
        }

        PlayoffStage stage = pendingSlots.get(0).getPlayoffStage();
        Set<Long> alreadySeeded = storage.matchesInStage(tournamentId, stage)
                .stream()
                .flatMap(m -> Stream.of(m.getTeam1Id(), m.getTeam2Id()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<TeamState> unseeded = activePlayoffRanking(tournamentId)
                .stream()
                .filter(t -> !alreadySeeded.contains(t.getId()))
                .toList();
        if (unseeded.size() < 2) {
            LOG.log(System.Logger.Level.WARNING, "Playoff backfill for tournament {0}: {1} pending slots but {2} unseeded teams",
                    tournamentId, pendingSlots.size(), unseeded.size());
            return;
        }

        List<PlayoffMatchingEngine.Pairing> pairs = seedPlayoffPairs(tournamentId, unseeded);
        int filled = Math.min(pairs.size(), pendingSlots.size());
        for (int i = 0; i < filled; i++) {
            MatchState slot = pendingSlots.get(i);
            TeamState t1 = storage.team(pairs.get(i).team1Id()).orElseThrow();
            TeamState t2 = storage.team(pairs.get(i).team2Id()).orElseThrow();

            slot.setTeam1Id(t1.getId());
            slot.setTeam2Id(t2.getId());
            slot.replaceTeam1Player1(t1.getPlayer1());
            slot.replaceTeam1Player2(t1.getPlayer2());
            slot.replaceTeam2Player1(t2.getPlayer1());
            slot.replaceTeam2Player2(t2.getPlayer2());
            slot.setStatus(AmericanoRoundStatus.IN_PROGRESS);
            slot.setNote(t1.getDisplayName() + " vs " + t2.getDisplayName());
            storage.saveMatch(slot);
        }
        LOG.log(System.Logger.Level.INFO, "Playoff backfill for tournament {0}: filled {1}/{2} pending slots of stage {3}",
                tournamentId, filled, pendingSlots.size(), stage);
    }

    private void createPlayoffRound(EventState tournament,
                                     List<TeamState> seeded,
                                     PlayoffStage stage,
                                     int startRoundNumber) {
        // Слоты сохраняются для совместимости с ранее начатыми сетками и нестандартными составами.
        List<TeamState> settled = new ArrayList<>(seeded.stream().filter(team -> phases.isSettled(team.getMatchesPlayed())).toList());
        List<TeamState> pending = new ArrayList<>(seeded.stream().filter(team -> !phases.isSettled(team.getMatchesPlayed())).toList());
        if (settled.size() % 2 != 0) {
            pending.add(settled.remove(settled.size() - 1));
        }

        List<PlayoffMatchingEngine.Pairing> pairs = stage == PlayoffStage.ROUND_OF_16 && settled.size() == 16
                ? seedRoundOf16(tournament.getId(), settled)
                : settled.isEmpty() ? List.of() : seedPlayoffPairs(tournament.getId(), settled);
        int totalSlots = seeded.size() / 2;
        int availableCourts = phases.getConfiguredCourts(tournament.getId());

        RoundState round = storage.createRound(RoundDraft.builder()
                .tournament(tournament)
                .roundNumber(startRoundNumber)
                .status(AmericanoRoundStatus.IN_PROGRESS)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(Math.min(totalSlots, availableCourts))
                .phase(TournamentPhase.PLAYOFF)
                .note(stage.name())
                .build());

        RoundState savedRound = storage.saveRound(round);

        List<MatchState> matches = new ArrayList<>();
        for (int i = 0; i < pairs.size(); i++) {
            long t1id = pairs.get(i).team1Id();
            long t2id = pairs.get(i).team2Id();
            TeamState t1 = storage.team(t1id).orElseThrow();
            TeamState t2 = storage.team(t2id).orElseThrow();

            matches.add(storage.createMatch(MatchDraft.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .team1Id(t1id)
                    .team2Id(t2id)
                    .team1Player1(t1.getPlayer1())
                    .team1Player2(t1.getPlayer2())
                    .team2Player1(t2.getPlayer1())
                    .team2Player2(t2.getPlayer2())
                    .isDoubles(true)
                    .status(i < availableCourts ? AmericanoRoundStatus.IN_PROGRESS : AmericanoRoundStatus.QUEUED)
                    .courtNumber(i < availableCourts ? i + 1 : null)
                    .pairingConfirmed(true)
                    .playoffStage(stage)
                    .note(t1.getDisplayName() + " vs " + t2.getDisplayName())
                    .build()));
        }
        for (int i = pairs.size(); i < totalSlots; i++) {
            matches.add(storage.createMatch(MatchDraft.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(i + 1)
                    .playoffStage(stage)
                    .note("TBD vs TBD")
                    .build()));
        }

        storage.saveMatches(matches);
        savedRound.replaceMatches(matches);

        // Создаём следующие раунды с TBD командами (если нужно) по полному размеру стадии
        // (totalSlots), а не по числу реально заполненных пар (pairs.size()), иначе при частичном
        // посеве цепочка следующих стадий получилась бы короче, чем нужно.
        PlayoffStage nextStage = nextStage(stage);
        if (nextStage != null && totalSlots > 1) {
            createTbdPlayoffRounds(tournament, nextStage, startRoundNumber + 1, (totalSlots + 1) / 2);
        }
    }

    /**
     * Строит пары четвертьфинала/play-in через {@link PlayoffMatchingEngine} (2-0 против 0-2,
     * 1-1 между собой, повторные встречи исключаются по возможности). {@code seeded} уже
     * отсортирован по квалификационному рейтингу — позиция в списке становится посевом,
     * matchesWon (0/1/2) — сигналом "силы" для разведения лучших команд по разным парам.
     * Приоритет {@code REMATCH_FIRST}: анти-реванш важнее сохранения группы по результату,
     * группа важнее посева (в отличие от {@link #seedNextPlayoffStage}, где нет понятия
     * "группы по результату").
     */
    private List<PlayoffMatchingEngine.Pairing> seedPlayoffPairs(Long tournamentId, List<TeamState> seeded) {
        List<PlayoffMatchingEngine.Candidate> candidates = new ArrayList<>();
        for (int i = 0; i < seeded.size(); i++) {
            TeamState t = seeded.get(i);
            candidates.add(new PlayoffMatchingEngine.Candidate(t.getId(), i + 1, t.getMatchesWon()));
        }

        PlayoffMatchingEngine.MatchingResult result = matchingEngine.match(
                candidates, buildPriorOpponentsMap(tournamentId), PlayoffMatchingEngine.PriorityOrder.REMATCH_FIRST);

        if (!result.allConstraintsSatisfied()) {
            LOG.log(System.Logger.Level.WARNING, "Playoff seeding for tournament {0}: {1}", tournamentId, result.warning());
        }
        return result.pairings();
    }

    /** История встреч по всем сыгранным матчам турнира (любая фаза) — для анти-реванш проверки движка подбора соперников. */
    Map<Long, Set<Long>> buildPriorOpponentsMap(Long tournamentId) {
        Map<Long, Set<Long>> opponents = new HashMap<>();
        storage.matches(tournamentId).stream()
                .filter(MatchState::isCompleted)
                .filter(m -> m.getTeam1Id() != null && m.getTeam2Id() != null)
                .forEach(m -> {
                    opponents.computeIfAbsent(m.getTeam1Id(), k -> new HashSet<>()).add(m.getTeam2Id());
                    opponents.computeIfAbsent(m.getTeam2Id(), k -> new HashSet<>()).add(m.getTeam1Id());
                });
        return opponents;
    }

    private void createTbdPlayoffRounds(EventState tournament, PlayoffStage stage,
                                         int roundNumber, int matchCount) {
        RoundState round = storage.createRound(RoundDraft.builder()
                .tournament(tournament)
                .roundNumber(roundNumber)
                .status(AmericanoRoundStatus.PENDING)
                .pointsPerMatch(1)
                .isDoubles(true)
                .courts(matchCount)
                .phase(TournamentPhase.PLAYOFF)
                .note(stage.name())
                .build());

        RoundState savedRound = storage.saveRound(round);

        List<MatchState> matches = new ArrayList<>();
        for (int i = 0; i < matchCount; i++) {
            matches.add(storage.createMatch(MatchDraft.builder()
                    .round(savedRound)
                    .tournament(tournament)
                    .matchNumber(i + 1)
                    .isDoubles(true)
                    .status(AmericanoRoundStatus.PENDING)
                    .courtNumber(i + 1)
                    .playoffStage(stage)
                    .note("TBD vs TBD")
                    .build()));
        }
        storage.saveMatches(matches);

        PlayoffStage next = nextStage(stage);
        if (next != null && matchCount > 1) {
            createTbdPlayoffRounds(tournament, next, roundNumber + 1, matchCount / 2);
        }
    }

    /**
     * Как только все матчи текущей стадии плей-офф завершены, формирует пары следующей стадии
     * через {@link PlayoffMatchingEngine}: вместо жёсткого слота "победитель матча N идёт в матч
     * N/2" пары считаются заново по посеву, сериям побед и истории встреч всех победителей стадии.
     */
    private void tryFormNextPlayoffStage(MatchState match) {
        PlayoffStage stage = match.getPlayoffStage();
        if (stage == null) return;

        PlayoffStage nextStage = nextStage(stage);
        if (nextStage == null) {
            if (stage == PlayoffStage.FINAL) {
                finishTournament(match);
            }
            return;
        }

        List<MatchState> stageMatches = storage.matchesInStage(
                match.getTournament().getId(), stage);
        if (stageMatches.stream().anyMatch(m -> !m.isCompleted())) {
            return; // ждём остальные матчи этой стадии
        }

        List<TeamState> winners = stageMatches.stream()
                .map(this::winnerOf)
                .filter(Objects::nonNull)
                .toList();
        if (nextStage == PlayoffStage.SEMI_FINAL) {
            var semifinals = storage.matchesInStage(match.getTournament().getId(), nextStage);
            if (stageMatches.size() == 3) {
                var direct = semifinals.stream().filter(this::hasDirectSemifinalTeam)
                        .flatMap(slot -> Stream.of(slot.getTeam1Id(), slot.getTeam2Id()))
                        .filter(Objects::nonNull).map(roster::getActiveTeam).toList();
                winners = Stream.concat(direct.stream(), winners.stream()).toList();
            }
            var assigned = semifinals.stream().filter(slot -> slot.getTeam1Id() != null && slot.getTeam2Id() != null)
                    .flatMap(slot -> Stream.of(slot.getTeam1Id(), slot.getTeam2Id()))
                    .filter(Objects::nonNull).collect(Collectors.toSet());
            winners = winners.stream().filter(team -> !assigned.contains(team.getId())).toList();
        }
        if (winners.size() < 2) return;

        seedNextPlayoffStage(match.getTournament(), winners, nextStage);
    }

    private boolean hasDirectSemifinalTeam(MatchState match) {
        return match.getPlayoffStage() == PlayoffStage.SEMI_FINAL
                && (match.getTeam1Id() != null ^ match.getTeam2Id() != null);
    }

    /**
     * Финал завершён: определяет чемпиона и 2-е место (currentPosition 1/2 — то же поле,
     * что уже используется для итоговых мест в TeamAmericanoService.updateTeamPositions),
     * переводит турнир в статус FINALIZADO.
     */
    private void finishTournament(MatchState finalMatch) {
        TeamState champion = winnerOf(finalMatch);
        TeamState runnerUp = loserOf(finalMatch);
        if (champion == null || runnerUp == null) return;

        EventState tournament = finalMatch.getTournament();
        matchCommands.closeFinal(tournament, champion, runnerUp);

        LOG.log(System.Logger.Level.INFO, "Tournament {0} finished: champion={1}, runner-up={2}",
                tournament.getId(), champion.getDisplayName(), runnerUp.getDisplayName());
        events.finished(tournament.getId(), storage.teamView(champion), storage.teamView(runnerUp));
    }

    private TeamState winnerOf(MatchState m) {
        if (m.getTeam1Games() == null || m.getTeam2Games() == null) return null;
        Long winnerId = m.getTeam1Games() > m.getTeam2Games() ? m.getTeam1Id() : m.getTeam2Id();
        return winnerId == null ? null : storage.team(winnerId).orElse(null);
    }

    private TeamState loserOf(MatchState m) {
        if (m.getTeam1Games() == null || m.getTeam2Games() == null) return null;
        Long loserId = m.getTeam1Games() > m.getTeam2Games() ? m.getTeam2Id() : m.getTeam1Id();
        return loserId == null ? null : storage.team(loserId).orElse(null);
    }

    /** Считает пары через движок и заполняет уже существующие TBD-матчи следующей стадии (созданы в createTbdPlayoffRounds). */
    private void seedNextPlayoffStage(EventState tournament, List<TeamState> winners, PlayoffStage nextStage) {
        Map<Long, Integer> seedByTeamId = new HashMap<>();
        List<TeamState> ranked = storage.rankedTeams(tournament.getId());
        for (int i = 0; i < ranked.size(); i++) {
            seedByTeamId.put(ranked.get(i).getId(), i + 1);
        }

        List<PlayoffMatchingEngine.Candidate> candidates = winners.stream()
                .map(t -> new PlayoffMatchingEngine.Candidate(
                        t.getId(), seedByTeamId.getOrDefault(t.getId(), Integer.MAX_VALUE), t.getMatchesWon()))
                .toList();

        // Для полуфинала (и далее) разведение сильнейших и анти-реванш важнее посева —
        // не тот порядок приоритетов, что при первичном посеве четвертьфинала из квалификации.
        PlayoffMatchingEngine.MatchingResult result = matchingEngine.match(
                candidates, buildPriorOpponentsMap(tournament.getId()), PlayoffMatchingEngine.PriorityOrder.REMATCH_FIRST);
        if (!result.allConstraintsSatisfied()) {
            LOG.log(System.Logger.Level.WARNING, "Playoff seeding for tournament {0} stage {1}: {2}", tournament.getId(), nextStage, result.warning());
        }

        Map<Long, TeamState> teamById = winners.stream()
                .collect(Collectors.toMap(TeamState::getId, t -> t));
        List<MatchState> nextMatches = storage.matchesInStage(
                tournament.getId(), nextStage);
        boolean hasEarlySemifinal = nextStage == PlayoffStage.SEMI_FINAL
                && nextMatches.stream().anyMatch(slot -> slot.getTeam1Id() != null && slot.getTeam2Id() != null);
        boolean hasDirectSemifinal = nextMatches.stream().anyMatch(this::hasDirectSemifinalTeam);
        if (nextStage == PlayoffStage.SEMI_FINAL) {
            nextMatches = nextMatches.stream()
                    .filter(slot -> slot.getTeam1Id() == null || slot.getTeam2Id() == null)
                    .sorted(Comparator.comparing((MatchState slot) -> !hasDirectSemifinalTeam(slot))
                            .thenComparing(MatchState::getMatchNumber)).toList();
        }
        List<PlayoffMatchingEngine.Pairing> pairings = new ArrayList<>(result.pairings());
        nextMatches.stream().filter(this::hasDirectSemifinalTeam).findFirst().ifPresent(slot -> {
            Long direct = slot.getTeam1Id() != null ? slot.getTeam1Id() : slot.getTeam2Id();
            pairings.sort(Comparator.comparing(pair -> !direct.equals(pair.team1Id()) && !direct.equals(pair.team2Id())));
        });

        for (int i = 0; i < pairings.size() && i < nextMatches.size(); i++) {
            PlayoffMatchingEngine.Pairing pairing = pairings.get(i);
            MatchState nextMatch = nextMatches.get(i);
            TeamState t1 = teamById.get(pairing.team1Id());
            TeamState t2 = teamById.get(pairing.team2Id());

            nextMatch.setTeam1Id(t1.getId());
            nextMatch.replaceTeam1Player1(t1.getPlayer1());
            nextMatch.replaceTeam1Player2(t1.getPlayer2());
            nextMatch.setTeam2Id(t2.getId());
            nextMatch.replaceTeam2Player1(t2.getPlayer1());
            nextMatch.replaceTeam2Player2(t2.getPlayer2());
            if (hasEarlySemifinal || hasDirectSemifinal) queuePlayoffMatch(nextMatch);
            else makePlayoffMatchReady(nextMatch);
            nextMatch.setNote(t1.getDisplayName() + " vs " + t2.getDisplayName());

            RoundState nextRound = nextMatch.getRound();
            if (nextRound.getStatus() == AmericanoRoundStatus.PENDING) {
                nextRound.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                storage.saveRound(nextRound);
            }

            MatchState savedNextMatch = storage.saveMatch(nextMatch);
            events.advanced(tournament.getId(), storage.matchView(savedNextMatch));
        }
    }

    private void tryAutoCompleteRound(Long roundId) {
        storage.round(roundId)
                .filter(r -> r.getStatus() == AmericanoRoundStatus.IN_PROGRESS)
                .filter(r -> !EarlyPlayoffSeeding.OPEN_ROUND_NOTE.equals(r.getNote()))
                .ifPresent(round -> {
                    long completed = storage.completedMatchCount(roundId);
                    long total = storage.matchCount(roundId);
                    if (completed >= total && total > 0) {
                        round.complete();
                        storage.saveRound(round);
                        LOG.log(System.Logger.Level.INFO, "Round {0} auto-completed (phase={1})",
                                round.getRoundNumber(), round.getPhase());
                    }
                });
    }

    private int largestPowerOf2(int n) {
        int p = 1;
        while (p * 2 <= n) p *= 2;
        return p;
    }

    private PlayoffStage playoffStageFor(int n) {
        if (n >= 16) return PlayoffStage.ROUND_OF_16;
        if (n >= 8)  return PlayoffStage.QUARTER_FINAL;
        if (n >= 4)  return PlayoffStage.SEMI_FINAL;
        return PlayoffStage.FINAL;
    }

    private PlayoffStage nextStage(PlayoffStage stage) {
        return switch (stage) {
            case ROUND_OF_16  -> PlayoffStage.QUARTER_FINAL;
            case QUARTER_FINAL -> PlayoffStage.SEMI_FINAL;
            case SEMI_FINAL    -> PlayoffStage.FINAL;
            case FINAL         -> null;
        };
    }
}
