package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.admin.AdminPlayoffState;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.PlayoffConduct;
import com.padle.core.application.conduct.playoff.PlayoffMatchOperations;
import com.padle.core.application.conduct.playoff.PlayoffPairs;
import com.padle.core.application.conduct.playoff.PlayoffTournamentCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.MatchState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.RoundState;
import com.padle.core.application.conduct.playoff.TeamPlayoffState.TeamState;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import com.padle.core.application.registration.PaymentAttendance;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding.Pair;
import com.padle.core.engines.playoff.QualificationPairing;
import com.padle.core.engines.playoff.QualificationSchedule;
import com.padle.core.engines.playoff.TeamWaiting;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchSuggestionDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffAddTeamRequest;
import com.padle.core.padelcoreservice.dto.americano.TeamPlayoffTeamRequest;
import com.padle.core.web.conduct.playoff.PlayoffConsole;
import com.padle.core.web.conduct.playoff.PlayoffRoundViews;
import com.padle.core.web.player.PublicTeamPlayoffState;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Primary
@RequiredArgsConstructor
public class TeamPlayoffService implements AdminPlayoffState, PublicTeamPlayoffState, PlayoffConsole, PlayoffMatchOperations, PaymentAttendance.Conduct {
    private final PlayoffTournamentCommands commands;
    private final TeamPlayoffReadService readService;
    private final TeamPlayoffWrites storage;
    private final TeamQualificationScheduling qualificationScheduling;
    private final TeamPlayoffReads reads;

    @Transactional(readOnly = true)
    public PlayoffRoundViews.HistoricalParticipant historicalParticipant(Long matchId, int side) {
        return readService.historicalParticipant(matchId, side);
    }

    public MatchState linkHistoricalParticipant(Long matchId, int side, String expectedName, Long playerId, String firstName, String lastName) {
        return ConductCommandErrors.translate(() -> commands.linkHistoricalParticipant(matchId, side, expectedName, playerId, firstName, lastName));
    }

    public TeamState addTeam(Long tournamentId, TeamPlayoffAddTeamRequest req) {
        return ConductCommandErrors.translate(() -> commands.addTeam(tournamentId, req));
    }

    public TeamState updateTeam(Long teamId, TeamPlayoffTeamRequest req) {
        return ConductCommandErrors.translate(() -> commands.updateTeam(teamId, req));
    }

    public void removeTeam(Long teamId) {
        ConductCommandErrors.translate(() -> commands.removeTeam(teamId));
    }

    public TeamState markNoShow(Long teamId) {
        return ConductCommandErrors.translate(() -> commands.markNoShow(teamId));
    }

    public TeamState cancelNoShow(Long teamId) {
        return ConductCommandErrors.translate(() -> commands.cancelNoShow(teamId));
    }

