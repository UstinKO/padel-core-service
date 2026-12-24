package com.padle.core.padelcoreservice.telegram;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.filter.ThresholdFilter;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore;
import com.padle.core.application.telegram.PlayerTelegramPolling;
import com.padle.core.integrations.telegram.PlayerTelegramPollAlerts;
import com.padle.core.integrations.telegram.PlayerTelegramPollJob;
import com.padle.core.integrations.telegram.TelegramAlertQueue;
import com.padle.core.integrations.telegram.TelegramLogAppender;
import com.padle.core.integrations.telegram.TelegramReminderScheduler;
import com.padle.core.integrations.telegram.TelegramService;
import java.net.SocketTimeoutException;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PlayerTelegramPollIncidentTest {
    private static final String PRIVATE = "https://api.telegram.org/botfixture-secret/getUpdates";
    private final Logger logger = (Logger) LoggerFactory.getLogger(PlayerTelegramPollJob.class);
    private final Logger alertLogger = (Logger) LoggerFactory.getLogger(PlayerTelegramPollAlerts.class);
    private final ListAppender<ILoggingEvent> journal = new ListAppender<>();
    private Level originalLevel;

    @Mock private PlayerTelegramApi api;
    @Mock private PlayerTelegramDeliveryStore store;
    @Mock private PlayerTelegramPolling.UpdateHandler handler;
    @Mock private TelegramService telegram;
    private PlayerTelegramPolling poller;
    @InjectMocks private TelegramReminderScheduler scheduler;

    @BeforeEach
    void captureJournal() {
        poller = new PlayerTelegramPollJob(api, store, handler, new PlayerTelegramPollAlerts());
        originalLevel = logger.getLevel();
        logger.setLevel(Level.INFO);
        journal.start();
        logger.addAppender(journal);
        alertLogger.addAppender(journal);
        when(api.available()).thenReturn(true);
        when(store.acquirePoll(any())).thenReturn(true);
    }

    @AfterEach
    void restoreLogger() {
        logger.detachAppender(journal);
        alertLogger.detachAppender(journal);
        logger.setLevel(originalLevel);
        journal.stop();
        assertThat(journal.list).allSatisfy(entry -> {
            assertThat(entry.getFormattedMessage()).doesNotContain("fixture-secret", "api.telegram.org", "private-body");
            assertThat(entry.getThrowableProxy()).isNull();
        });
    }

    @Test
    void temporaryFailuresAndRecoveryReachTheIncidentChannelOnceInOrder() {
        var timeout = new ResourceAccessException(PRIVATE, new SocketTimeoutException(PRIVATE));
        var limited = new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS, PRIVATE);
        var unavailable = new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE, "private-body");
        when(api.updates(0)).thenThrow(limited).thenReturn(List.of())
                .thenThrow(timeout, unavailable, timeout, limited).thenReturn(List.of(), List.of());
        // Отдельный контекст аппендера сохраняет очередь, зарегистрированную Spring в рабочем контексте.
        var context = new LoggerContext();
        context.putObject("TELEGRAM_QUEUE", TelegramAlertQueue.QUEUE);
        var appender = new TelegramLogAppender();
        appender.setContext(context);
        var threshold = new ThresholdFilter();
        threshold.setLevel("WARN");
        threshold.start();
        appender.addFilter(threshold);
        appender.start();
        alertLogger.addAppender(appender);
        try {
            for (int attempt = 0; attempt < 8; attempt++) {
                poller.poll();
            }
            scheduler.flushErrorAlerts();
            var sent = ArgumentCaptor.forClass(String.class);
            verify(telegram, times(2)).sendMessage(sent.capture());
            assertThat(sent.getAllValues().get(0)).contains("PLAYER_TELEGRAM_POLL_FAILED", "таймаут", "подряд: 3");
            assertThat(sent.getAllValues().get(1)).startsWith("🟢").contains("PLAYER_TELEGRAM_POLL_RECOVERED", "подряд: 4")
                    .doesNotContain("Errores");
            assertThat(journal.list).extracting(ILoggingEvent::getFormattedMessage)
                    .satisfiesExactly(
                            first -> assertThat(first).contains("HTTP 429"),
                            second -> assertThat(second).contains("таймаут", "подряд 1"),
                            third -> assertThat(third).contains("HTTP 503", "подряд 2"),
                            opened -> assertThat(opened).contains("POLL_FAILED", "таймаут"),
                            repeated -> assertThat(repeated).contains("HTTP 429", "подряд 4"),
                            recovered -> assertThat(recovered).contains("POLL_RECOVERED"));
            verify(store, times(8)).release(any());
            verify(store, never()).advance(any(), anyLong());
        } finally {
            alertLogger.detachAppender(appender);
            appender.stop();
            context.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 403, 409})
    void immediateStatusOpensANewEpisodeOnlyAfterAnActualSuccessfulRead(int code) {
        var failure = new HttpClientErrorException(HttpStatus.valueOf(code), PRIVATE);
        when(api.available()).thenReturn(true, false, true);
        when(store.acquirePoll(any())).thenReturn(true, false, true);
        when(api.updates(0)).thenThrow(failure, failure).thenReturn(List.of()).thenThrow(failure);
        for (int attempt = 0; attempt < 6; attempt++) {
            poller.poll();
        }
        assertThat(journal.list).filteredOn(e -> e.getLevel() == Level.WARN)
                .extracting(ILoggingEvent::getFormattedMessage)
                .satisfiesExactly(
                        first -> assertThat(first).contains("POLL_FAILED", "HTTP " + code, "подряд: 1"),
                        recovery -> assertThat(recovery).contains("POLL_RECOVERED", "подряд: 2"),
                        next -> assertThat(next).contains("POLL_FAILED", "подряд: 1"));
        verify(store, times(4)).release(any());
    }

    @Test
    void failureHandlingAnUpdateIsSeparateFromReadingIt() {
        var update = new PlayerTelegramApi.Update(15, null, null);
        when(api.updates(0)).thenReturn(List.of(update));
        when(store.advance(any(), eq(0L))).thenReturn(true);
        doThrow(new RestClientException(PRIVATE)).when(handler).handle(update);
        poller.poll();
        assertThat(journal.list).singleElement().satisfies(entry -> assertThat(entry.getFormattedMessage())
                .contains("обработки полученного обновления").doesNotContain("POLL_FAILED", "POLL_RECOVERED"));
        verify(store, never()).advance(any(), eq(16L));
        verify(store).release(any());
    }
}
