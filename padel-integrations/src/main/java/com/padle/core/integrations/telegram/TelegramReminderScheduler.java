package com.padle.core.integrations.telegram;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.telegram.LegacyTelegramReminders;
import com.padle.core.application.telegram.LegacyTelegramReminders.Event;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.util.HtmlUtils;

public class TelegramReminderScheduler {
    private static final Logger log = LoggerFactory.getLogger(TelegramReminderScheduler.class);

    private final TelegramService telegramService;
    private final PlayerTelegramDelivery.Access playerAccess;
    private final LegacyTelegramReminders reminders;
    private final InternalClubReadPort clubReads;

    private final IntSupplier blockedRequests;
    private final String baseUrl;

    // Защита от дублей: tournament_id → дата отправки напоминания
    private final Map<Long, LocalDate> sentReminders = new ConcurrentHashMap<>();

    // ─────────────────────────────────────────────────────────────
    // 1. НАПОМИНАНИЯ ЗА 3 ЧАСА — каждые 30 минут
    // ─────────────────────────────────────────────────────────────
    public TelegramReminderScheduler(TelegramService telegramService,
            PlayerTelegramDelivery.Access playerAccess,
            LegacyTelegramReminders reminders,
            InternalClubReadPort clubReads,
            IntSupplier blockedRequests,
            String baseUrl) {
        this.telegramService = telegramService;
        this.playerAccess = playerAccess;
        this.reminders = reminders;
        this.clubReads = clubReads;
        this.blockedRequests = blockedRequests;
        this.baseUrl = baseUrl;
    }

    public void sendTomorrowReminders() {
        // Очищаем устаревшие записи (вчерашние)
        sentReminders.entrySet().removeIf(e -> e.getValue().isBefore(LocalDate.now()));

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime windowStart = now.plusHours(2).plusMinutes(45);
        LocalDateTime windowEnd   = now.plusHours(3).plusMinutes(15);

        // HashSet: дедуплицирует если обе даты одинаковые (окно не пересекает полночь)
        Set<LocalDate> datesToCheck = new java.util.HashSet<>();
        datesToCheck.add(windowStart.toLocalDate());
        datesToCheck.add(windowEnd.toLocalDate());

        List<Event> candidates = reminders.activeOn(datesToCheck);

        List<Event> upcoming = candidates.stream()
                .filter(t -> {
                    LocalDateTime start = LocalDateTime.of(t.date(), t.time());
                    return !start.isBefore(windowStart) && start.isBefore(windowEnd);
                })
                .filter(t -> !sentReminders.containsKey(t.id()))
                .toList();

        if (upcoming.isEmpty()) return;

        log.info("Отправка Telegram-напоминаний за 3 часа: {} турниров", upcoming.size());

        for (Event tournament : upcoming) {
            try {
                sendReminderForTournament(tournament);
                sentReminders.put(tournament.id(), LocalDate.now());
            } catch (RuntimeException e) {
                log.error("Ошибка при отправке напоминания для турнира {}", tournament.id());
            }
        }
    }

    /** Вызывается из тестового контроллера — отправить напоминание для конкретного турнира. */
    public void sendReminderByTournamentId(Long tournamentId) {
        reminders.event(tournamentId).ifPresent(t -> {
            sendReminderForTournament(t);
            sentReminders.put(t.id(), LocalDate.now());
        });
    }

