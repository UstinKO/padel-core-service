package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.AccountOperationRejected;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.Result;
import com.padle.core.application.telegram.PlayerTelegramApi.Update;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.PlayerTelegramOnboarding;
import com.padle.core.application.telegram.PlayerTelegramOnboardingStore;
import com.padle.core.application.telegram.TelegramMenuSession;
import com.padle.core.application.telegram.TelegramPlayer;
import com.padle.core.application.telegram.TelegramPlayerAdapter;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.web.telegram.TelegramOnboardingSession;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import static com.padle.core.padelcoreservice.support.PlayerFixtures.playerUser;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"app.scheduling.enabled=false","telegram.enabled=false",
        "telegram.players.onboarding-enabled=true"})
@AutoConfigureMockMvc
@Transactional
class PlayerTelegramOnboardingIntegrationTest {
    @MockitoBean PlayerTelegramApi api;
    @MockitoBean PlayerTelegramProperties properties;
    @Autowired PlayerTelegramOnboarding onboarding;
    @Autowired PlayerTelegramOnboardingStore pending;
    @Autowired PlayerTelegramBotActions poller;
    @Autowired PlayerTelegramAccess telegramAccess;
    @Autowired PlayerTelegramConnections connections;
    @Autowired PlayerRepository players;
    @Autowired PlayerProfiles profiles;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired PlatformTransactionManager transactions;
    private final List<SentTelegramMessage> sent=new ArrayList<>();
    private final List<String> deliveryKeys=new ArrayList<>();

    @BeforeEach void setup() {
        when(properties.enabled()).thenReturn(true);
        when(properties.pilotEnabled()).thenReturn(false);
        when(properties.botUsername()).thenReturn("OnePadelQaBot");
        when(api.available()).thenReturn(true);
        when(api.send(anyLong(),anyString(),anyList())).thenAnswer(call -> {
            sent.add(new SentTelegramMessage(call.getArgument(0),call.getArgument(1),call.getArgument(2)));
            return new Result("SENT",(long)sent.size());
        });
    }

    @AfterEach void removeOnlyOwnCommittedDeliveryMarks() {
        sent.stream().flatMap(s -> s.buttons().stream()).flatMap(List::stream)
                .map(Button::callbackData).filter(data -> data!=null && data.startsWith("l:"))
                .forEach(data -> {
                    deliveryKeys.add("onboarding:"+data.substring(2));
                    deliveryKeys.add("onboarding-complete:"+data.substring(2));
                });
        var cleanup=new TransactionTemplate(transactions);
        cleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        cleanup.executeWithoutResult(status -> deliveryKeys.forEach(key ->
                jdbc.update("DELETE FROM player_telegram_deliveries WHERE dedupe_key=?",key)));
    }

