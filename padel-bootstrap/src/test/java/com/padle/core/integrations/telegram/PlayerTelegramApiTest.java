package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PlayerTelegramApiTest {
    private MockRestServiceServer server;
    private HttpPlayerTelegramApi api;
    @BeforeEach void setup() {
        var rest = new RestTemplate();
        server = MockRestServiceServer.bindTo(rest).build();
        api = new HttpPlayerTelegramApi(true, "fixture-token", rest);
    }
    @Test void playerBotRequiresItsOwnTokenAndAnExplicitFeatureFlag() {
        assertThat(new HttpPlayerTelegramApi(true, "", new RestTemplate()).available()).isFalse();
        assertThat(new HttpPlayerTelegramApi(false, "fixture-token", new RestTemplate()).available()).isFalse();
        assertThat(api.available()).isTrue();
    }
    @Test void sendsPersonalDocumentOnlyToPrivateChatThroughMock() {
        assertThat(api.sendPng(-5, "Prueba", new byte[]{1}).state()).isEqualTo("FAILED");
        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendDocument"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("1-Padel.png")))
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":123}}", MediaType.APPLICATION_JSON));
        assertThat(api.sendPng(555, "Prueba", new byte[]{1, 2, 3}).messageId()).isEqualTo(123L);
        server.verify();
    }
    @Test void successfulResponseCarriesActualMessageId() {
        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendMessage"))
                .andExpect(jsonPath("$.chat_id").value(123))
                .andExpect(jsonPath("$.entities").doesNotExist())
                .andExpect(jsonPath("$.parse_mode").doesNotExist())
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":456}}", MediaType.APPLICATION_JSON));
        var result = api.send(123, "Fixture", List.of());
        assertThat(result.state()).isEqualTo("SENT");
        assertThat(result.messageId()).isEqualTo(456L);
        server.verify();
    }

    @Test void usesTheSameTopicForPlainFallbackOnlyAfterAnExplicitRichMessageRejection() {
        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendRichMessage"))
                .andExpect(jsonPath("$.message_thread_id").value(33))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST));
        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendMessage"))
                .andExpect(jsonPath("$.message_thread_id").value(33))
                .andExpect(jsonPath("$.text").value("Fixture"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":456}}", MediaType.APPLICATION_JSON));
        assertThat(api.sendRich(-123, 33, "Fixture", "<table></table>", List.of()).state()).isEqualTo("SENT");
        server.verify();
        server.reset();

        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendRichMessage"))
                .andRespond(request -> { throw new ResourceAccessException("fixture timeout"); });
        assertThat(api.sendRich(-123, 33, "Fixture", "<table></table>", List.of()).state()).isEqualTo("UNKNOWN");
        server.verify();
    }
    @Test void boldEntitiesPreserveEmojiOffsetsAndLiteralSpecialCharacters() {
        String prefix = "🎾 <b>Club & _name_</b>\n\n";
        String title = "🔥 РАННЕЕ БРОНИРОВАНИЕ";
        String until = "⏳ До 1 января, 13:00 включительно";
        String text = prefix + title + "\n\n" + until;
        var buttons = List.of(List.of(PlayerTelegramApi.Button.action("3 часа", "b:p:1:3")));
        var entities = List.of(new PlayerTelegramApi.Entity("bold", prefix.length(), title.length()),
                new PlayerTelegramApi.Entity("bold", prefix.length() + title.length() + 2, until.length()));
        server.expect(requestTo("https://api.telegram.org/botfixture-token/sendMessage"))
                .andExpect(jsonPath("$.text").value(text))
                .andExpect(jsonPath("$.parse_mode").doesNotExist())
                .andExpect(jsonPath("$.entities.length()").value(2L))
                .andExpect(jsonPath("$.entities[0].type").value("bold"))
                .andExpect(jsonPath("$.entities[0].offset").value(prefix.length()))
                .andExpect(jsonPath("$.entities[0].length").value(title.length()))
                .andExpect(jsonPath("$.entities[1].offset").value(prefix.length() + title.length() + 2))
                .andExpect(jsonPath("$.entities[1].length").value(until.length()))
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][0].callback_data").value("b:p:1:3"))
                .andRespond(withSuccess("{\"ok\":true,\"result\":{\"message_id\":456}}", MediaType.APPLICATION_JSON));
        assertThat(api.send(123, text, buttons, entities).state()).isEqualTo("SENT");
        server.verify();
    }

    @Test void rejectedAndUncertainRequestsAreNeverReportedAsSent() {
        server.expect(anything()).andRespond(withStatus(HttpStatus.FORBIDDEN));
        assertThat(api.send(123, "Fixture", List.of()).state()).isEqualTo("BLOCKED");
        server.verify(); server.reset();
        server.expect(anything()).andRespond(request -> { throw new ResourceAccessException("fixture timeout"); });
        assertThat(api.send(123, "Fixture", List.of()).state()).isEqualTo("UNKNOWN");
        server.verify();
    }
    @Test void incompleteSuccessfulResponsesAreUncertainAndOnlyExplicitRejectionsAreRetryable() {
        for (String body : List.of("{\"ok\":true}","{\"ok\":true,\"result\":{}}","{\"ok\":false}","{\"ok\":false,\"error_code\":503}")) {
            server.expect(anything()).andRespond(withSuccess(body,MediaType.APPLICATION_JSON));
            assertThat(api.send(123,"Fixture",List.of()).state()).isEqualTo("UNKNOWN");
            server.verify();server.reset();
        }
        server.expect(anything()).andRespond(withSuccess("{\"ok\":false,\"error_code\":400}",MediaType.APPLICATION_JSON));
        assertThat(api.send(123,"Fixture",List.of()).state()).isEqualTo("FAILED");
        server.verify();
    }
    @Test void readsUpdatesWithTheirStableNumericIdentity() {
        server.expect(requestTo("https://api.telegram.org/botfixture-token/getUpdates?offset=12&limit=20&timeout=0"))
                .andRespond(withSuccess("""
                        {"ok":true,"result":[{"update_id":15,"message":{"message_id":8,
                         "from":{"id":123},"chat":{"id":123,"type":"private"},"text":"/start"}}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(api.updates(12)).singleElement().satisfies(update -> {
            assertThat(update.updateId()).isEqualTo(15);
            assertThat(update.message().from().id()).isEqualTo(123);
        });
    }

    @Test void preservesPrivateCallbackAndAttachmentMetadata() {
        server.expect(anything()).andRespond(withSuccess("""
                {"ok":true,"result":[{"update_id":16,"callback_query":{"id":"fixture",
                 "from":{"id":123,"language_code":"ru"},"data":"fixture-action","message":{
                 "message_id":8,"chat":{"id":123,"type":"private"},
                 "photo":[{"file_id":"photo","width":10,"height":11,"file_size":42}],
                 "document":{"file_id":"pdf","mime_type":"application/pdf","file_size":20}}}}]}
                """, MediaType.APPLICATION_JSON));
        assertThat(api.updates(16)).singleElement().satisfies(update -> {
            assertThat(update.callback().from()).isEqualTo(new PlayerTelegramApi.User(123, "ru"));
            assertThat(update.callback().message().chat()).isEqualTo(new PlayerTelegramApi.Chat(123, "private"));
            assertThat(update.callback().message().photo())
                    .containsExactly(new PlayerTelegramApi.Photo("photo", 10, 11, 42L));
            assertThat(update.callback().message().document())
                    .isEqualTo(new PlayerTelegramApi.Document("pdf", "application/pdf", 20L));
        });
        server.verify();
    }

    @Test void rejectedPollingResponsePreservesOnlyItsSafeCode() {
        server.expect(anything()).andRespond(withSuccess("""
                {"ok":false,"error_code":409,"description":"private-body"}
                """, MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> api.updates(0)).isInstanceOfSatisfying(PollFailure.class, failure -> {
            assertThat(failure.immediate()).isTrue();
            assertThat(failure.getMessage()).isEqualTo("Telegram 409");
            assertThat(failure.getCause()).isNull();
        });
    }

    @Test void editsTheOriginalMessageWithOnlyWebsiteLinks() {
        server.expect(requestTo("https://api.telegram.org/botfixture-token/editMessageReplyMarkup"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(jsonPath("$.chat_id").value(123))
                .andExpect(jsonPath("$.message_id").value(8))
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][1].url").value("https://padel.example/players/dashboard"))
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][2]").doesNotExist())
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][0].url").value("https://padel.example/torneo/10"))
                .andExpect(jsonPath("$.reply_markup.inline_keyboard[0][0].callback_data").doesNotExist())
                .andRespond(withSuccess("{\"ok\":true,\"result\":true}", MediaType.APPLICATION_JSON));
        api.editKeyboard(123, 8, List.of(List.of(
                PlayerTelegramApi.Button.link("View", "https://padel.example/torneo/10"),
                PlayerTelegramApi.Button.link("Cannot attend", "https://padel.example/players/dashboard"))));
        server.verify();
    }

    @Test void keyboardNetworkFailureOrUnchangedMarkupDoNotUndoConfirmation() {
        server.expect(anything()).andRespond(request -> { throw new ResourceAccessException("fixture timeout"); });
        assertThatCode(() -> api.editKeyboard(123, 8, List.of())).doesNotThrowAnyException();
        server.verify(); server.reset();
        server.expect(anything()).andRespond(withStatus(HttpStatus.BAD_REQUEST));
        assertThatCode(() -> api.editKeyboard(123, 8, List.of())).doesNotThrowAnyException();
        server.verify();
    }
}
