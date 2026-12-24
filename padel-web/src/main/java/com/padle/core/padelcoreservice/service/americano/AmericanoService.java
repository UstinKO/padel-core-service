package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.padelcoreservice.dto.americano.*;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.admin.AdminAmericanoState;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.conduct.americano.AmericanoConduct;
import com.padle.core.application.conduct.americano.AmericanoConduct.MatchState;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerName;
import com.padle.core.application.conduct.americano.AmericanoConduct.PlayerState;
import com.padle.core.application.conduct.americano.AmericanoConduct.RoundState;
import com.padle.core.application.conduct.americano.AmericanoEnrollment;
import com.padle.core.application.conduct.americano.AmericanoFormatType;
import com.padle.core.application.conduct.americano.AmericanoRoundCommands;
import com.padle.core.application.conduct.americano.AmericanoScheduling;
import com.padle.core.application.conduct.americano.AmericanoStandings;
import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductChange;
import com.padle.core.application.conduct.history.ConductSubject;
import com.padle.core.application.conduct.points.AdditionalPoints;
import com.padle.core.application.conduct.points.ScoreSheet;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.TournamentRegistrationMapper;
import com.padle.core.padelcoreservice.mapper.americano.AmericanoMapper;
import com.padle.core.web.admin.AdminTournamentAccess;
import com.padle.core.web.conduct.americano.AmericanoCancellation;
import com.padle.core.web.conduct.americano.AmericanoConsole;
import com.padle.core.web.player.PublicAmericanoState;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class AmericanoService implements AdminAmericanoState, PublicAmericanoState, AmericanoConsole {

    private final PlayerProfiles profiles;
    private final AmericanoEnrollment enrollment;
    private final AmericanoCancellation cancel;
    private final TournamentCardStore tournaments;
    private final AmericanoConduct conduct;
    private final AmericanoRoundCommands roundCommands;
    private final AmericanoMapper americanoMapper;
    private final TournamentRegistrationMapper registrationMapper;
    private final AdminTournamentAccess tournamentAccessService;
    private final AdditionalPoints additionalPoints;
    private final AmericanoScheduling scheduling;

    // ═══════════════════════════════════════════════════════════════════════
    // РЕГИСТРАЦИЯ НА ТУРНИР
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    public TournamentRegistrationDto registerForAmericano(Long tournamentId, Long playerId, Owner currentOwner) {
        return registrationMapper.toDto(ConductCommandErrors.translate(() -> enrollment.registerForAmericano(
                tournamentId, playerId, context -> tournamentAccessService.assertCanManage(currentOwner, context))));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ОТМЕНА РЕГИСТРАЦИИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    public void cancelRegistration(Long tournamentId, Long playerId, String reason, Owner currentOwner) {
        ConductCommandErrors.translate(() -> enrollment.cancelRegistration(tournamentId, playerId, reason,
                context -> tournamentAccessService.assertCanManage(currentOwner, context),
                registration -> cancel.cancel(registration, currentOwner, reason)));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ИНИЦИАЛИЗАЦИЯ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    @Timed(
            name = "americano.initialize.time",
            description = "Time taken to initialize Americano tournament (generate players/rounds/matches)",
            tags = {"service=americano", "operation=initialize"}
    )
    @Transactional
    public void initializeAmericanoTournament(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        TournamentCard tournament = requireTournament(tournamentId);
        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());
        ConductCommandErrors.translate(() -> scheduling.initialize(tournamentId, tournament, parameters(config)));
    }

    @Transactional
    public AmericanoScheduling.GenerationResult generateRounds(Long tournamentId, AmericanoConfigDto config,
                                                               AmericanoFormatType requestedMode) {
        return ConductCommandErrors.translate(() -> scheduling.generateRounds(tournamentId, parameters(config), requestedMode));
    }

    @Transactional(readOnly = true)
    public List<AmericanoRoundDto> previewRounds(Long tournamentId, AmericanoConfigDto config, Owner currentOwner) {
        TournamentCard tournament = requireTournament(tournamentId);
        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());
        var rounds = ConductCommandErrors.translate(() -> scheduling.preview(tournamentId, parameters(config)));
        return rounds.stream().map(preview -> {
            var dto = americanoMapper.toDto(preview.round());
            dto.setByePlayerNames(preview.byePlayerNames());
            return dto;
        }).toList();
    }

    private AmericanoScheduling.Parameters parameters(AmericanoConfigDto config) {
        return new AmericanoScheduling.Parameters(config.getPointsPerMatch(), config.getCourts(),
                config.getTotalRounds(), config.getGenerationMode());
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ РАУНДАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(value = ConductAction.START_ROUND, subject = ConductSubject.AMERICANO_ROUND)
    public AmericanoRoundDto startRound(Long roundId, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        ConductCommandErrors.translate(() -> roundCommands.startRound(round));
        return americanoMapper.toDto(round);
    }

    @Transactional
    @ConductChange(value = ConductAction.COMPLETE_ROUND, subject = ConductSubject.AMERICANO_ROUND)
    public AmericanoRoundDto completeRound(Long roundId, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        ConductCommandErrors.translate(() -> roundCommands.completeRound(round));
        return americanoMapper.toDto(round);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ МАТЧАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(value = ConductAction.RESULT, subject = ConductSubject.AMERICANO_RESULT)
    public AmericanoMatchDto submitMatchResult(AmericanoMatchResultDto resultDto, Owner currentOwner) {
        return saveResult(resultDto, currentOwner);
    }

    public AmericanoMatchDto correctFinishedScore(AmericanoMatchResultDto resultDto, Owner owner) {
        var match = conduct.match(resultDto.getMatchId())
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
        var tournament = requireTournament(match.getTournamentId());
        tournamentAccessService.assertCanManage(owner, tournament.accessContext());
        if (tournament.fields().estado() != TournamentStatus.FINALIZADO) {
            throw new InvalidStateException("finished.results.unavailable");
        }
        return saveResult(resultDto, owner);
    }

    private AmericanoMatchDto saveResult(AmericanoMatchResultDto resultDto, Owner currentOwner) {

        MatchState match = conduct.match(resultDto.getMatchId())
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(match.getTournamentId()).accessContext());

        var saved = ConductCommandErrors.translate(() -> roundCommands.recordResult(match,
                resultDto.getTeam1Score(), resultDto.getTeam2Score(), roundId -> completeRound(roundId, currentOwner)));
        return americanoMapper.toDto(saved);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ОБНОВЛЕНИЕ СТАТИСТИКИ ИГРОКОВ
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Пересчитывает уникальных партнёров и соперников по всем сыгранным матчам.
     * Вызывается после завершения каждого раунда.
     */
    @Transactional
    public void updateUniquePartnersOpponents(Long tournamentId) {
        roundCommands.updateUniquePartnersOpponents(tournamentId);
    }

    @Transactional
    public void updatePlayerPositions(Long tournamentId) {
        roundCommands.updatePlayerPositions(tournamentId);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УПРАВЛЕНИЕ ИГРОКАМИ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(ConductAction.ROSTER)
    public void dropOutPlayer(Long tournamentId, AmericanoDropoutDto dropoutDto, Owner currentOwner) {
        log.info("Player {} dropping out from tournament {}", dropoutDto.getPlayerId(), tournamentId);

        PlayerState ap = conduct.player(tournamentId, dropoutDto.getPlayerId())
                .orElseThrow(() -> new ResourceNotFoundException("Player not found in tournament"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(ap.getTournamentId()).accessContext());

        ConductCommandErrors.translate(() -> roundCommands.withdrawPlayer(ap, dropoutDto.getReason()));
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ПОЛУЧЕНИЕ ДАННЫХ
    // ═══════════════════════════════════════════════════════════════════════

    public List<AmericanoPlayerDto> getRanking(Long tournamentId, String sortBy, String sortDirection) {
        ScoreSheet sheet = additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId));
        return getSortedPlayers(tournamentId, sortBy, "DESC".equalsIgnoreCase(sortDirection), sheet)
                .stream().map(player -> playerStats(player, sheet)).toList();
    }

    private AmericanoPlayerDto playerStats(PlayerState player, ScoreSheet sheet) {
        AmericanoPlayerDto dto = americanoMapper.toDto(player);
        long playerId = player.getPlayer().id();
        dto.setMatchPoints(sheet.base(playerId, player.getTotalScore()));
        dto.setAdditionalPoints(sheet.points(playerId));
        dto.setTotalScore(sheet.total(playerId, player.getTotalScore()));
        return dto;
    }

    public AmericanoRankingDto getRankingWithDetails(Long tournamentId, RankingCriteria criteria) {
        TournamentCard tournament = requireTournament(tournamentId);

        ScoreSheet sheet = additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId));
        List<PlayerState> players = getSortedPlayers(
                tournamentId, criteria.getSortBy(), !criteria.isAscending(), sheet);

        int totalRounds = conduct.maxRoundNumber(tournamentId);
        int completedRounds = conduct.completedRoundCount(tournamentId);

        AtomicInteger pos = new AtomicInteger(1);
        List<AmericanoPlayerRankingDto> rankingDtos = players.stream()
                .map(p -> {
                    AmericanoPlayerRankingDto dto = americanoMapper.toRankingDto(p);
                    long playerId = p.getPlayer().id();
                    dto.setMatchPoints(sheet.base(playerId, p.getTotalScore()));
                    dto.setAdditionalPoints(sheet.points(playerId));
                    dto.setTotalScore(sheet.total(playerId, p.getTotalScore()));
                    dto.setPosition(pos.getAndIncrement());
                    return dto;
                })
                .collect(Collectors.toList());

        // Определяем тип формата и качество сетки
        List<RoundState> rounds =
                conduct.rounds(tournamentId);
        var format = scheduling.assess(rounds, players);

        return AmericanoRankingDto.builder()
                .tournamentId(tournamentId)
                .tournamentName(tournament.fields().nombre())
                .totalRounds(totalRounds)
                .completedRounds(completedRounds)
                .formatType(format.formatType())
                .formatMessage(format.message())
                .partnerRepeatCount(format.partnerRepeatCount())
                .maxByeDifference(format.maxByeDifference())
                .ranking(rankingDtos)
                .build();
    }

    private List<PlayerState> getSortedPlayers(Long tournamentId, String sortBy, boolean descending, ScoreSheet sheet) {
        return AmericanoStandings.sort(conduct.players(tournamentId), sortBy, descending, sheet);
    }

    public List<AmericanoRoundDto> getRounds(Long tournamentId) {
        var rounds = conduct.rounds(tournamentId);
        var players = conduct.activePlayers(tournamentId);
        var matchesByRound = conduct.matches(tournamentId).stream()
                .collect(Collectors.groupingBy(MatchState::getRoundId));
        return rounds.stream()
                .map(round -> roundWithByePlayers(round, players, matchesByRound.getOrDefault(round.getId(), List.of())))
                .toList();
    }

    public AmericanoRoundDto getRound(Long roundId) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));
        return roundWithByePlayers(round, conduct.activePlayers(round.getTournamentId()), round.getMatches());
    }

    private AmericanoRoundDto roundWithByePlayers(RoundState round, List<PlayerState> players,
                                                   List<MatchState> matches) {
        var dto = americanoMapper.toDto(round);
        dto.setByePlayerNames(calcByePlayerNames(round.getId(), players, matches));
        return dto;
    }

    private List<String> calcByePlayerNames(Long roundId, List<PlayerState> allPlayers, List<MatchState> matches) {
        if (matches.isEmpty()) {
            log.warn("В раунде {} нет матчей — все игроки считаются отдыхающими", roundId);
        }

        Set<Long> playingIds = matches.stream()
                .flatMap(m -> Stream.of(m.getTeam1Player1(), m.getTeam1Player2(), m.getTeam2Player1(), m.getTeam2Player2()))
                .filter(Objects::nonNull)
                .map(PlayerName::id)
                .collect(Collectors.toSet());

        List<String> byePlayers = allPlayers.stream()
                .filter(ap -> !playingIds.contains(ap.getPlayer().id()))
                .map(ap -> ap.getPlayer().getNombreCompleto())
                .toList();

        // Вызывается на каждый раунд при каждом просмотре страницы турнира — только DEBUG
        log.debug("Раунд {}: матчей {}, играют {}, отдыхают {}",
                roundId, matches.size(), playingIds.size(), byePlayers.size());
        return byePlayers;
    }

    public List<AmericanoMatchDto> getMatches(Long tournamentId) {
        return conduct.matches(tournamentId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public List<AmericanoMatchDto> getMatchesByRound(Long roundId) {
        return conduct.roundMatches(roundId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public AmericanoMatchDto getMatch(Long matchId) {
        return conduct.match(matchId)
                .map(americanoMapper::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("Match not found"));
    }

    public List<AmericanoMatchDto> getPlayerMatches(Long tournamentId, Long playerId) {
        profiles.findById(playerId).orElseThrow(() -> new ResourceNotFoundException("Player not found"));
        return conduct.playerMatches(tournamentId, playerId)
                .stream().map(americanoMapper::toDto).collect(Collectors.toList());
    }

    public AmericanoPlayerDto getPlayerStats(Long tournamentId, Long playerId) {
        return conduct.player(tournamentId, playerId)
                .map(player -> playerStats(player, additionalPoints.sheet(AdditionalPoints.Scope.forAmericano(tournamentId))))
                .orElseThrow(() -> new ResourceNotFoundException("Player not found in tournament"));
    }

    public boolean isInitialized(Long tournamentId) {
        return conduct.initialized(tournamentId);
    }

    public int getActivePlayersCount(Long tournamentId) {
        return conduct.activePlayerCount(tournamentId);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ЗАВЕРШЕНИЕ ТУРНИРА
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(ConductAction.FINISH)
    public AmericanoRankingDto finishTournament(Long tournamentId, RankingCriteria criteria, Owner currentOwner) {
        log.info("Finishing Americano tournament={}", tournamentId);

        TournamentCard tournament = requireTournament(tournamentId);

        tournamentAccessService.assertCanManage(currentOwner, tournament.accessContext());

        ConductCommandErrors.translate(() -> roundCommands.requireCompletedRounds(tournamentId));

        AmericanoRankingDto ranking = getRankingWithDetails(tournamentId, criteria);

        conduct.finish(tournamentId, AmericanoFinalOrder.from(criteria.getSortBy(), criteria.isAscending()));

        AmericanoPlayerRankingDto winner = ranking.getRanking().get(0);
        log.info("Tournament finished. Winner: {} {} score={} wins={}",
                winner.getPlayerName(), winner.getPlayerLastName(),
                winner.getTotalScore(), winner.getMatchesWon());

        return ranking;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // ВСПОМОГАТЕЛЬНЫЕ МЕТОДЫ
    // ═══════════════════════════════════════════════════════════════════════

    private TournamentCard requireTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found"));
    }

    private Long idOf(PlayerName p) {
        return p != null ? p.id() : null;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // УВЕДОМЛЕНИЯ
    // ═══════════════════════════════════════════════════════════════════════

    @Transactional
    @ConductChange(value = ConductAction.ROUND_SETTINGS, subject = ConductSubject.AMERICANO_ROUND)
    public void updateRoundPointsLimit(Long roundId, int newLimit, Owner currentOwner) {
        RoundState round = conduct.round(roundId)
                .orElseThrow(() -> new ResourceNotFoundException("Round not found"));

        tournamentAccessService.assertCanManage(currentOwner, requireTournament(round.getTournamentId()).accessContext());

        ConductCommandErrors.translate(() -> roundCommands.changePointsLimit(round, newLimit));
    }

}