    @Test void siteJoinUsesLoginThenOnePersonalStartWithoutAnotherConfirmation() throws Exception {
        var player=player();
        mvc.perform(get("/telegram/join")).andExpect(status().isFound())
                .andExpect(redirectedUrl("/login?destination=%2Ftelegram%2Fjoin"))
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("Referrer-Policy","same-origin"));
        mvc.perform(get("/telegram/join").with(playerUser(player)))
                .andExpect(status().isOk()).andExpect(model().attribute("join",
                        new com.padle.core.web.telegram.TelegramJoinController.Join("READY",player.getNombreCompleto())));
        assertThat(tokenCount(player)).isZero();
        assertThat(connections.preference(player.getId())).isEqualTo(Preference.UNSPECIFIED);
        mvc.perform(post("/telegram/join").with(playerUser(player)))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/error/403"));
        assertThat(tokenCount(player)).isZero();
        String location=mvc.perform(post("/telegram/join").with(playerUser(player)).with(csrf()).locale(Locale.ENGLISH))
                .andExpect(status().isSeeOther()).andReturn().getResponse().getHeader("Location");
        assertThat(location).matches("https://t.me/OnePadelQaBot\\?start=[A-Za-z0-9_-]{32}");
        String token=location.substring(location.indexOf("start=")+6);
        assertThat(tokenCount(player)).isEqualTo(1);
        assertThat(connections.connection(player.getId())).isEmpty();
        assertThat(sent).isEmpty();
        poller.handle(new Update(uniqueUpdate(),new Message(1,new User(75101),new Chat(75101,"private"),"/start "+token),null));
        assertThat(connections.byUser(75101)).map(Connection::playerId).contains(player.getId());
        assertThat(tokenCount(player)).isZero();
        assertThat(sent).hasSize(1);
        mvc.perform(get("/telegram/join").with(playerUser(player))).andExpect(status().isOk())
                .andExpect(model().attribute("join",new com.padle.core.web.telegram.TelegramJoinController.Join("CONNECTED",player.getNombreCompleto())));
        var linkedAt=jdbc.queryForObject("SELECT linked_at FROM player_telegram_connections WHERE player_id=?",Object.class,player.getId());
        mvc.perform(post("/telegram/join").with(playerUser(player)).with(csrf()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl("/telegram/join"));
        poller.handle(new Update(uniqueUpdate(),new Message(2,new User(75102),new Chat(75102,"private"),"/start "+token),null));
        assertThat(connections.byUser(75101)).map(Connection::playerId).contains(player.getId());
        assertThat(connections.byUser(75102)).isEmpty();
        assertThat(jdbc.queryForObject("SELECT linked_at FROM player_telegram_connections WHERE player_id=?",Object.class,player.getId())).isEqualTo(linkedAt);
        assertThat(tokenCount(player)).isZero();
    }

