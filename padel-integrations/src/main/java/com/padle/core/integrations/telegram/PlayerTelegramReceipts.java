package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.receipts.ReceiptData.Player;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.receipts.ReceiptData.Upload;
import com.padle.core.application.receipts.ReceiptStorage;
import com.padle.core.application.identity.AccountOperationRejected;
import java.util.function.LongPredicate;
import com.padle.core.application.receipts.ReceiptFiles;
import com.padle.core.application.receipts.ReceiptIntake;
import com.padle.core.application.receipts.ReceiptRegistrations;
import com.padle.core.application.receipts.ReceiptStore;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.TelegramText;
import org.springframework.web.client.RestClientException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import java.time.format.DateTimeFormatter;

public class PlayerTelegramReceipts implements TelegramReceiptButtons, PlayerTelegramBotActions.Receipts {
    private static final int PAGE_SIZE = 8;
    private final ReceiptRegistrations registrations;
    private final ReceiptStore receipts;
    private final ReceiptIntake intake;
    private final PlayerTelegramConnections connections;
    private final ReceiptStorage storage;
    private final PlayerTelegramFiles files;
    private final PlayerTelegramApi api;
    private final PlayerTelegramDelivery delivery;
    private final TelegramText messages;
    private final LongPredicate menu;
    private final PlayerTelegramAccess access;

    public PlayerTelegramReceipts(ReceiptRegistrations registrations, ReceiptStore receipts,
            ReceiptIntake intake, PlayerTelegramConnections connections, ReceiptStorage storage,
            PlayerTelegramFiles files, PlayerTelegramApi api, PlayerTelegramDelivery delivery,
            TelegramText messages, LongPredicate menu, PlayerTelegramAccess access) {
        this.registrations = registrations;
        this.receipts = receipts;
        this.intake = intake;
        this.connections = connections;
        this.storage = storage;
        this.files = files;
        this.api = api;
        this.delivery = delivery;
        this.messages = messages;
        this.menu = menu;
        this.access = access;
    }

    public List<List<Button>> confirmationButtons(long tournamentId, long recipientId, Locale locale) {
        return storage.registrationForPlayer(tournamentId, recipientId)
                .map(row -> buttons(row, recipientId, locale)).orElseGet(List::of);
    }

    public List<List<Button>> buttons(RegistrationRef row, long recipientId, Locale locale) {
        if (row.playerId() != recipientId || !registrations.canUpload(row, recipientId)) {
            return List.of();
        }
        return List.of(List.of(Button.action(messages.text("receipt.button", locale), "r:" + number(row.id())
                + ":" + number(row.version()))));
    }

    public boolean callback(Callback callback) {
        var data = Optional.ofNullable(callback.data()).orElse("");
        if (!data.startsWith("r:") && !data.startsWith("q:") && !data.startsWith("p:")) {
            return false;
        }
        var player = player(callback.from().id());
        if (player.isEmpty() || !registrations.enabled()) {
            api.acknowledge(callback.id(), messages.text("receipt.unavailable", locale(player)));
            return true;
        }
        var sender = player.orElseThrow();
        api.acknowledge(callback.id(), "");
        try {
            handle(callback, sender, data.split(":", -1));
        } catch (AccountOperationRejected | IllegalArgumentException error) {
            reply("receipt-error:" + callback.id(), sender,
                    errorMessage(error.getMessage()));
        } catch (RestClientException error) {
            reply("receipt-network:" + callback.id(), sender, "receipt.retry");
        }
        return true;
    }

    private void handle(Callback callback, Player player, String[] parts) {
        if (parts[0].equals("r") && parts.length == 3) {
            var row = registrations.requireUpload(parse(parts[1]), player.id(), parse(parts[2]));
            reply("receipt-prompt:" + callback.id(), player, "receipt.prompt", messages.eventName(row.eventName(), player.locale()));
        } else if (parts[0].equals("p") && parts.length == 4) {
            var upload = requireUpload(parts[1], player, callback.from().id());
            choices(upload, player, Integer.parseInt(parts[2]), "receipt-page:" + callback.id());
        } else if (parts[0].equals("q") && parts.length == 4) {
            attach(callback, player, parts);
        } else {
            throw ReceiptRegistrations.unavailable();
        }
    }

    private void attach(Callback callback, Player player, String[] parts) {
        var upload = requireUpload(parts[1], player, callback.from().id());
        var row = registrations.require(parse(parts[2]), player.id(), parse(parts[3]));
        // Повторное нажатие читает сохранённый результат без повторного скачивания файла.
        if (upload.receiptId() != null) {
            var existing = receipts.require(row.tournamentId(), upload.receiptId(), false);
            if (existing.registrationId() != row.id() || existing.registrationVersion() != row.version()) {
                throw ReceiptRegistrations.unavailable();
            }
            received(callback, player, upload.id(), existing);
            return;
        }
        registrations.requireUpload(row.id(), player.id(), row.version());
        var file = files.download(upload.fileId());
        var receipt = intake.attach(upload.id(), player.id(), callback.from().id(), row.id(),
                row.version(), file);
        received(callback, player, upload.id(), receipt);
    }

