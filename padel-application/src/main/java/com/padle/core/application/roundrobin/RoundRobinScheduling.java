package com.padle.core.application.roundrobin;

import com.padle.core.engines.roundrobin.RoundRobinSchedule;
import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoPlayerStatus;
import com.padle.core.application.conduct.americano.AmericanoRoundStatus;
import com.padle.core.application.conduct.americano.RoundRobinScoringMode;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.roundrobin.RoundRobinStorage.Match;
import com.padle.core.application.roundrobin.RoundRobinStorage.Round;
import com.padle.core.application.roundrobin.RoundRobinStorage.Team;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class RoundRobinScheduling {
    private static final System.Logger LOG = System.getLogger(RoundRobinScheduling.class.getName());

    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final RoundRobinStorage storage;
    private final RoundRobinRankingQuery rankingQuery;

    public record Parameters(Integer courts, Integer pointsPerMatch, RoundRobinScoringMode scoringMode) {}

    public record Preview(List<Team> teams, List<List<RoundRobinSchedule.Pair>> rounds) {}

    @Transactional
    @ConductChange(ConductAction.START)
    public RoundRobinRanking initialize(Long tournamentId, Parameters config) {
        LOG.log(System.Logger.Level.INFO, "Initializing Team Americano: tournamentId={0}, courts={1}, points={2}",
                tournamentId, config.courts(), config.pointsPerMatch());

        validateConfig(config);
        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found"));
        validateForInit(tournament);

        // Загружаем подтверждённые пары
        List<PairData> pairs = loadPairs(tournamentId);

        if (pairs.size() < 2) {
            throw ConductCommandFailure.rejected(
                    "Se necesitan al menos 2 parejas confirmadas. Actuales: " + pairs.size());
        }

        LOG.log(System.Logger.Level.INFO, "Found {0} confirmed pairs", pairs.size());

        List<Team> teams = prepareTeams(tournament, pairs);

        // Генерируем Round Robin расписание
        List<Round> rounds = generateRoundRobin(tournament, teams, config);

        // Сразу переводим все раунды и матчи в IN_PROGRESS
        for (Round round : rounds) {
            round.start(LocalDateTime.now());
            storage.saveRound(round);
            for (Match match : round.getMatches()) {
                match.setStatus(AmericanoRoundStatus.IN_PROGRESS);
                storage.saveResult(match);
            }
        }

        LOG.log(System.Logger.Level.INFO, "Team Americano initialized: {0} teams, {1} rounds",
                teams.size(), rounds.size());

        return rankingQuery.compose(storage.initializedRanking(tournament.id(), teams, rounds));
    }

    private List<Team> prepareTeams(TournamentCard tournament, List<PairData> pairs) {
        var existing = storage.teams(tournament.id());
        if (!existing.isEmpty()) {
            boolean sameRoster = existing.size() == pairs.size() && pairs.stream().allMatch(pair ->
                    existing.stream().anyMatch(team -> team.getPlayer1().id().equals(pair.player1.id())
                            && Objects.equals(Optional.ofNullable(team.getPlayer2()).map(PlayerName::id),
                                    Optional.ofNullable(pair.player2).map(PlayerName::id))));
            if (!sameRoster) throw ConductCommandFailure.rejected("round_robin.error.roster");
            return existing.stream().sorted(Comparator.comparing(Team::getTeamNumber)).toList();
        }
        return storage.addTeams(tournament.id(), java.util.stream.IntStream.range(0, pairs.size()).mapToObj(index -> {
            var pair = pairs.get(index);
            return Team.builder().tournamentId(tournament.id()).player1(pair.player1).player2(pair.player2)
                    .player2Name(pair.player2Name).player2Phone(pair.player2Phone).teamNumber(index + 1)
                    .currentPosition(0).status(AmericanoPlayerStatus.ACTIVE).build();
        }).toList());
    }

    @Transactional(readOnly = true)
    public Preview preview(Long tournamentId, Parameters config) {

        LOG.log(System.Logger.Level.INFO, "Previewing Team Americano rounds: tournamentId={0}", tournamentId);

        validateConfig(config);
        getTournament(tournamentId);

        // Загружаем подтверждённые пары (та же логика что в initialize)

        List<PairData> pairs = loadPairs(tournamentId);

        if (pairs.size() < 2) {
            throw ConductCommandFailure.rejected(
                    "Se necesitan al menos 2 parejas confirmadas. Actuales: " + pairs.size());
        }

        // Строим временные объекты Team без сохранения
        int teamNum = 1;
        List<Team> teams = new ArrayList<>();
        for (PairData pair : pairs) {
            Team team = Team.builder()
                    .tournamentId(tournamentId)
                    .player1(pair.player1)
                    .player2(pair.player2)
                    .player2Name(pair.player2Name)
                    .player2Phone(pair.player2Phone)
                    .teamNumber(teamNum++)
                    .build();
            teams.add(team);
        }

        return new Preview(teams, RoundRobinSchedule.rounds(teams.size(), config.courts()));
    }

    private List<Round> generateRoundRobin(TournamentCard tournament,
                                                    List<Team> teams,
                                                    Parameters config) {
        int T = teams.size();
        int courts = config.courts();
        int points = config.scoringMode() == RoundRobinScoringMode.SETS ? 6 : config.pointsPerMatch();

        var roundSlots = RoundRobinSchedule.rounds(T, courts);

        // Создаём сущности
        List<Round> savedRounds = new ArrayList<>();

        for (int r = 0; r < roundSlots.size(); r++) {
            var slot = roundSlots.get(r);

            Round round = Round.builder()
                    .tournamentId(tournament.id())
                    .roundNumber(r + 1)
                    .status(AmericanoRoundStatus.PENDING)
                    .pointsPerMatch(points)
                    .scoringMode(config.scoringMode())

                    .courts(courts)
                    .note("Ronda " + (r + 1))
                    .build();

            Round savedRound = storage.addRound(round);

            List<Match> matches = new ArrayList<>();
            for (int c = 0; c < slot.size(); c++) {
                var pair = slot.get(c);
                Team t1 = teams.get(pair.first());
                Team t2 = teams.get(pair.second());

                Match match = Match.builder()
                        .round(savedRound)
                        .tournamentId(tournament.id())
                        .matchNumber(c + 1)
                        .team1Id(t1.getId()).team2Id(t2.getId())
                        .team1Player1(t1.getPlayer1())
                        .team1Player2(t1.getPlayer2())
                        .team2Player1(t2.getPlayer1())
                        .team2Player2(t2.getPlayer2())
                        .status(AmericanoRoundStatus.PENDING)
                        .courtNumber(c + 1)
                        .note("Equipo " + t1.getTeamNumber() + " vs Equipo " + t2.getTeamNumber())
                        .build();
                matches.add(match);
            }

            matches.forEach(storage::addMatch);
            savedRound.setMatches(matches);
            savedRounds.add(savedRound);
        }

        return savedRounds;
    }

    private List<PairData> loadPairs(Long tournamentId) {
        // Загружаем ВСЕ регистрации турнира (CONFIRMED + PARTNER_INVITED)
        Map<Long, List<View>> byMain = registrations.orderedRoster(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.isDoubleRegistration()) && row.mainPlayerId() != null
                        && (row.status() == RegistrationStatus.CONFIRMED || row.status() == RegistrationStatus.PARTNER_INVITED))
                .collect(Collectors.groupingBy(View::mainPlayerId));
        List<PairData> pairs = new ArrayList<>();
        for (var entry : byMain.entrySet()) {
            var group = entry.getValue();
            group.stream().filter(row -> row.player().id().equals(entry.getKey())).findFirst()
                    .filter(row -> row.status() == RegistrationStatus.CONFIRMED)
                    .map(main -> pair(main, group)).ifPresent(pairs::add);
        }
        LOG.log(System.Logger.Level.INFO, "Загружено {0} пар турнира {1}", pairs.size(), tournamentId);
        return pairs;
    }

    private PairData pair(View main, List<View> group) {
        var partner = group.stream().filter(row -> !row.player().id().equals(main.player().id())).findFirst()
                .map(View::player).orElse(main.partner());
        return partner == null
                ? new PairData(PlayerName.from(main.player()), null, buildPartnerName(main), main.partnerPhone())
                : new PairData(PlayerName.from(main.player()), PlayerName.from(partner), null, null);
    }

    private record PairData(PlayerName player1, PlayerName player2, String player2Name, String player2Phone) {}

    private TournamentCard getTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found: " + tournamentId));
    }

    private void validateForInit(TournamentCard tournament) {
        if (tournament.fields().tipo() != TournamentType.AMERICANO && tournament.fields().tipo() != TournamentType.AMERICANO_TEAMS) {
            throw ConductCommandFailure.rejected("El torneo no es de tipo AMERICANO");
        }
        if (tournament.fields().modalidad() != Modalidad.DOBLES) {
            throw ConductCommandFailure.rejected("Team Americano requiere modalidad DOBLES");
        }
        if (tournament.fields().estado() != TournamentStatus.CERRADO) {
            throw ConductCommandFailure.rejected(
                    "El torneo debe estar en estado CERRADO para inicializarlo. Actual: "
                            + tournament.fields().estado());
        }
        if (!storage.rounds(tournament.id()).isEmpty()) {
            throw ConductCommandFailure.rejected("El torneo ya fue inicializado");
        }
    }

    private String buildPartnerName(View reg) {
        String first = reg.partnerFirstName() != null ? reg.partnerFirstName() : "";
        String last  = reg.partnerLastName()  != null ? reg.partnerLastName()  : "";
        return (first + " " + last).trim();
    }

    private void validateConfig(Parameters config) {
        if (config.courts() == null || config.courts() < 1 || config.courts() > 10
                || config.scoringMode() == null) throw ConductCommandFailure.rejected("round_robin.error.config");
        if (config.scoringMode() == RoundRobinScoringMode.POINTS
                && (config.pointsPerMatch() == null || config.pointsPerMatch() < 1
                || config.pointsPerMatch() > 1000)) throw ConductCommandFailure.rejected("round_robin.error.config");
    }
}