    @Test void siteJoinGuardsAvailabilityRolesAndKeepsLoginDestination() throws Exception {
        var player=player();
        when(properties.pilotEnabled()).thenReturn(true);
        mvc.perform(get("/telegram/join")).andExpect(status().isOk());
        mvc.perform(post("/telegram/join").with(playerUser(player)).with(csrf()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl("/telegram/join"));
        assertThat(tokenCount(player)).isZero();
        when(properties.pilotEnabled()).thenReturn(false);
        mvc.perform(post("/telegram/join").with(user("organizer").roles("ORGANIZER")).with(csrf()))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/error/403"));
        mvc.perform(get("/telegram/join").with(user("organizer").roles("ORGANIZER")))
                .andExpect(status().isOk()).andExpect(model().attribute("join",
                        new com.padle.core.web.telegram.TelegramJoinController.Join("ACCOUNT_REQUIRED","")));
        player.setActivo(false);
        players.saveAndFlush(player);
        mvc.perform(post("/telegram/join").with(playerUser(player)).with(csrf()))
                .andExpect(status().isSeeOther()).andExpect(redirectedUrl("/telegram/join"))
                .andExpect(flash().attribute("joinFailed",true));
        assertThat(tokenCount(player)).isZero();
        mvc.perform(post("/login").with(csrf()).param("username","missing-"+UUID.randomUUID()+"@example.test")
                .param("password","fixture").param("destination","/telegram/join"))
                .andExpect(status().isFound()).andExpect(redirectedUrl("/login?error=true&destination=%2Ftelegram%2Fjoin"));
    }

    @Test void siteInvitationIsSeparateAndRestrictedToAdministrators() throws Exception {
        assertThat(onboarding.siteInvitation().url()).endsWith("/telegram/join").doesNotContain("?","#");
        mvc.perform(get("/api/admin/telegram/site-invitation").with(user("admin").roles("SUPER_ADMIN")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.url").value(onboarding.siteInvitation().url()));
        mvc.perform(get("/api/admin/telegram/site-invitation").with(playerUser(player())))
                .andExpect(status().isForbidden());
        assertThat(onboarding.invitation().url()).isEqualTo("https://t.me/OnePadelQaBot?start=connect");
        when(properties.enabled()).thenReturn(false);
        assertThat(onboarding.siteInvitation()).isEqualTo(new PlayerTelegramOnboarding.Invitation(false,""));
    }

    private long tokenCount(PlayerPadel player) {
        return jdbc.queryForObject("SELECT count(*) FROM player_telegram_tokens WHERE player_id=?",Long.class,player.getId());
    }

    @Test void twoPlayersConnectOnlyAfterTheirOwnTelegramConfirmation() {
        var first=player(); var second=player();
        String one=start(74101); String two=start(74102);
        assertThat(one).isNotEqualTo(two).matches("[A-Za-z0-9_-]{32}");
        assertThat(onboarding.review(one,telegramPlayer(first)).state()).isEqualTo("READY");
        assertThat(connections.preference(first.getId())).isEqualTo(Preference.UNSPECIFIED);
        assertThat(onboarding.stage(one,telegramPlayer(first),Locale.forLanguageTag("ru")).state()).isEqualTo("PENDING");
        assertThat(connections.connection(first.getId())).isEmpty();
        UUID id=requestId(one);
        assertThat(onboarding.complete(id,74102)).isEmpty();
        assertThat(onboarding.complete(id,74101)).contains(first.getId());
        var linkedAt=jdbc.queryForObject("SELECT linked_at FROM player_telegram_connections WHERE player_id=?",Object.class,first.getId());
        assertThat(onboarding.complete(id,74101)).contains(first.getId());
        assertThat(jdbc.queryForObject("SELECT linked_at FROM player_telegram_connections WHERE player_id=?",Object.class,first.getId())).isEqualTo(linkedAt);
        onboarding.stage(two,telegramPlayer(second),Locale.ENGLISH);
        assertThat(onboarding.complete(requestId(two),74102)).contains(second.getId());
        assertThat(connections.preference(first.getId())).isEqualTo(Preference.TELEGRAM);
        assertThat(onboarding.review(one,telegramPlayer(first)).state()).isEqualTo("CONNECTED");
        assertThat(jdbc.queryForObject("SELECT preferred_locale FROM player_padel_db WHERE id=?",String.class,first.getId())).isEqualTo("ru");
    }

    @Test void forwardedLinkCannotChangeCandidateOrConnectWithoutOriginalTelegram() throws Exception {
        var first=player(); var second=player();
        String token=start(74201);
        String json="{\"token\":\""+token+"\",\"playerId\":"+second.getId()+"}";
        mvc.perform(post("/api/players/me/telegram/onboarding").with(playerUser(first))
                .param("request",requestId(token).toString()).sessionAttr(TelegramOnboardingSession.KEY,Map.of(requestId(token).toString(),token)).contentType("application/json").content(json)).andExpect(status().isForbidden());
        mvc.perform(post("/api/players/me/telegram/onboarding").with(playerUser(first)).with(csrf())
                .param("request",requestId(token).toString()).sessionAttr(TelegramOnboardingSession.KEY,Map.of(requestId(token).toString(),token)).contentType("application/json").content(json)).andExpect(status().isOk())
                .andExpect(jsonPath("$.playerName").value(first.getNombreCompleto()))
                .andExpect(jsonPath("$.state").value("PENDING"))
                .andExpect(header().string("Cache-Control","no-store"));
        assertThatThrownBy(() -> onboarding.stage(token,telegramPlayer(second),Locale.ENGLISH)).isInstanceOf(AccountOperationRejected.class);
        assertThat(onboarding.complete(requestId(token),74202)).isEmpty();
        assertThat(connections.connection(first.getId())).isEmpty();
        assertThat(connections.connection(second.getId())).isEmpty();
        assertThat(sent.get(sent.size()-1).chatId()).isEqualTo(74201);
    }

    @Test void expiryStopAndWhatsappRevokeOutstandingConfirmation() {
        var player=player();
        String expired=start(74301);
        onboarding.stage(expired,telegramPlayer(player),Locale.ENGLISH);
        UUID expiredId=requestId(expired);
        jdbc.update("UPDATE player_telegram_onboarding SET expires_at=CURRENT_TIMESTAMP-INTERVAL '1 second' WHERE id=?",expiredId);
        assertThatThrownBy(() -> onboarding.review(expired,telegramPlayer(player))).isInstanceOf(AccountOperationRejected.class);
        assertThat(onboarding.complete(expiredId,74301)).isEmpty();
        String stopped=start(74302);
        onboarding.stage(stopped,telegramPlayer(player),Locale.ENGLISH);
        UUID stoppedId=requestId(stopped);
        poller.handle(new Update(uniqueUpdate(),new Message(1,new User(74302),new Chat(74302,"private"),"/stop"),null));
        assertThat(onboarding.complete(stoppedId,74302)).isEmpty();
        String whatsapp=start(74303);
        onboarding.stage(whatsapp,telegramPlayer(player),Locale.ENGLISH);
        UUID whatsappId=requestId(whatsapp);
        connections.preference(player.getId(),Preference.WHATSAPP);
        assertThat(onboarding.complete(whatsappId,74303)).isEmpty();
        assertThat(connections.preference(player.getId())).isEqualTo(Preference.WHATSAPP);
    }

    @Test void existingConnectionsAreNeverOverwrittenAndOrdinaryLinksStillWork() {
        var first=player(); var second=player();
        connections.token(first.getId(),"legacy-hash",java.time.OffsetDateTime.now().plusMinutes(10),"es");
        assertThat(connections.bind("legacy-hash",74401,74401, telegramAccess::allowsPlayer)).contains(first.getId());
        String other=start(74402);
        assertThatThrownBy(() -> onboarding.stage(other,telegramPlayer(first),Locale.ENGLISH)).isInstanceOf(AccountOperationRejected.class);
        String token=start(74403);
        onboarding.stage(token,telegramPlayer(second),Locale.ENGLISH);
        connections.token(second.getId(),"another-legacy",java.time.OffsetDateTime.now().plusMinutes(10),"es");
        assertThat(connections.bind("another-legacy",74404,74404, telegramAccess::allowsPlayer)).contains(second.getId());
        assertThat(pending.review(TelegramMenuSession.hash(token))).isEmpty();
        assertThat(connections.byUser(74401)).map(Connection::playerId).contains(first.getId());
    }

    @Test void disabledPilotInactiveGuestAndGroupCannotConnect() {
        var player=player();
        String token=start(74501);
        onboarding.stage(token,telegramPlayer(player),Locale.ENGLISH);
        UUID id=requestId(token);
        when(properties.pilotEnabled()).thenReturn(true);
        assertThat(onboarding.invitation().available()).isFalse();
        assertThat(onboarding.complete(id,74501)).isEmpty();
        when(properties.pilotEnabled()).thenReturn(false);
        when(api.available()).thenReturn(false);
        assertThatThrownBy(() -> onboarding.review(token,telegramPlayer(player))).isInstanceOf(AccountOperationRejected.class);
        when(api.available()).thenReturn(true);
        jdbc.update("UPDATE player_padel_db SET activo=false WHERE id=?",player.getId());
        assertThatThrownBy(() -> onboarding.complete(id,74501)).isInstanceOf(AccountOperationRejected.class);
        var guest=players.saveAndFlush(PlayerPadel.builder().nombre("Guest").apellido("QA").email(UUID.randomUUID()+"@1padel.guest")
                .passwordHash("fixture").nivelJugador(Nivel.C7).preferredLocale("es").activo(true).emailConfirmado(true).build());
        assertThatThrownBy(() -> onboarding.stage(start(74502),telegramPlayer(guest),Locale.ENGLISH)).isInstanceOf(AccountOperationRejected.class);
        int before=sent.size();
        poller.handle(new Update(uniqueUpdate(),new Message(1,new User(74503),new Chat(-74503,"group"),"/start"),null));
        assertThat(sent).hasSize(before);
    }

    @Test void repeatedStartUpdateAndStageDoNotSendAgain() {
        var player=player();
        long update=uniqueUpdate();
        onboarding.start(update,new User(74601,"ru"));
        String token=lastToken();
        onboarding.start(update,new User(74601,"ru"));
        assertThat(onboarding.review(token,telegramPlayer(player)).state()).isEqualTo("READY");
        assertThat(sent).hasSize(1);
        onboarding.stage(token,telegramPlayer(player),Locale.ENGLISH);
        onboarding.stage(token,telegramPlayer(player),Locale.ENGLISH);
        assertThat(sent).hasSize(2);
        assertThat(onboarding.invitation().url()).isEqualTo("https://t.me/OnePadelQaBot?start=connect");
    }

    @Test void secretTravelsInFragmentThenSessionAndLoginDestinationIsClean() throws Exception {
        var player=player();
        String token=start(74701);
        assertThat(sent.get(0).buttons().get(0).get(0).url()).contains("/telegram/connect#token=").doesNotContain("?token=");
        mvc.perform(post("/telegram/connect/context").contentType("application/json")
                .content("{\"token\":\""+token+"\"}")).andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/error/403"));
        var context=mvc.perform(post("/telegram/connect/context").with(csrf()).contentType("application/json")
                .content("{\"token\":\""+token+"\"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.next").value(TelegramOnboardingSession.destination(requestId(token))))
                .andExpect(header().string("Cache-Control","no-store, no-transform")).andReturn();
        var session=(MockHttpSession)context.getRequest().getSession(false);
        mvc.perform(get("/telegram/connect").param("request",requestId(token).toString()).session(session)).andExpect(status().is3xxRedirection())
                .andExpect(header().string("Cache-Control","no-store, no-transform"))
                .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("script-src 'self'")))
                .andExpect(redirectedUrl("/login?destination="+URLEncoder.encode(TelegramOnboardingSession.destination(requestId(token)),StandardCharsets.UTF_8)));
        mvc.perform(get("/telegram/connect").param("request",requestId(token).toString()).session(session).with(playerUser(player)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store, no-transform"))
                .andExpect(header().string("Referrer-Policy","no-referrer"))
                .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("connect-src 'self'")));
        mvc.perform(get("/api/players/me/telegram/onboarding").param("request",requestId(token).toString()).session(session).with(playerUser(player)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.state").value("READY"));
        assertThat(connections.connection(player.getId())).isEmpty();
        mvc.perform(post("/login").with(csrf()).param("username","missing-"+UUID.randomUUID()+"@example.test")
                .param("password","fixture").param("destination","/telegram/connect"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?error=true&destination=%2Ftelegram%2Fconnect"));
        mvc.perform(post("/api/players/me/telegram/onboarding").with(playerUser(player)).with(csrf()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("TELEGRAM_LINK_INVALID"));
    }

    @Test void entryAndUnavailablePagesDisallowTransformsAndThirdPartyScripts() throws Exception {
        for (String request : List.of("", UUID.randomUUID().toString())) {
            mvc.perform(get("/telegram/connect").param("request",request)).andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control","no-store, no-transform"))
                    .andExpect(header().string("Referrer-Policy","no-referrer"))
                    .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("script-src 'self'")));
        }
        when(properties.enabled()).thenReturn(false);
        mvc.perform(get("/telegram/connect")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store, no-transform"))
                .andExpect(header().string("Content-Security-Policy",org.hamcrest.Matchers.containsString("connect-src 'self'")));
    }

    @Test void callbackRequiresOriginalPrivateTelegramAndIsIdempotent() {
        var player=player();
        String token=start(74801);
        onboarding.stage(token,telegramPlayer(player),Locale.ENGLISH);
        UUID id=requestId(token);
        var foreign=new Callback("foreign",new User(74802),new Message(10,new User(74802),new Chat(74802,"private"),""),"l:"+id);
        poller.handle(new Update(uniqueUpdate(),null,foreign));
        assertThat(connections.connection(player.getId())).isEmpty();
        var own=new Callback("own",new User(74801),new Message(10,new User(74801),new Chat(74801,"private"),""),"l:"+id);
        poller.handle(new Update(uniqueUpdate(),null,own));
        int before=sent.size();
        poller.handle(new Update(uniqueUpdate(),null,own));
        assertThat(connections.byUser(74801)).map(Connection::playerId).contains(player.getId());
        assertThat(sent).hasSize(before);
        verify(api,atLeastOnce()).editKeyboard(74801,10,List.of());
    }

    @Test void requestsInTwoTabsStaySeparateWithinOneSession() throws Exception {
        var first=player(); var second=player();
        String one=start(75001); String two=start(75002);
        var session=new MockHttpSession();
        TelegramOnboardingSession.remember(session,requestId(one),one);
        TelegramOnboardingSession.remember(session,requestId(two),two);
        mvc.perform(post("/api/players/me/telegram/onboarding").param("request",requestId(one).toString())
                .session(session).with(playerUser(first)).with(csrf())).andExpect(status().isOk());
        assertThat(pending.review(TelegramMenuSession.hash(one)).orElseThrow().playerId()).isEqualTo(first.getId());
        assertThat(pending.review(TelegramMenuSession.hash(two)).orElseThrow().playerId()).isNull();
        mvc.perform(post("/api/players/me/telegram/onboarding").param("request",requestId(two).toString())
                .session(session).with(playerUser(second)).with(csrf())).andExpect(status().isOk());
        assertThat(onboarding.complete(requestId(one),75001)).contains(first.getId());
        assertThat(onboarding.complete(requestId(two),75002)).contains(second.getId());
    }

    @Test
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    void concurrentConfirmationsCannotBindTwoTelegramAccountsToOnePlayer() throws Exception {
        var player=player();
        var executor=Executors.newFixedThreadPool(2);
        try {
            String one=start(74901); String two=start(74902);
            onboarding.stage(one,telegramPlayer(player),Locale.ENGLISH);
            onboarding.stage(two,telegramPlayer(player),Locale.ENGLISH);
            UUID first=requestId(one); UUID second=requestId(two);
            var gate=new CountDownLatch(1);
            var a=executor.submit(() -> completeAfter(gate,first,74901));
            var b=executor.submit(() -> completeAfter(gate,second,74902));
            gate.countDown();
            assertThat(a.get(10,TimeUnit.SECONDS) ^ b.get(10,TimeUnit.SECONDS)).isTrue();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM player_telegram_connections WHERE player_id=?",Long.class,player.getId())).isEqualTo(1);
        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10,TimeUnit.SECONDS);
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                jdbc.update("DELETE FROM player_telegram_onboarding WHERE player_id=?",player.getId());
                connections.disconnect(player.getId());
                players.deleteById(player.getId());
            });
        }
    }

    private boolean completeAfter(CountDownLatch gate,UUID id,long userId) throws InterruptedException {
        gate.await();
        try { return onboarding.complete(id,userId).isPresent(); }
        catch (AccountOperationRejected exception) { return false; }
    }

    private String start(long userId) {
        onboarding.start(uniqueUpdate(),new User(userId,"ru"));
        return lastToken();
    }
    private String lastToken() {
        String url=sent.get(sent.size()-1).buttons().get(0).get(0).url();
        return url.substring(url.indexOf("token=")+6);
    }
    private UUID requestId(String token) { return pending.review(TelegramMenuSession.hash(token)).orElseThrow().id(); }
    private long uniqueUpdate() {
        long update=UUID.randomUUID().getMostSignificantBits() & Long.MAX_VALUE;
        deliveryKeys.add("reply:"+update);
        return update;
    }
    private TelegramPlayer telegramPlayer(PlayerPadel player) {
        return TelegramPlayerAdapter.from(profiles.findById(player.getId()).orElseThrow());
    }

    private PlayerPadel player() {
        return players.saveAndFlush(PlayerPadel.builder().nombre("QA").apellido("Onboarding").email(UUID.randomUUID()+"@gmail.com")
                .passwordHash("fixture").nivelJugador(Nivel.C7).preferredLocale("es").activo(true).emailConfirmado(true).build());
    }
}