    private void received(Callback callback, Player player, UUID upload, Receipt receipt) {
        reply("receipt-received:" + upload, player,
                receipt.state() == State.PENDING ? "receipt.received" : "receipt.alreadyReviewed", receipt.eventName());
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), List.of());
    }

    public void message(long update, Message message) {
        var player = player(message.from().id());
        if (player.isEmpty() || !registrations.enabled()) {
            return;
        }
        var sender = player.orElseThrow();
        if ("/receipts".equals(message.text())) {
            reply("receipt-help:" + update, sender, "receipt.help");
            return;
        }
        if (message.document() == null && (message.photo() == null || message.photo().isEmpty())) {
            return;
        }
        try {
            var file = attachment(message);
            var upload = intake.receive(update, sender.id(), message.chat().id(), file);
            choices(upload, sender, 0, "receipt-choice:" + update);
        } catch (AccountOperationRejected error) {
            reply("receipt-invalid:" + update, sender,
                    errorMessage(error.getMessage()));
        }
    }

    private String errorMessage(String code) {
        return switch (Objects.requireNonNullElse(code, "")) {
            case "RECEIPT_INVALID_FILE" -> "receipt.invalidFile";
            case "RECEIPT_WINDOW_CLOSED" -> "receipt.windowClosed";
            default -> "receipt.unavailable";
        };
    }

    private String attachment(Message message) {
        if (message.document() != null) {
            var doc = message.document();
            if (!List.of("application/pdf", "image/jpeg", "image/png").contains(Optional.ofNullable(doc.mimeType()).orElse(""))
                    || (doc.fileSize() != null && doc.fileSize() > ReceiptFiles.MAX_BYTES)) {
                throw ReceiptFiles.invalid();
            }
            return doc.fileId();
        }
        var photo = message.photo().stream().max(Comparator.comparingLong(p -> (long) p.width() * p.height()))
                .orElseThrow(ReceiptFiles::invalid);
        if (photo.fileSize() != null && photo.fileSize() > ReceiptFiles.MAX_BYTES) {
            throw ReceiptFiles.invalid();
        }
        return photo.fileId();
    }

    private void choices(Upload upload, Player player, int page, String key) {
        var rows = registrations.choices(player.id());
        int pages = Math.max(1, (rows.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (upload.expired() || page < 0 || page >= pages || rows.isEmpty()) {
            throw ReceiptRegistrations.unavailable();
        }
        var choices = IntStream.range(page * PAGE_SIZE, Math.min(rows.size(), (page + 1) * PAGE_SIZE))
                .mapToObj(i -> List.of(choice(upload, rows.get(i), player.locale()))).toList();
        var navigation = IntStream.rangeClosed(Math.max(0, page - 1), Math.min(pages - 1, page + 1))
                .filter(i -> i != page).mapToObj(i -> Button.action(Integer.toString(i + 1),
                        "p:" + compact(upload.id()) + ":" + i + ":page")).toList();
        var keyboard = navigation.isEmpty() ? choices : Stream.concat(choices.stream(), Stream.of(navigation)).toList();
        delivery.sendOnce(key, null, null, upload.chatId(), messages.text("receipt.choose", player.locale()),
                Stream.concat(keyboard.stream(), navigation(player).stream()).toList());
    }

    private Button choice(Upload upload, Registration row, Locale locale) {
        String label = messages.eventName(row.eventName(), locale) + " · " + row.start()
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        return Button.action(label, "q:" + compact(upload.id()) + ":" + number(row.id()) + ":" + number(row.version()));
    }

    private Upload requireUpload(String value, Player player, long chat) {
        var id = UUID.fromString(value.replaceFirst("([0-9a-f]{8})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{4})([0-9a-f]{12})", "$1-$2-$3-$4-$5"));
        var upload = receipts.upload(id, player.id(), chat, false);
        if (upload.expired() && upload.receiptId() == null) {
            throw ReceiptRegistrations.unavailable();
        }
        return upload;
    }

    private Optional<Player> player(long user) {
        return connections.byUser(user).flatMap(c -> storage.player(c.playerId()))
                .filter(Player::active).filter(p -> !p.guest());
    }

    private Locale locale(Optional<Player> player) {
        return player.map(Player::locale).orElse(Locale.forLanguageTag("es"));
    }

    private void reply(String key, Player player, String text, Object... args) {
        connections.connection(player.id()).filter(Connection::enabled).ifPresent(c -> delivery.sendOnce(
                key, null, null, c.chatId(), messages.text(text, player.locale(), args), navigation(player)));
    }

    private List<List<Button>> navigation(Player player) {
        if (!menu.test(player.id()) || !access.allowsPlayer(player.id())) return List.of();
        return List.of(List.of(
                Button.action(messages.text("menu.events", player.locale()), "m:events:0"),
                Button.action(messages.text("menu.home", player.locale()), "m:home")));
    }

    private static String number(long value) { return Long.toString(value, 36); }
    private static long parse(String value) { return Long.parseLong(value, 36); }
    private static String compact(UUID value) { return value.toString().replace("-", ""); }
}