    public List<Team> getTeams(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getTeams(tournamentId));
    }

    @Transactional(readOnly = true)
    public List<AmericanoTeamDto> getTeamDtos(Long tournamentId) {
        return reads.teams(tournamentId).stream().sorted(Comparator.comparing(Team::getTeamNumber))
                .map(this::toDto).toList();
    }

    public Set<Long> findConductIds(List<Long> tournamentIds) {
        return ConductCommandErrors.translate(() -> commands.findConductIds(tournamentIds));
    }

    public boolean isQualificationStarted(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.isQualificationStarted(tournamentId));
    }

    public boolean isPlayoffStarted(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.isPlayoffStarted(tournamentId));
    }

    public boolean canInitPlayoff(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.canInitPlayoff(tournamentId));
    }

    public RoundState initQualification(Long tournamentId, int courts) {
        return ConductCommandErrors.translate(() -> commands.initQualification(tournamentId, courts));
    }

    public MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber) {
        return ConductCommandErrors.translate(() -> commands.createQualificationMatch(tournamentId, team1Id, team2Id, courtNumber));
    }

    public MatchState createQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, int courtNumber, boolean approvedOverride, String overrideReason) {
        return ConductCommandErrors.translate(() -> commands.createQualificationMatch(tournamentId, team1Id, team2Id, courtNumber, approvedOverride, overrideReason));
    }

    public MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id) {
        return ConductCommandErrors.translate(() -> commands.queueQualificationMatch(tournamentId, team1Id, team2Id));
    }

    public MatchState queueQualificationMatch(Long tournamentId, Long team1Id, Long team2Id, boolean approvedOverride, String overrideReason) {
        return ConductCommandErrors.translate(() -> commands.queueQualificationMatch(tournamentId, team1Id, team2Id, approvedOverride, overrideReason));
    }

    public MatchState assignCourtToQueuedMatch(Long matchId, int courtNumber) {
        return ConductCommandErrors.translate(() -> commands.assignCourtToQueuedMatch(matchId, courtNumber));
    }

    public void removeFromQueue(Long matchId) {
        ConductCommandErrors.translate(() -> commands.removeFromQueue(matchId));
    }

    /**
     * Матчи турнира в общей очереди по времени ожидания — дольше всех ждущая пара первой.
     * Считается здесь, а не в {@link #toMatchDto}, потому что {@code queuePosition}/{@code waitingMinutes}
     * зависят от порядка всей очереди, а не от самого матча.
     */
    @Transactional(readOnly = true)
    public List<AmericanoMatchDto> getQueue(Long tournamentId) {
        return readService.queue(tournamentId);
    }

    public MatchState submitQualResult(Long matchId, int team1Games, int team2Games) {
        return ConductCommandErrors.translate(() -> commands.submitQualResult(matchId, team1Games, team2Games));
    }

    public EarlyPlayoff earlyPlayoff(Long tournamentId, Long firstId, Long secondId) {
        return ConductCommandErrors.translate(() -> commands.earlyPlayoff(tournamentId, firstId, secondId));
    }

    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court) {
        return ConductCommandErrors.translate(() -> commands.confirmEarlyPlayoff(tournamentId, firstId, secondId, court));
    }

    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court, boolean approvedOverride) {
        return ConductCommandErrors.translate(() -> commands.confirmEarlyPlayoff(tournamentId, firstId, secondId, court, approvedOverride));
    }

    public MatchState confirmEarlyPlayoff(Long tournamentId, Long firstId, Long secondId, Integer court, boolean approvedOverride, String overrideReason) {
        return ConductCommandErrors.translate(() -> commands.confirmEarlyPlayoff(tournamentId, firstId, secondId, court, approvedOverride, overrideReason));
    }

    public boolean hasEarlyBracket(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.hasEarlyBracket(tournamentId));
    }

    public void initPlayoff(Long tournamentId) {
        ConductCommandErrors.translate(() -> commands.initPlayoff(tournamentId));
    }

    public void regeneratePlayoff(Long tournamentId) {
        ConductCommandErrors.translate(() -> commands.regeneratePlayoff(tournamentId));
    }

    public MatchState submitPlayoffResult(Long matchId, int team1Games, int team2Games) {
        return ConductCommandErrors.translate(() -> commands.submitPlayoffResult(matchId, team1Games, team2Games));
    }

    public MatchState submitPlayoffResultForPair(Long matchId, int team1Games, int team2Games, Long expectedTeam1, Long expectedTeam2) {
        return ConductCommandErrors.translate(() -> commands.submitPlayoffResultForPair(matchId, team1Games, team2Games, expectedTeam1, expectedTeam2));
    }

    public void advanceAfterPairCorrection(MatchState match) {
        ConductCommandErrors.translate(() -> commands.advanceAfterPairCorrection(match));
    }

    @Transactional(readOnly = true)
    public TeamAmericanoRankingDto getQualRanking(Long tournamentId) {
        return readService.qualificationRanking(tournamentId);
    }

    public List<Round> getQualRounds(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getQualRounds(tournamentId));
    }

    /**
     * Номер квалификационного матча ("1-й"/"2-й") отдельно для каждой из двух команд матча —
     * в отличие от {@link Match#getMatchNumber()} (сквозной номер в рамках раунда).
     * Нужен, чтобы в карточке ввода счёта было видно, какой это по счёту матч именно для пары.
     * Считается по всем квалификационным матчам турнира, включая незавершённые.
     * Возвращает matchId -> [ordinal команды 1, ordinal команды 2] (0, если слот не занят).
     */
    @Transactional(readOnly = true)
    public Map<Long, int[]> computeQualMatchOrdinals(Long tournamentId) {
        return readService.computeQualMatchOrdinals(tournamentId);
    }

    public List<Round> getPlayoffRounds(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getPlayoffRounds(tournamentId));
    }

    public List<Match> getPlayoffMatches(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getPlayoffMatches(tournamentId));
    }

    public int getConfiguredCourts(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getConfiguredCourts(tournamentId));
    }

    public List<Match> getActiveMatches(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.getActiveMatches(tournamentId));
    }

    /**
     * Команды, доступные для назначения на корт прямо сейчас: активны, отмечены присутствующими
     * (оплата на доступность не влияет), не заняты в другом матче и не выбрали лимит
     * в 2 квалификационных матча.
     */
    @Transactional(readOnly = true)
    public List<AmericanoTeamDto> getAvailableTeamsForQualification(Long tournamentId) {
        var qualification = reads.matches(tournamentId, TournamentPhase.QUALIFICATION);
        return reads.activeTeams(tournamentId).stream()
                .filter(this::isAttended)
                .filter(team -> {
                    var games = qualification.stream().filter(match -> involves(match, team.getId())).toList();
                    return games.size() < 2 && games.stream().noneMatch(Match::isActive);
                })
                .map(this::toDto).toList();
    }

    /**
     * Те же команды, что и {@link #getAvailableTeamsForQualification}, но разбитые на 3 группы
     * для координатора: ещё не сыгравшие ни одного матча (высший приоритет), ожидающие 2-й матч
     * (для них на DTO заполнены {@code matchesWon}/{@code matchesLost} — итог 1-го матча)
     * и завершившие оба квалификационных матча (только для информации, не для выбора).
     */
    @Transactional(readOnly = true)
    public QualificationTeamGroups getQualificationTeamGroups(Long tournamentId) {
        var qualification = reads.matches(tournamentId, TournamentPhase.QUALIFICATION);
        var teams = reads.activeTeams(tournamentId).stream().sorted(Comparator.comparing(Team::getTeamNumber)).toList();
        List<AmericanoTeamDto> notPlayed = new ArrayList<>();
        List<AmericanoTeamDto> awaitingSecond = new ArrayList<>();
        List<AmericanoTeamDto> done = new ArrayList<>();
        for (var team : teams) {
            var games = qualification.stream().filter(match -> involves(match, team.getId())).toList();
            long completed = games.stream().filter(Match::isCompleted).count();
            if (completed >= 2) {
                done.add(toDto(team));
            } else if (isAttended(team)) {
                if (games.isEmpty()) {
                    notPlayed.add(toDto(team));
                } else if (completed == 1 && games.stream().noneMatch(Match::isActive)) {
                    awaitingSecond.add(toDto(team));
                }
            }
        }
        return new QualificationTeamGroups(List.copyOf(notPlayed), List.copyOf(awaitingSecond), List.copyOf(done));
    }

    private boolean involves(Match match, Long teamId) {
        return teamId.equals(match.getTeam1Id()) || teamId.equals(match.getTeam2Id());
    }

    private boolean isAttended(Team team) {
        return Boolean.TRUE.equals(team.getAttended()) && (team.getPlayer2() != null
                || (team.getPlayer2Name() != null && !team.getPlayer2Name().isBlank()));
    }

    /**
     * Предлагает соперника для 2-го тура квалификации команде, только что завершившей 1-й матч:
     * с тем же результатом (победа/поражение), ещё не сыгравшего 2-й матч и не занятого прямо
     * сейчас. При нечётном числе команд правило переопределяется: проигравший приоритетно
     * встречается с "дополнительной" командой и получает свой 2-й матч раньше, а не ждёт партнёра
     * с тем же результатом; победитель ищет соперника по обычному правилу. Иначе — через
     * {@link QualificationPairing}: если для команды не нашлось партнёра с тем же результатом,
     * победители и проигравшие пересчитываются батчем, чтобы два "хвостовых" исключения
     * не сводились друг с другом.
     * Ничего не создаёт — координатор подтверждает пару или назначает другую вручную.
     */
    @Transactional(readOnly = true)
    public Optional<AmericanoTeamDto> suggestSecondRoundOpponent(Long tournamentId, Long teamId) {
        return suggestSecondRoundPairings(tournamentId).stream()
                .filter(p -> p.getTeam1().getId().equals(teamId) || p.getTeam2().getId().equals(teamId))
                .findFirst().map(p -> p.getTeam1().getId().equals(teamId) ? p.getTeam2() : p.getTeam1());
    }

    /**
     * Формирует пары для всех команд, ожидающих соперника прямо сейчас.
     * Используется доской кортов, чтобы не предлагать одну и ту же команду на два корта сразу.
     * <p>
     * Приоритет команд, ещё не сыгравших ни одного матча, абсолютный: пока таких команд ≥2,
     * предложения W-W/L-L для 2-го тура квалификации не формируются ("0 матчей → сначала дать
     * первый матч всем командам"). Если после разбивки на пары остаётся ровно 1 такая команда,
     * действует правило "дополнительной" команды (пара с проигравшим, а не с победителем первого
     * завершившегося матча). Только когда команд без матчей не осталось — обычные W-W/L-L
     * предложения 2-го тура.
     */
    @Transactional(readOnly = true)
    public List<AmericanoMatchSuggestionDto> suggestSecondRoundPairings(Long tournamentId) {
        var state = qualificationScheduling.snapshot(tournamentId, null);
        var byId = state.teams().stream().collect(Collectors.toMap(Team::getId, Function.identity()));
        return QualificationSchedule.suggest(state.inputs(), state.meetings()).stream().map(pair -> {
            var first = toDto(byId.get(pair.first()));
            var second = toDto(byId.get(pair.second()));
            applyWaiting(first, state.waiting().get(pair.first()));
            applyWaiting(second, state.waiting().get(pair.second()));
            return AmericanoMatchSuggestionDto.builder().team1(first).team2(second)
                    .firstMatch(pair.firstMatch()).priority(pair.extra()).mixed(pair.mixed()).build();
        }).toList();
    }

    public SchedulingState qualificationSchedulingState(long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.qualificationSchedulingState(tournamentId));
    }

    public PairSafety playoffPairSafety(long tournamentId, PlayoffStage stage, Set<Long> replaced, List<PlayoffPairs.Pair> proposed) {
        return ConductCommandErrors.translate(() -> commands.playoffPairSafety(tournamentId, stage, replaced, proposed));
    }

    public void validateParticipantsReady(MatchState match) {
        ConductCommandErrors.translate(() -> commands.validateParticipantsReady(match));
    }

    public void validatePlayoffStart(MatchState match) {
        ConductCommandErrors.translate(() -> commands.validatePlayoffStart(match));
    }

    public void validateQualificationPriority(long tournamentId) {
        ConductCommandErrors.translate(() -> commands.validateQualificationPriority(tournamentId));
    }

    public MatchState confirmPlayoffPair(Long matchId, boolean approvedOverride, String reason) {
        return ConductCommandErrors.translate(() -> commands.confirmPlayoffPair(matchId, approvedOverride, reason));
    }

    public PlayoffConduct.QualificationPreview qualificationPreview(Long tournamentId, Long first, Long second, Long matchId) {
        return ConductCommandErrors.translate(() -> commands.qualificationPreview(tournamentId, first, second, matchId));
    }

    private void applyWaiting(AmericanoTeamDto dto, TeamWaiting.Waiting waiting) {
        dto.setWaitingSeconds(waiting.currentSeconds());
        dto.setMaximumWaitingSeconds(waiting.maximumSeconds());
        dto.setTotalWaitingSeconds(waiting.totalSeconds());
        dto.setWaitingSince(waiting.since());
    }

    public MatchState changeMatchCourt(Long matchId, int newCourtNumber) {
        return ConductCommandErrors.translate(() -> commands.changeMatchCourt(matchId, newCourtNumber));
    }

    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId) {
        return ConductCommandErrors.translate(() -> commands.changeMatchTeam(matchId, slot, newTeamId));
    }

    public MatchTeamChangeResult changeMatchTeam(Long matchId, int slot, Long newTeamId, boolean approvedOverride, String overrideReason) {
        return ConductCommandErrors.translate(() -> commands.changeMatchTeam(matchId, slot, newTeamId, approvedOverride, overrideReason));
    }

    public boolean isQualificationDone(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.isQualificationDone(tournamentId));
    }

    public int importFromRegistrations(Long tournamentId) {
        return ConductCommandErrors.translate(() -> commands.importFromRegistrations(tournamentId));
    }

    public boolean isRegisteredAsTeam(Long tournamentId, Long mainPlayerId) {
        return ConductCommandErrors.translate(() -> commands.isRegisteredAsTeam(tournamentId, mainPlayerId));
    }

    public void syncPaymentStatusForTournament(Long tournamentId) {
        ConductCommandErrors.translate(() -> commands.syncPaymentStatusForTournament(tournamentId));
    }

    public void syncPaymentStatusForTournament(Long tournamentId, Set<Long> presenceChanges) {
        ConductCommandErrors.translate(() -> commands.syncPaymentStatusForTournament(tournamentId, presenceChanges));
    }

    public TeamState addTeamFromRegistration(Long tournamentId, Long registrationId, boolean hasPaid, boolean attended) {
        return ConductCommandErrors.translate(() -> commands.addTeamFromRegistration(tournamentId, registrationId, hasPaid, attended));
    }

    /**
     * Номер команды — постоянный идентификатор для координатора, не меняется при пересортировке
     * по результатам квалификации (в отличие от {@code currentPosition}/места). Префикс
     * добавляется только здесь, в представлении Team Playoff.
     */
    @Transactional(readOnly = true)
    public AmericanoTeamDto toDto(TeamState team) {
        return toDto(storage.teamView(team));
    }

    private AmericanoTeamDto toDto(Team team) {
        return readService.toDto(team);
    }

    /**
     * Перенесено из TeamPlayoffViewController — нужно и контроллеру (рендер страниц),
     * и сервису (сериализация payload'а для WebSocket-уведомлений).
     */
    @Transactional(readOnly = true)
    public AmericanoMatchDto toMatchDto(MatchState match) {
        return toMatchDto(storage.matchView(match));
    }

    @Transactional(readOnly = true)
    public AmericanoMatchDto toMatchDto(Match match) {
        return readService.toMatchDto(match);
    }

    public void notifyAfterCommit(MatchState... matches) {
        ConductCommandErrors.translate(() -> commands.notifyAfterCommit(matches));
    }
}