    private void sendReminderForTournament(Event tournament) {
        String clubName = clubReads.findById(tournament.clubId())
                .map(ClubDetails::name)
                .orElse("el club");
        String timeStr = tournament.time().format(DateTimeFormatter.ofPattern("HH:mm"));

        // Подтверждённые игроки с Telegram-юзернеймом
        var confirmed = reminders.recipients(tournament.id());

        String mentions = confirmed.stream()
                .map(LegacyTelegramReminders.Recipient::username)
                .filter(u -> u != null && !u.isBlank())
                .map(u -> u.startsWith("@") ? u : "@" + u)
                .collect(Collectors.joining(" "));

        StringBuilder text = new StringBuilder();
        text.append(String.format(
                "🎾 ¡Faltan 3 horas! Torneo <b>%s</b>\n" +
                "📍 %s  •  🕐 %s hs.\n" +
                "Les pedimos llegar 15 minutos antes.",
                HtmlUtils.htmlEscape(tournament.name()),
                HtmlUtils.htmlEscape(clubName),
                timeStr));

        if (!mentions.isBlank()) {
            text.append("\n\n👥 ").append(mentions);
        }

        String tournamentUrl = baseUrl + "/torneo/" + tournament.id();

        List<List<TelegramService.UrlButton>> keyboard = List.of(
                List.of(
                        new TelegramService.UrlButton("🎾 Ver el torneo", tournamentUrl),
                        new TelegramService.UrlButton("❌ Cancelar inscripción", tournamentUrl)
                )
        );

        // Личные DM каждому подтверждённому игроку у кого есть telegram_chat_id (написал /start боту)
        int dmSent = 0;
        for (var reg : confirmed) {
            Long playerChatId = reg.chatId();
            if (playerChatId != null && !playerAccess.allowsPlayer(reg.playerId())) {
                telegramService.sendDm(playerChatId, text.toString(), keyboard);
                dmSent++;
            }
        }
        log.info("Напоминание для турнира {}: {} из {} игроков получили DM",
                tournament.id(), dmSent, confirmed.size());
    }

    // ─────────────────────────────────────────────────────────────
    // 2. СБРОС ОШИБОК ИЗ ЛОГОВ — каждые 30 секунд
    // ─────────────────────────────────────────────────────────────
    public void flushErrorAlerts() {
        List<String> entries = new ArrayList<>();
        TelegramAlertQueue.QUEUE.drainTo(entries, 5);
        var errors = new ArrayList<String>();
        for (String entry : entries) {
            if (entry.startsWith(AlertSeverity.RECOVERY.emoji())) {
                sendErrorBatch(errors, 0);
                errors.clear();
                telegramService.sendMessage(entry);
            } else {
                errors.add(entry);
            }
        }
        sendErrorBatch(errors, TelegramAlertQueue.QUEUE.size());
    }

    private void sendErrorBatch(List<String> errors, int remaining) {
        if (errors.isEmpty()) return;
        int total = errors.size();
        StringBuilder msg = new StringBuilder();
        msg.append(String.format("🚨 <b>Errores de aplicación</b> (%d)\n━━━━━━━━━━━━━━━━\n", total));
        for (int i = 0; i < errors.size(); i++) {
            msg.append(i + 1).append(". ").append(errors.get(i)).append("\n");
        }

        // Если в очереди ещё остались ошибки — сигнализируем
        if (remaining > 0) {
            msg.append(String.format("\n<i>+%d errores más en cola</i>", remaining));
        }

        telegramService.sendMessage(msg.toString().trim());
    }

    // ─────────────────────────────────────────────────────────────
    // 3. ЕЖЕДНЕВНАЯ СВОДКА АТАК — в 23:55 (UTC-3 → 02:55 UTC)
    // ─────────────────────────────────────────────────────────────
    public void sendDailyAttackSummary() {
        int blocked = blockedRequests.getAsInt(); // сброс счётчика

        String icon = blocked == 0 ? "✅" : (blocked < 50 ? "⚠️" : "🔴");
        String msg = String.format(
                "%s <b>Resumen diario de seguridad</b>\n" +
                "━━━━━━━━━━━━━━━━\n" +
                "🛡 Solicitudes bloqueadas: <b>%d</b>\n" +
                "📅 %s",
                icon, blocked,
                LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
        );

        telegramService.sendMessage(msg);
        log.info("Telegram: отправлена дневная сводка атак (blocked={})", blocked);
    }
}
