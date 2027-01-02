package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import com.padle.core.engines.playoff.TeamWaiting;
import com.padle.core.engines.playoff.EarlyPlayoffSeeding;
import com.padle.core.web.conduct.playoff.PlayoffRoundViews;
import com.padle.core.application.conduct.americano.PlayoffStage;
import com.padle.core.application.conduct.americano.TournamentPhase;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Match;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Round;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.Team;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads.TeamSlot;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.dto.americano.AmericanoMatchDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoRoundDto;
import com.padle.core.padelcoreservice.dto.americano.AmericanoTeamDto;
import com.padle.core.padelcoreservice.dto.americano.TeamAmericanoRankingDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.TeamPlayingSideMapper;
import com.padle.core.padelcoreservice.mapper.TeamPlayoffRoundMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TeamPlayoffReadService implements PlayoffRoundViews {
    private final TeamPlayoffReads reads;
    private final TeamPlayingSideMapper playingSideMapper;
    private final TeamPlayoffRoundMapper mapper;
    private final TournamentCardStore tournamentCards;

    public List<AmericanoRoundDto> rounds(List<Round> source) {
        if (source.isEmpty()) return List.of();
        long eventId = source.get(0).getTournamentId();
        var byRound = reads.matches(eventId).stream()
                .filter(match -> !match.isQueued()).collect(Collectors.groupingBy(Match::getRoundId));
        return source.stream().map(round -> {
            var dto = mapper.round(round,
                    byRound.getOrDefault(round.getId(), List.of()).stream().map(this::toMatchDto).toList());
            if (EarlyPlayoffSeeding.isEarlyRoundNote(round.getNote())) dto.setNote("ROUND_OF_16");
            return dto;
        }).toList();
    }

    public void qualificationOrdinals(Long eventId, List<AmericanoRoundDto> rounds) {
        var ordinals = computeQualMatchOrdinals(eventId);
        rounds.forEach(round -> round.getMatches().forEach(match -> {
            var values = ordinals.get(match.getId());
            if (values != null) {
                match.setTeam1MatchOrdinal(values[0] > 0 ? values[0] : null);
                match.setTeam2MatchOrdinal(values[1] > 0 ? values[1] : null);
            }
        }));
    }

    public List<AmericanoRoundDto> qualificationWaves(List<AmericanoRoundDto> rounds) {
        if (rounds.isEmpty()) return rounds;
        var container = rounds.get(0);
        var byWave = container.getMatches().stream().collect(Collectors.groupingBy(match -> Math.max(
                Objects.requireNonNullElse(match.getTeam1MatchOrdinal(), 1),
                Objects.requireNonNullElse(match.getTeam2MatchOrdinal(), 1)), TreeMap::new, Collectors.toList()));
        var courtOrder = Comparator.comparing(AmericanoMatchDto::getCourtNumber,
                Comparator.nullsLast(Comparator.naturalOrder()));
        return byWave.entrySet().stream().map(entry ->
                mapper.wave(container, entry.getKey(), entry.getValue().stream().sorted(courtOrder).toList())).toList();
    }

    Map<Long, int[]> computeQualMatchOrdinals(Long tournamentId) {
        List<Match> qualMatches = reads.matches(tournamentId, TournamentPhase.QUALIFICATION);

        Map<Long, List<Match>> matchesByTeam = new HashMap<>();
        for (Match m : qualMatches) {
            if (m.getTeam1Id() != null) {
                matchesByTeam.computeIfAbsent(m.getTeam1Id(), k -> new ArrayList<>()).add(m);
            }
            if (m.getTeam2Id() != null) {
                matchesByTeam.computeIfAbsent(m.getTeam2Id(), k -> new ArrayList<>()).add(m);
            }
        }

        Map<Long, Map<Long, Integer>> ordinalByTeamThenMatch = new HashMap<>();
        matchesByTeam.forEach((teamId, matches) -> {
            List<Match> sorted = matches.stream()
                    .sorted(Comparator.comparing(Match::getMatchNumber))
                    .toList();
            Map<Long, Integer> ordinals = new HashMap<>();
            for (int i = 0; i < sorted.size(); i++) {
                ordinals.put(sorted.get(i).getId(), i + 1);
            }
            ordinalByTeamThenMatch.put(teamId, ordinals);
        });

        Map<Long, int[]> result = new HashMap<>();
        for (Match m : qualMatches) {
            int ordinal1 = m.getTeam1Id() != null
                    ? ordinalByTeamThenMatch.getOrDefault(m.getTeam1Id(), Map.of()).getOrDefault(m.getId(), 0)
                    : 0;
            int ordinal2 = m.getTeam2Id() != null
                    ? ordinalByTeamThenMatch.getOrDefault(m.getTeam2Id(), Map.of()).getOrDefault(m.getId(), 0)
                    : 0;
            result.put(m.getId(), new int[]{ordinal1, ordinal2});
        }
        return result;
    }

    AmericanoTeamDto toDto(Team t) {
        AmericanoTeamDto dto = new AmericanoTeamDto();
        playingSideMapper.fill(t, dto);
        dto.setId(t.getId());
        dto.setTournamentId(t.getTournamentId());
        dto.setTeamNumber(t.getTeamNumber());
        dto.setCurrentPosition(t.getCurrentPosition());
        dto.setStatus(t.getStatus().name());
        dto.setDisplayName("№" + t.getTeamNumber() + " " + t.getDisplayName());

        if (t.getPlayer1() != null) {
            dto.setPlayer1Id(t.getPlayer1().getId());
            dto.setPlayer1Name(t.getPlayer1().getNombre() + " " + t.getPlayer1().getApellido());
            dto.setPlayer1Email(t.getPlayer1().getEmail());
            dto.setPlayer1Phone(t.getPlayer1().getTelefono());
            dto.setPlayer1Nivel(Nivel.orNullIfSinEspecificar(t.getPlayer1().getNivelJugador()));
        }

        if (t.getPlayer2() != null) {
            dto.setPlayer2Id(t.getPlayer2().getId());
            dto.setPlayer2Name(t.getPlayer2().getNombre() + " " + t.getPlayer2().getApellido());
            dto.setPlayer2Email(t.getPlayer2().getEmail());
            dto.setPlayer2Phone(t.getPlayer2().getTelefono());
            dto.setPlayer2Nivel(Nivel.orNullIfSinEspecificar(t.getPlayer2().getNivelJugador()));
        } else {
            dto.setPlayer2Name(t.getPlayer2Name());
            dto.setPlayer2Phone(t.getPlayer2Phone());
        }

        dto.setTotalScore(t.getTotalScore());
        dto.setMatchesPlayed(t.getMatchesPlayed());
        dto.setMatchesWon(t.getMatchesWon());
        dto.setMatchesLost(t.getMatchesLost());
        dto.setMatchesDrawn(t.getMatchesDrawn());
        dto.setPointsScored(t.getPointsScored());
        dto.setPointsConceded(t.getPointsConceded());
        dto.setPointDifference(t.getPointDifference());

        dto.setSetsWon(t.getSetsWon());
        dto.setSetsLost(t.getSetsLost());
        dto.setGamesWon(t.getGamesWon());
        dto.setGamesLost(t.getGamesLost());
        dto.setSetDifference(t.getSetDifference());
        dto.setGameDifference(t.getGameDifference());

        dto.setRegistrationSource(t.getRegistrationSource() != null ? t.getRegistrationSource().name() : null);
        dto.setHasPaid(t.getHasPaid());
        dto.setAttended(t.getAttended());
        dto.setAdminComment(t.getAdminComment());

        return dto;
    }

    public AmericanoMatchDto toMatchDto(Match m) {
        AmericanoMatchDto dto = new AmericanoMatchDto();
        dto.setId(m.getId());
        dto.setMatchNumber(m.getMatchNumber());
        dto.setCourtNumber(m.getCourtNumber());
        dto.setStatus(m.getStatus());
        dto.setIsCompleted(m.isCompleted());
        dto.setTeam1Score(m.getTeam1Score());
        dto.setTeam2Score(m.getTeam2Score());
        dto.setNote(m.getNote());
        dto.setTournamentId(m.getTournamentId());

        if (m.getTeam1Player1() != null) {
            dto.setTeam1Player1Id(m.getTeam1Player1().getId());
            dto.setTeam1Player1Name(
                    m.getTeam1Player1().fullName());
        }
        if (m.getTeam1Player2() != null) {
            dto.setTeam1Player2Id(m.getTeam1Player2().getId());
            dto.setTeam1Player2Name(
                    m.getTeam1Player2().fullName());
        } else {
            Optional.ofNullable(m.getTeam1()).ifPresent(team -> dto.setTeam1Player2Name(team.guestName()));
        }
        if (m.getTeam2Player1() != null) {
            dto.setTeam2Player1Id(m.getTeam2Player1().getId());
            dto.setTeam2Player1Name(
                    m.getTeam2Player1().fullName());
        }
        if (m.getTeam2Player2() != null) {
            dto.setTeam2Player2Id(m.getTeam2Player2().getId());
            dto.setTeam2Player2Name(
                    m.getTeam2Player2().fullName());
        } else {
            Optional.ofNullable(m.getTeam2()).ifPresent(team -> dto.setTeam2Player2Name(team.guestName()));
        }

        dto.setTeam1Games(m.getTeam1Games());
        dto.setTeam2Games(m.getTeam2Games());
        if (m.getPlayoffStage() != null) {
            dto.setPlayoffStage(m.getPlayoffStage().name());
            dto.setPlayoffPlayStarted(m.getPlayoffPlayStarted());
        }
        dto.setTeam1Id(m.getTeam1Id());
        dto.setTeam2Id(m.getTeam2Id());
        dto.setPriority(Boolean.TRUE.equals(m.getPriority()));
        dto.setPairingConfirmed(Boolean.TRUE.equals(m.getPairingConfirmed()));

        Optional.ofNullable(m.getTeam1()).ifPresent(team -> dto.setTeam1Number(team.number()));
        Optional.ofNullable(m.getTeam2()).ifPresent(team -> dto.setTeam2Number(team.number()));

        return dto;
    }

    TeamAmericanoRankingDto qualificationRanking(Long tournamentId) {
        var tournament = tournamentCards.find(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found: " + tournamentId));
        var teams = reads.ranking(tournamentId);
        var allMatches = reads.matches(tournamentId);
        var rounds = reads.rounds(tournamentId, TournamentPhase.QUALIFICATION);
        var queue = queue(teams, allMatches).stream().filter(m -> m.getPlayoffStage() == null).toList();
        var byId = teams.stream().collect(Collectors.toMap(Team::getId, Function.identity()));
        var ranking = IntStream.range(0, teams.size()).mapToObj(index -> {
            var team = teams.get(index);
            var dto = toDto(team);
            var matches = allMatches.stream().filter(match -> team.getId().equals(match.getTeam1Id())
                    || team.getId().equals(match.getTeam2Id())).toList();
            applyTournamentStatus(dto, team, matches, queue, byId);
            dto.setCurrentPosition(index + 1);
            applyQualBreakdown(dto, team.getId(), matches);
            return dto;
        }).toList();
        return TeamAmericanoRankingDto.builder().tournamentId(tournament.id()).tournamentName(tournament.fields().nombre())
                .totalRounds(rounds.size()).completedRounds((int) rounds.stream().filter(Round::isCompleted).count())
                .totalTeams(teams.size()).isFinished(!rounds.isEmpty() && rounds.stream().allMatch(Round::isCompleted))
                .ranking(ranking).build();
    }

    List<AmericanoMatchDto> queue(long tournamentId) {
        var all = reads.matches(tournamentId);
        return queue(reads.teams(tournamentId), all);
    }

    private List<AmericanoMatchDto> queue(List<Team> teams, List<Match> all) {
        LocalDateTime now = LocalDateTime.now();
        var waiting = teams.stream().collect(Collectors.toMap(
                Team::getId, team -> TeamQualificationScheduling.waiting(team, all, now)));
        List<Match> queued = all.stream()
                .filter(Match::isQueued)
                .sorted(Comparator.comparing((Match m) -> m.getPlayoffStage() != null)
                        .thenComparingLong(m -> -Math.max(
                                Objects.requireNonNullElse(waitingSeconds(waiting, m.getTeam1Id()), 0L),
                                Objects.requireNonNullElse(waitingSeconds(waiting, m.getTeam2Id()), 0L)))
                        .thenComparing(this::queueEnteredAt))
                .toList();

        List<AmericanoMatchDto> result = new ArrayList<>();
        for (int i = 0; i < queued.size(); i++) {
            Match m = queued.get(i);
            AmericanoMatchDto dto = toMatchDto(m);
            dto.setQueuePosition(i + 1);
            dto.setTeam1WaitingSeconds(waitingSeconds(waiting, m.getTeam1Id()));
            dto.setTeam2WaitingSeconds(waitingSeconds(waiting, m.getTeam2Id()));
            dto.setWaitingMinutes(Duration.between(queueEnteredAt(m), now).toMinutes());
            result.add(dto);
        }
        return result;
    }

    private LocalDateTime queueEnteredAt(Match match) {
        if (match.getPlayoffStage() == null || match.getPlayoffStage() == PlayoffStage.ROUND_OF_16) {
            return match.getCreatedAt();
        }
        return Optional.ofNullable(match.getUpdatedAt()).orElse(match.getCreatedAt());
    }

    /**
     * Разбивка по матчам для квалификационной таблицы: геймы В/П отдельно
     * по 1-му и 2-му сыгранным матчам, плюс статус 2-0/1-1/0-2 (§6/§30).
     */
    private void applyQualBreakdown(AmericanoTeamDto dto, Long teamId, List<Match> matches) {
        List<Match> completed = matches.stream().filter(match -> match.getPhase() == TournamentPhase.QUALIFICATION)
                .filter(Match::isCompleted)
                .sorted(Comparator.comparing(Match::getMatchNumber))
                .toList();

        if (!completed.isEmpty()) {
            int[] m1 = gamesForAndAgainst(completed.get(0), teamId);
            dto.setMatch1GamesWon(m1[0]);
            dto.setMatch1GamesLost(m1[1]);
        }
        if (completed.size() > 1) {
            int[] m2 = gamesForAndAgainst(completed.get(1), teamId);
            dto.setMatch2GamesWon(m2[0]);
            dto.setMatch2GamesLost(m2[1]);
        }

        dto.setQualStatus(qualStatusFor(dto.getMatchesPlayed(), dto.getMatchesWon(), dto.getMatchesLost()));
    }

    /**
     * Текущее положение команды в турнире для публичной страницы: играет прямо сейчас,
     * ждёт следующего матча, вышла в следующий этап плей-офф, выбыла, или уже чемпион/финалист.
     * "Ожидает" и "только что завершила матч" — одно и то же видимое состояние (между матчами).
     */
    private void applyTournamentStatus(AmericanoTeamDto dto, Team team, List<Match> teamMatches,
                                       List<AmericanoMatchDto> queue, Map<Long, Team> teams) {
        if (Integer.valueOf(1).equals(team.getCurrentPosition())) {
            dto.setTournamentStatus("CHAMPION");
            return;
        }
        if (Integer.valueOf(2).equals(team.getCurrentPosition())) {
            dto.setTournamentStatus("RUNNER_UP");
            return;
        }

        if (teamMatches.stream().anyMatch(Match::isInProgress)) {
            dto.setTournamentStatus("PLAYING");
            return;
        }

        Optional<Match> queuedMatch = teamMatches.stream().filter(Match::isQueued).findFirst();
        if (queuedMatch.isPresent()) {
            applyQueueInfo(dto, team.getId(), queuedMatch.orElseThrow(), queue, teams);
            return;
        }

        List<Match> playoffMatches = teamMatches.stream()
                .filter(m -> m.getPlayoffStage() != null)
                .sorted(Comparator.comparing(Match::getPlayoffStage))
                .toList();
        if (playoffMatches.stream().anyMatch(m -> m.getPlayoffStage() == PlayoffStage.SEMI_FINAL
                && (m.getTeam1Id() != null ^ m.getTeam2Id() != null))) {
            dto.setTournamentStatus("ADVANCED");
            return;
        }
        if (!playoffMatches.isEmpty()) {
            Match lastPlayoffMatch = playoffMatches.get(playoffMatches.size() - 1);
            if (lastPlayoffMatch.isCompleted()) {
                var games = gamesForAndAgainst(lastPlayoffMatch, team.getId());
                if (lastPlayoffMatch.getTeam1Games() != null && lastPlayoffMatch.getTeam2Games() != null
                        && games[0] > games[1]) {
                    dto.setTournamentStatus("ADVANCED");
                } else {
                    dto.setTournamentStatus("ELIMINATED");
                    dto.setEliminatedStage(lastPlayoffMatch.getPlayoffStage().name());
                }
                return;
            }
        }

        dto.setTournamentStatus("WAITING");
    }

    /** Позиция в очереди и имя соперника — для публичного статуса «в очереди». */
    private void applyQueueInfo(AmericanoTeamDto dto, Long teamId, Match queuedMatch,
                                List<AmericanoMatchDto> queue, Map<Long, Team> teams) {
        dto.setTournamentStatus("QUEUED");
        queue.stream()
                .filter(m -> m.getId().equals(queuedMatch.getId()))
                .findFirst()
                .ifPresent(m -> dto.setQueuePosition(m.getQueuePosition()));
        Long opponentId = teamId.equals(queuedMatch.getTeam1Id()) ? queuedMatch.getTeam2Id() : queuedMatch.getTeam1Id();
        dto.setQueueOpponentName(Optional.ofNullable(teams.get(opponentId)).map(Team::getDisplayName).orElse("—"));
    }

    private int[] gamesForAndAgainst(Match match, Long teamId) {
        boolean isTeam1 = teamId.equals(match.getTeam1Id());
        int forGames = nullToZero(isTeam1 ? match.getTeam1Games() : match.getTeam2Games());
        int againstGames = nullToZero(isTeam1 ? match.getTeam2Games() : match.getTeam1Games());
        return new int[]{forGames, againstGames};
    }

    private int nullToZero(Integer value) {
        return value != null ? value : 0;
    }

    private String qualStatusFor(int played, int won, int lost) {
        if (played < 2) return "PENDING";
        if (won == 2) return "TWO_WINS";
        if (lost == 2) return "TWO_LOSSES";
        return "SPLIT";
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ — ПЛЕЙ-ОФФ
    // ═══════════════════════════════════════════════════════════════════════

    private static Long waitingSeconds(Map<Long, TeamWaiting.Waiting> waiting, Long teamId) {
        return Optional.ofNullable(waiting.get(teamId)).map(TeamWaiting.Waiting::currentSeconds).orElse(null);
    }

    HistoricalParticipant historicalParticipant(long matchId, int side) {
        var match = reads.match(matchId).orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        var event = tournamentCards.find(match.getTournamentId())
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        if ((side != 1 && side != 2) || event.fields().tipo() != TournamentType.AMERICANO_TEAMS
                || match.getPhase() == null || !match.isCompleted()
                || match.getTeam1Games() == null || match.getTeam2Games() == null) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        var assigned = side == 1 ? match.getTeam1Player2() : match.getTeam2Player2();
        var captain = side == 1 ? match.getTeam1Player1() : match.getTeam2Player1();
        var slot = side == 1 ? match.getTeam1() : match.getTeam2();
        if (assigned != null || captain == null || slot == null) {
            throw new InvalidStateException("admin.playoff.participant.unavailable");
        }
        String name = Optional.of(slot)
                .filter(team -> Objects.equals(team.tournamentId(), match.getTournamentId()))
                .filter(team -> Objects.equals(team.captainId(), captain.getId()))
                .map(TeamSlot::guestName).filter(value -> !value.isBlank())
                .orElseThrow(() -> new InvalidStateException("admin.playoff.participant.unavailable"));
        return new HistoricalParticipant(event.fields().nombre(), toMatchDto(match), side, name);
    }
}
