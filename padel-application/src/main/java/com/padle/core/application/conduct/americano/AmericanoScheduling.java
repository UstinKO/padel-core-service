package com.padle.core.application.conduct.americano;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.service.americano.AmericanoScheduleEngine;
import com.padle.core.padelcoreservice.service.americano.AmericanoScheduleValidator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class AmericanoScheduling {
    private static final System.Logger LOG = System.getLogger(AmericanoScheduling.class.getName());

    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final AmericanoConduct conduct;
    private final AmericanoRoundCommands roundCommands;

    public record Parameters(int pointsPerMatch, int courts, int totalRounds, AmericanoFormatType generationMode) {}

    public record PreviewRound(RoundState round, List<String> byePlayerNames) {}

    @Transactional
    @ConductChange(ConductAction.START)
    public void initialize(Long tournamentId, TournamentCard tournament, Parameters config) {
        LOG.log(System.Logger.Level.INFO, "Initializing Americano tournament={0} config={1}", tournamentId, config);

        if (tournament.fields().tipo() != TournamentType.AMERICANO) {
            throw ConductCommandFailure.rejected("Tournament is not Americano type");
        }
        if (tournament.fields().modalidad() != Modalidad.INDIVIDUAL) {
            throw ConductCommandFailure.rejected("Americano tournaments are only available in individual mode");
        }
        if (conduct.initialized(tournamentId)) {
            throw ConductCommandFailure.rejected("Tournament already initialized");
        }
        if (tournament.fields().estado() != TournamentStatus.CERRADO) {
            throw ConductCommandFailure.rejected(
                    "Tournament must be in CERRADO status to initialize. Current: " + tournament.fields().estado());
        }

        List<Profile> confirmed = registrations.confirmedPlayers(tournamentId);

        int playerCount = confirmed.size();
        LOG.log(System.Logger.Level.INFO, "Found {0} confirmed registrations", playerCount);

        if (playerCount < 4) {
            throw ConductCommandFailure.rejected(
                    "Minimum 4 players required for Americano. Current: " + playerCount);
        }

        // Случайная жеребьёвка начальных позиций
        List<Profile> shuffled = new ArrayList<>(confirmed);
        Collections.shuffle(shuffled);

        List<PlayerState> americanoPlayers = IntStream.range(0, shuffled.size())
                .mapToObj(i -> PlayerState.builder()
                        .tournamentId(tournamentId)
                        .player(shuffled.get(i))
                        .initialPosition(i + 1)
                        .currentPosition(i + 1)
                        .build())
                .collect(Collectors.toList());

        conduct.addPlayers(americanoPlayers);

        // Генерируем раунды с выбором алгоритма
        AmericanoFormatType mode = config.generationMode();
        GenerationResult result = generateRounds(tournamentId, config, mode);

        roundCommands.startInitializedRounds(tournamentId);

        LOG.log(System.Logger.Level.INFO, "Americano tournament initialized: {0} players, {1} rounds, format={2}",
                playerCount, config.totalRounds(), result.formatType());
    }

    /**
     * Точка входа: строит расписание через {@link AmericanoScheduleEngine}, проверяет его
     * {@link AmericanoScheduleValidator} и сохраняет раунды. Возвращает результат с типом формата.
     */
    @Transactional
    public GenerationResult generateRounds(Long tournamentId, Parameters config,
                                           AmericanoFormatType requestedMode) {

        if (tournaments.find(tournamentId).isEmpty()) throw ConductCommandFailure.notFound("Tournament not found");
        List<PlayerState> players = conduct.activePlayers(tournamentId);

        int N = players.size();
        int courts = config.courts();
        int totalRounds = config.totalRounds();

        boolean perfectPossible = AmericanoScheduleEngine.isPerfectCycleAchievable(N, courts, totalRounds);
        if (requestedMode == AmericanoFormatType.FULL && !perfectPossible) {
            throw ConductCommandFailure.rejected(String.format(
                    "Full Americano imposible para N=%d, courts=%d, rounds=%d", N, courts, totalRounds));
        }

        List<List<AmericanoScheduleEngine.MatchSlot>> slots =
                AmericanoScheduleEngine.generate(N, courts, totalRounds);
        validateGeneratedSchedule(N, courts, slots, perfectPossible);

        List<RoundState> rounds = persistRounds(tournamentId, players, slots, config);

        // ── Пост-проверка ───────────────────────────────────────────────────
        var result = assess(rounds, players);
        LOG.log(System.Logger.Level.INFO, "Format verification: requested={0}, verified={1}, repeats={2}, maxByeDiff={3}",
                requestedMode, result.formatType(), result.partnerRepeatCount(), result.maxByeDifference());
        return result;
    }

    public GenerationResult assess(List<RoundState> rounds, List<PlayerState> players) {
        AmericanoFormatType verified = verifyFormat(rounds, players.size());
        int repeatCount = countPartnerRepeats(rounds);
        int maxByeDiff = calcMaxByeDifference(players);
        String message = buildFormatMessage(verified, repeatCount, maxByeDiff);
        return new GenerationResult(verified, repeatCount, maxByeDiff, message);
    }

    /**
     * Расписание, нарушающее обязательные условия валидатора, не подтверждается (бросает
     * исключение, а не сохраняется): неполный/некорректный раунд — всегда ошибка; повтор
     * партнёрской пары — ошибка и там, где он математически недостижим (значит баг генератора).
     */
    private void validateGeneratedSchedule(int n, int courts, List<List<AmericanoScheduleEngine.MatchSlot>> slots,
                                           boolean perfectPossible) {
        AmericanoScheduleValidator.ScheduleReport validation = AmericanoScheduleValidator.validate(n, courts, slots);
        if (!validation.hardViolations().isEmpty()) {
            throw ConductCommandFailure.rejected(
                    "Расписание Americano некорректно: " + String.join("; ", validation.hardViolations()));
        }
        if (perfectPossible && validation.partnerRepeats() > 0) {
            throw ConductCommandFailure.rejected(
                    "Внутренняя ошибка генератора Americano: обнаружен повтор партнёрской пары "
                            + "там, где это математически недостижимо");
        }
    }

    // ── Сохранение раундов в БД ──────────────────────────────────────────────

    /**
     * Преобразует раунды {@link AmericanoScheduleEngine.MatchSlot} в сущности и сохраняет.
     * Игроки, не попавшие в матчи раунда, получают bye (запись в PlayerState.byeCount).
     */
    private List<RoundState> persistRounds(Long tournamentId,
                                               List<PlayerState> players,
                                               List<List<AmericanoScheduleEngine.MatchSlot>> allRoundSlots,
                                               Parameters config) {
        List<RoundState> savedRounds = new ArrayList<>();

        for (int r = 0; r < allRoundSlots.size(); r++) {
            List<AmericanoScheduleEngine.MatchSlot> slots = allRoundSlots.get(r);
            int roundNumber = r + 1;

            RoundState round = RoundState.builder()
                    .tournamentId(tournamentId)
                    .roundNumber(roundNumber)
                    .status(AmericanoRoundStatus.PENDING)
                    .pointsPerMatch(config.pointsPerMatch())
                    .isDoubles(true)
                    .courts(config.courts())
                    .note("Ronda " + roundNumber)
                    .build();

            RoundState savedRound = conduct.addRound(round);
            markByePlayers(players, slots, roundNumber);

            List<MatchState> matches = buildMatches(savedRound, players, slots);
            conduct.addMatches(savedRound.getId(), matches);
            savedRound.setMatches(matches);
            savedRounds.add(savedRound);
        }

        return savedRounds;
    }

    private void markByePlayers(List<PlayerState> players, List<AmericanoScheduleEngine.MatchSlot> slots,
                                int roundNumber) {
        Set<Integer> playingIndices = playingIndices(slots);
        IntStream.range(0, players.size())
                .filter(i -> !playingIndices.contains(i))
                .forEach(i -> {
                    PlayerState ap = players.get(i);
                    ap.setByeCount(ap.getByeCount() + 1);
                    ap.setLastByeRound(roundNumber);
                    conduct.savePlayer(ap);
                });
    }

    private Set<Integer> playingIndices(List<AmericanoScheduleEngine.MatchSlot> slots) {
        return slots.stream()
                .flatMap(s -> Stream.of(s.team1A(), s.team1B(), s.team2A(), s.team2B()))
                .collect(Collectors.toSet());
    }

    /**
     * Строит сущности матчей раунда из слотов движка — корт берётся из {@code slot.court()},
     * а не из порядкового номера матча (назначение корта — отдельный шаг движка).
     */
    private List<MatchState> buildMatches(RoundState round,
                                                     List<PlayerState> players,
                                                     List<AmericanoScheduleEngine.MatchSlot> slots) {
        return IntStream.range(0, slots.size())
                .mapToObj(i -> {
                    AmericanoScheduleEngine.MatchSlot slot = slots.get(i);
                    return MatchState.builder()
                            .roundId(round.getId())
                            .roundNumber(round.getRoundNumber())
                            .pointsPerMatch(round.getPointsPerMatch())
                            .tournamentId(round.getTournamentId())
                            .matchNumber(i + 1)
                            .team1Player1(PlayerName.from(players.get(slot.team1A()).getPlayer()))
                            .team1Player2(PlayerName.from(players.get(slot.team1B()).getPlayer()))
                            .team2Player1(PlayerName.from(players.get(slot.team2A()).getPlayer()))
                            .team2Player2(PlayerName.from(players.get(slot.team2B()).getPlayer()))
                            .isDoubles(true)
                            .status(AmericanoRoundStatus.PENDING)
                            .courtNumber(slot.court())
                            .build();
                })
                .toList();
    }

    // ── Пост-проверка формата ───────────────────────────────────────────────

    /**
     * Проверяет реальный результат генерации и присваивает FULL или FLEX.
     * FULL только если: каждая пара сыграла вместе ровно 1 раз, без пропусков и повторов.
     */
    private AmericanoFormatType verifyFormat(List<RoundState> rounds, int N) {
        Map<String, Integer> partnerPairCount = new HashMap<>();

        for (RoundState round : rounds) {
            for (MatchState match : round.getMatches()) {
                String key1 = pairKey(match.getTeam1Player1().id(), match.getTeam1Player2().id());
                String key2 = pairKey(match.getTeam2Player1().id(), match.getTeam2Player2().id());
                partnerPairCount.merge(key1, 1, Integer::sum);
                partnerPairCount.merge(key2, 1, Integer::sum);
            }
        }

        long pairsTotal = (long) N * (N - 1) / 2;
        long pairsGenerated = partnerPairCount.size();

        // Проверка А: покрыты все пары ровно 1 раз
        boolean allCoveredOnce = pairsGenerated == pairsTotal
                && partnerPairCount.values().stream().allMatch(c -> c == 1);

        return allCoveredOnce ? AmericanoFormatType.FULL : AmericanoFormatType.FLEX;
    }

    private int countPartnerRepeats(List<RoundState> rounds) {
        Map<String, Integer> pairCount = new HashMap<>();
        for (RoundState round : rounds) {
            for (MatchState match : round.getMatches()) {
                pairCount.merge(pairKey(match.getTeam1Player1().id(),
                        match.getTeam1Player2().id()), 1, Integer::sum);
                pairCount.merge(pairKey(match.getTeam2Player1().id(),
                        match.getTeam2Player2().id()), 1, Integer::sum);
            }
        }
        return (int) pairCount.values().stream().filter(c -> c > 1).count();
    }

    private int calcMaxByeDifference(List<PlayerState> players) {
        Map<Long, Integer> byeMap = new HashMap<>();
        for (PlayerState ap : players) {
            byeMap.put(ap.getPlayer().id(), ap.getByeCount());
        }
        if (byeMap.isEmpty()) return 0;
        int min = byeMap.values().stream().mapToInt(v -> v).min().orElse(0);
        int max = byeMap.values().stream().mapToInt(v -> v).max().orElse(0);
        return max - min;
    }

    private String buildFormatMessage(AmericanoFormatType type, int repeats, int maxByeDiff) {
        if (type == AmericanoFormatType.FULL) {
            return "Сгенерирован Full Americano: каждая пара игроков сыграла вместе ровно 1 раз";
        }
        StringBuilder sb = new StringBuilder("Сгенерирован Flex Americano");
        if (repeats > 0) sb.append(": ").append(repeats).append(" повтор(а/ов) партнёров");
        if (maxByeDiff > 0) sb.append(", max разница bye = ").append(maxByeDiff);
        return sb.toString();
    }

    @Transactional(readOnly = true)
    public List<PreviewRound> preview(Long tournamentId, Parameters config) {
        LOG.log(System.Logger.Level.INFO, "Previewing rounds tournament={0} config={1}", tournamentId, config);

        List<PlayerState> players = conduct.activePlayers(tournamentId);

        if (players.isEmpty()) {
            // Турнир ещё не инициализирован — строим preview из регистраций
            players = registrations.confirmedPlayers(tournamentId).stream()
                    .map(player -> PlayerState.builder()
                            .tournamentId(tournamentId)
                            .player(player)
                            .initialPosition(0)
                            .currentPosition(0)
                            .status(AmericanoPlayerStatus.ACTIVE)
                            .byeCount(0)
                            .build())
                    .collect(Collectors.toList());
        }

        if (players.size() < 4) {
            throw ConductCommandFailure.rejected("Minimum 4 players required for preview");
        }

        int N = players.size();
        int courts = config.courts();
        int totalRounds = config.totalRounds();

        List<List<AmericanoScheduleEngine.MatchSlot>> allRoundSlots =
                AmericanoScheduleEngine.generate(N, courts, totalRounds);

        List<PlayerState> finalPlayers = players;
        List<RoundState> previewRounds = IntStream.range(0, allRoundSlots.size())
                .mapToObj(r -> {
                    List<AmericanoScheduleEngine.MatchSlot> slots = allRoundSlots.get(r);
                    int roundNumber = r + 1;
                    RoundState round = RoundState.builder()
                            .tournamentId(tournamentId)
                            .roundNumber(roundNumber)
                            .status(AmericanoRoundStatus.PENDING)
                            .pointsPerMatch(config.pointsPerMatch())
                            .isDoubles(true)
                            .courts(courts)
                            .note("Ronda " + roundNumber + " (preview)")
                            .build();
                    round.setMatches(buildMatches(round, finalPlayers, slots));
                    return round;
                })
                .toList();

        // В раунде видны имена игроков, пропускающих матчи.
        return previewRounds.stream()
                .map(round -> {

                    // Вычисляем ID игроков, участвующих в матчах этого раунда
                    Set<Long> playingIds = round.getMatches().stream()
                            .flatMap(m -> Stream.of(
                                    m.getTeam1Player1() != null ? m.getTeam1Player1().id() : null,
                                    m.getTeam1Player2() != null ? m.getTeam1Player2().id() : null,
                                    m.getTeam2Player1() != null ? m.getTeam2Player1().id() : null,
                                    m.getTeam2Player2() != null ? m.getTeam2Player2().id() : null
                            ))
                            .filter(Objects::nonNull)
                            .collect(Collectors.toSet());

                    // Игроки, не участвующие в матчах → bye
                    List<String> byeNames = finalPlayers.stream()
                            .filter(ap -> !playingIds.contains(ap.getPlayer().id()))
                            .map(ap -> ap.getPlayer().getNombreCompleto())
                            .collect(Collectors.toList());

                    LOG.log(System.Logger.Level.DEBUG, "Раунд {0}: играют {1}, отдыхают {2}",
                            round.getRoundNumber(), playingIds.size(), byeNames.size());

                    return new PreviewRound(round, byeNames);
                })
                .collect(Collectors.toList());
    }

    private String pairKey(Long a, Long b) {
        return a < b ? a + "_" + b : b + "_" + a;
    }

    public record GenerationResult(
            AmericanoFormatType formatType,
            int partnerRepeatCount,
            int maxByeDifference,
            String message
    ) {
    }
}
