package com.padle.core.padelcoreservice.rating;

import com.padle.core.application.elo.EloPilotSnapshot;
import com.padle.core.application.elo.EloStandings;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.padelcoreservice.preview.PilotEloRefresh;
import com.padle.core.padelcoreservice.security.AuthenticatedPlayerIdentityAdapter;
import com.padle.core.web.rating.EloPilotAccess;
import com.padle.core.web.rating.PilotEloRanking;
import com.padle.core.web.rating.RankingController;
import com.padle.core.web.rating.RankingMapper;
import jakarta.servlet.http.Cookie;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mapstruct.factory.Mappers;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.ui.ExtendedModelMap;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PilotEloRankingTest {
    @TempDir Path directory;
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();
    private final RankingService legacy = mock(RankingService.class);

    private EloStandings.Row row(long id) {
        return new EloStandings.Row(id, "Player " + id, "C7", true, BigDecimal.valueOf(1540),
                (int) id, 2, (int) id, null, List.of(), null, List.of());
    }

    private EloPilotSnapshot bundle() {
        return new EloPilotSnapshot(new EloStandings.Snapshot(LocalDate.of(2026, 11, 13),
                List.of(row(1), row(2))), 40, Map.of(8L, 1L));
    }

    private Path writeBundle() throws Exception {
        var path = directory.resolve("pilot.json");
        Files.writeString(path, mapper.writeValueAsString(bundle()));
        return path;
    }

    @Test
    void adminLookupUsesCurrentReplayAndResolvesLinkedProfiles() throws Exception {
        var refresh = mock(PilotEloRefresh.class);
        var properties = new EloPilotProperties(true, Set.of(1L), writeBundle());
        var advice = new PilotEloRanking(mapper, properties, new EloPilotAccess(properties, new AuthenticatedPlayerIdentityAdapter()), Optional.of(refresh));
        var fresh = new EloStandings.Snapshot(bundle().snapshot().asOf().plusDays(1), List.of(row(1), row(2)));
        when(refresh.calculate()).thenReturn(fresh);
        assertThat(advice.playerRow(8L)).contains(row(1));
        assertThat(advice.playerRow(99L)).isEmpty();
        verify(refresh, times(2)).calculate();
    }

    private MockMvc web(boolean enabled, Set<Long> ids) throws Exception {
        var properties = new EloPilotProperties(enabled, ids, writeBundle());
        var advice = new PilotEloRanking(mapper, properties, new EloPilotAccess(properties, new AuthenticatedPlayerIdentityAdapter()), Optional.empty());
        return MockMvcBuilders.standaloneSetup(new RankingController(legacy, mapper, Mappers.getMapper(RankingMapper.class)))
                .setControllerAdvice(advice)
                .setSingleView((model, request, response) -> response.getWriter()
                        .write(model.containsKey("previewElo") ? "pilot" : "legacy"))
                .build();
    }

    @Test
    void selectedPlayerGetsWholeRankingAndAliasesShareOneRow() throws Exception {
        var mvc = web(true, Set.of(1L));
        var result = mvc.perform(get("/ranking").principal(EloPilotAccessTest.player(8)))
                .andExpect(status().isOk()).andExpect(content().string("pilot"))
                .andExpect(header().string("Cache-Control", "private, no-store"))
                .andReturn();
        var model = result.getModelAndView().getModel();
        assertThat(((EloStandings.Snapshot) model.get("previewElo")).rows()).hasSize(2);
        var byPlayer = (Map<?, ?>) model.get("previewEloByPlayer");
        assertThat(byPlayer.get(8L)).isSameAs(byPlayer.get(1L));
        assertThat(result.getResponse().getHeaders("Vary")).contains("Cookie", "Authorization");
        verifyNoInteractions(legacy);
    }

    @Test
    void outsiderCannotEnablePilotByChangingRequestParametersCookiesOrHeaders() throws Exception {
        web(true, Set.of(1L)).perform(get("/ranking").principal(EloPilotAccessTest.player(2))
                        .param("playerId", "1").param("pilot", "true").param("previewElo", "true")
                        .cookie(new Cookie("playerId", "1")).header("X-Player-ID", "1"))
                .andExpect(content().string("legacy"))
                .andExpect(model().attributeDoesNotExist("previewElo", "previewEloByPlayer", "previewEloCategories"))
                .andExpect(header().string("Cache-Control", "private, no-store"));
        verify(legacy).getRankingCompleto();
    }

    @Test
    void anonymousEmptyAndDisabledPilotUseLegacyPage() throws Exception {
        web(true, Set.of(1L)).perform(get("/ranking")).andExpect(content().string("legacy"));
        web(true, Set.of()).perform(get("/ranking").principal(EloPilotAccessTest.player(1)))
                .andExpect(content().string("legacy"));
        web(false, Set.of(1L)).perform(get("/ranking").principal(EloPilotAccessTest.player(1)))
                .andExpect(content().string("legacy"));
    }

    @Test
    void ordinaryProfileRequiresExplicitEnableAndPreviewDoesNotLoadFileAdapter() throws Exception {
        var runner = new ApplicationContextRunner().withUserConfiguration(EloPilotAccess.class, PilotEloRanking.class, PilotRatingConfiguration.class, AuthenticatedPlayerIdentityAdapter.class)
                .withBean(ObjectMapper.class, () -> mapper);
        runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PilotEloRanking.class));
        var path = writeBundle();
        runner.withPropertyValues("app.rating.pilot.enabled=true", "app.rating.pilot.player-ids=1",
                        "app.rating.pilot.snapshot=" + path)
                .run(context -> assertThat(context).hasNotFailed().hasSingleBean(PilotEloRanking.class));
        runner.withPropertyValues("app.rating.pilot.enabled=true", "spring.profiles.active=preview")
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(PilotEloRanking.class));
        runner.withPropertyValues("app.rating.pilot.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void refreshIsReadOnlyAfterAccessCheckAndEveryAuthorizedReadGetsCurrentResult() throws Exception {
        var refresh = mock(PilotEloRefresh.class);
        var properties = new EloPilotProperties(true, Set.of(1L), writeBundle());
        var advice = new PilotEloRanking(mapper, properties, new EloPilotAccess(properties, new AuthenticatedPlayerIdentityAdapter()), Optional.of(refresh));
        advice.ranking(new ExtendedModelMap(), EloPilotAccessTest.player(2), new MockHttpServletResponse(), new org.springframework.mock.web.MockHttpServletRequest());
        advice.ranking(new ExtendedModelMap(), null, new MockHttpServletResponse(), new org.springframework.mock.web.MockHttpServletRequest());
        verify(refresh, org.mockito.Mockito.never()).calculate();
        var next = new EloStandings.Snapshot(bundle().snapshot().asOf().plusDays(1), List.of(row(2), row(1)));
        when(refresh.calculate()).thenReturn(bundle().snapshot(), next);
        var model = new ExtendedModelMap();
        advice.ranking(model, EloPilotAccessTest.player(1), new MockHttpServletResponse(), new org.springframework.mock.web.MockHttpServletRequest());
        assertThat(model.get("previewElo")).isEqualTo(bundle().snapshot());
        advice.ranking(model, EloPilotAccessTest.player(8), new MockHttpServletResponse(), new org.springframework.mock.web.MockHttpServletRequest());
        assertThat(model.get("previewElo")).isEqualTo(next);
        verify(refresh, times(2)).calculate();
    }

    @Test
    void publicRankingCannotStartWithTheOldFormula() throws Exception {
        var properties = new EloPilotProperties(true, Set.of(1L), writeBundle());
        var advice = new PilotEloRanking(mapper, properties, new EloPilotAccess(properties, new AuthenticatedPlayerIdentityAdapter()), Optional.empty());
        ReflectionTestUtils.setField(advice, "allPlayers", true);
        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(advice, "verifyPublicFormula")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void publicRankingIsVisibleToVisitorsButFeedbackRequiresAnAuthenticatedPlayer() throws Exception {
        var properties = new EloPilotProperties(true, Set.of(1L), writeBundle());
        var access = new EloPilotAccess(properties, new AuthenticatedPlayerIdentityAdapter());
        ReflectionTestUtils.setField(access, "allPlayers", true);
        var advice = new PilotEloRanking(mapper, properties, access, Optional.empty());
        ReflectionTestUtils.setField(advice, "allPlayers", true);
        var request = new org.springframework.mock.web.MockHttpServletRequest("GET", "/ranking");
        var model = new ExtendedModelMap();
        advice.ranking(model, null, new MockHttpServletResponse(), request);
        assertThat(model.get("previewElo")).isNotNull();
        assertThat(model.get("eloFeedbackAllowed")).isEqualTo(false);
        var playerModel = new ExtendedModelMap();
        advice.ranking(playerModel, EloPilotAccessTest.player(2), new MockHttpServletResponse(), request);
        assertThat(playerModel.get("previewElo")).isNotNull();
        assertThat(playerModel.get("eloFeedbackAllowed")).isEqualTo(true);
    }

    @Test
    void refusesDuplicateRowsAndInvalidAliasTargets() {
        assertThatThrownBy(() -> new EloPilotSnapshot(new EloStandings.Snapshot(
                LocalDate.now(), List.of(row(1), row(1))), 40, Map.of()))
                .isInstanceOf(IllegalArgumentException.class);
        for (var aliases : List.of(Map.of(1L, 1L), Map.of(8L, 9L), Map.of(8L, 9L, 9L, 1L))) {
            assertThatThrownBy(() -> new EloPilotSnapshot(bundle().snapshot(), 40, aliases))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
