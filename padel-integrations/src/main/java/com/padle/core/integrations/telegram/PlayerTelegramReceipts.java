package com.padle.core.integrations.telegram;

import com.padle.core.application.telegram.PlayerTelegramBotActions;
import com.padle.core.application.telegram.PlayerTelegramAccess;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramDelivery;
import com.padle.core.application.telegram.PlayerTelegramOrganizerContact;
import com.padle.core.application.telegram.PlayerTelegramConnections.Generation;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.receipts.ReceiptData.Player;
import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.receipts.ReceiptData.Registration;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.receipts.ReceiptData.State;
import com.padle.core.application.receipts.ReceiptData.Target;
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
    private static final DateTimeFormatter EVENT_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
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
    private final PlayerTelegramOrganizerContact organizerContact;

    public PlayerTelegramReceipts(ReceiptRegistrations registrations, ReceiptStore receipts,
            ReceiptIntake intake, PlayerTelegramConnections connections, ReceiptStorage storage,
            PlayerTelegramFiles files, PlayerTelegramApi api, PlayerTelegramDelivery delivery,
            TelegramText messages, LongPredicate menu, PlayerTelegramAccess access,
            PlayerTelegramOrganizerContact organizerContact) {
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
        this.organizerContact = organizerContact;
    }

    public List<List<Button>> confirmationButtons(long tournamentId, long recipientId, Locale locale) {
        return storage.registrationForPlayer(tournamentId, recipientId)
                .map(row -> buttons(row, recipientId, locale)).orElseGet(List::of);
    }

    @Override
    public List<List<Button>> confirmationActions(long tournamentId, long playerId, Locale locale) {
        var payment = storage.registrationForPlayer(tournamentId, playerId)
                .filter(row -> registrations.canUpload(row, playerId))
                .stream()
                .flatMap(row -> Stream.of(List.of(action("receipt.button", "r", row, locale)),
                        List.of(action("receipt.cash", "cash", row, locale))));
        return Stream.concat(payment, navigation(playerId, locale).stream()).toList();
    }

    public List<List<Button>> buttons(RegistrationRef row, long recipientId, Locale locale) {
        if (row.playerId() != recipientId || !registrations.canUpload(row, recipientId)) {
            return List.of();
        }
        return List.of(List.of(action("receipt.button", "r", row, locale)));
    }

    private Button action(String label, String prefix, RegistrationRef row, Locale locale) {
        return Button.action(messages.text(label, locale), prefix + ":" + number(row.id()) + ":" + number(row.version()));
    }

    public boolean callback(Callback callback) {
        var data = Optional.ofNullable(callback.data()).orElse("");
        if (!data.startsWith("r:") && !data.startsWith("q:") && !data.startsWith("p:") && !data.startsWith("cash:")) {
            return false;
        }
        var player = player(callback.from().id(), callback.message().chat());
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
            selectTarget(callback, player, parse(parts[1]), parse(parts[2]));
        } else if (parts[0].equals("cash") && parts.length == 3) {
            cash(callback, player, parse(parts[1]), parse(parts[2]));
        } else if (parts[0].equals("p") && parts.length == 4) {
            var upload = requireUpload(parts[1], player, callback.from().id());
            choices(upload, player, Integer.parseInt(parts[2]), "receipt-page:" + callback.id());
        } else if (parts[0].equals("q") && parts.length == 4) {
            attach(callback, player, parts);
        } else {
            throw ReceiptRegistrations.unavailable();
        }
    }

    private void selectTarget(Callback callback, Player player, long registration, long version) {
        long chat = callback.from().id();
        var generation = generation(chat, player.id()).orElseThrow(ReceiptRegistrations::unavailable);
        var row = intake.selectTarget(player.id(), chat, generation.linkedAt(), registration, version);
        reply("receipt-prompt:" + callback.id(), player, "receipt.prompt",
                messages.eventName(row.eventName(), player.locale()), row.start().format(EVENT_DATE));
    }

    private void cash(Callback callback, Player player, long registration, long version) {
        var row = intake.chooseCash(player.id(), callback.from().id(), registration, version);
        reply("receipt-cash:" + callback.id(), player, "receipt.cashReply",
                messages.eventName(row.eventName(), player.locale()));
        api.editKeyboard(callback.from().id(), callback.message().messageId(), navigation(player.id(), player.locale()));
    }

    private void attach(Callback callback, Player player, String[] parts) {
        var upload = requireUpload(parts[1], player, callback.from().id());
        var receipt = attach(upload, player, new Target(parse(parts[2]), parse(parts[3])));
        received(player, upload, receipt);
        api.editKeyboard(callback.message().chat().id(), callback.message().messageId(), List.of());
    }

    private Receipt attach(Upload upload, Player player, Target target) {
        if (upload.receiptId() != null) {
            var row = registrations.require(target.registrationId(), player.id(), target.version());
            var existing = receipts.require(row.tournamentId(), upload.receiptId(), false);
            if (existing.registrationId() != target.registrationId() || existing.registrationVersion() != target.version()) {
                throw ReceiptRegistrations.unavailable();
            }
            return existing;
        }
        registrations.requireUpload(target.registrationId(), player.id(), target.version());
        var file = files.download(upload.fileId());
        return intake.attach(upload.id(), player.id(), upload.chatId(), target.registrationId(), target.version(), file);
    }

    private void received(Player player, Upload upload, Receipt receipt) {
        reply("receipt-received:" + upload.id(), player,
                receipt.state() == State.PENDING ? "receipt.received" : "receipt.alreadyReviewed", receipt.eventName());
    }

    public void message(long update, Message message) {
        var player = player(message.from().id(), message.chat());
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
            long chat = message.chat().id();
            var upload = intake.receive(update, sender.id(), chat, attachment(message),
                    generation(chat, sender.id()).map(Generation::linkedAt));
            receiveFile(update, sender, upload);
        } catch (AccountOperationRejected error) {
            reply("receipt-invalid:" + update, sender, errorMessage(error.getMessage()));
        }
    }

    private void receiveFile(long update, Player player, Upload upload) {
        if (upload.target().isPresent()) {
            try {
                received(player, upload, attach(upload, player, upload.target().orElseThrow()));
                return;
            } catch (AccountOperationRejected error) {
                if (!List.of("RECEIPT_UNAVAILABLE", "RECEIPT_WINDOW_CLOSED").contains(error.getMessage())) {
                    throw error;
                }
            } catch (RestClientException unavailable) {
                // Файл можно отправить на повторную загрузку через обычный выбор.
            }
        }
        if (upload.receiptId() == null) {
            choices(upload, player, 0, "receipt-choice:" + update);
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
                Stream.concat(keyboard.stream(), navigation(player.id(), player.locale()).stream()).toList());
    }

    private Button choice(Upload upload, Registration row, Locale locale) {
        String label = messages.eventName(row.eventName(), locale) + " · " + row.start().format(EVENT_DATE);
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

    private Optional<Generation> generation(long chat, long player) {
        return connections.generation(chat).filter(link -> link.playerId() == player && link.userId() == chat);
    }

    private Optional<Player> player(long user, Chat chat) {
        if (chat.id() != user || !"private".equals(chat.type())) return Optional.empty();
        return connections.byUser(user).filter(c -> c.enabled() && c.chatId() == user)
                .flatMap(c -> storage.player(c.playerId()))
                .filter(Player::active).filter(p -> !p.guest());
    }

    private Locale locale(Optional<Player> player) {
        return player.map(Player::locale).orElse(Locale.forLanguageTag("es"));
    }

    private void reply(String key, Player player, String text, Object... args) {
        connections.connection(player.id()).filter(Connection::enabled).ifPresent(c -> delivery.sendOnce(
                key, null, null, c.chatId(), messages.text(text, player.locale(), args), navigation(player.id(), player.locale())));
    }

    private List<List<Button>> navigation(long playerId, Locale locale) {
        if (!menu.test(playerId) || !access.allowsPlayer(playerId)) return List.of();
        var back = List.of(Button.action(messages.text("menu.events", locale), "m:events:0"),
                Button.action(messages.text("menu.home", locale), "m:home"));
        var contact = organizerContact.url().stream()
                .map(url -> List.of(Button.link(messages.text("menu.contact", locale), url)));
        return Stream.concat(Stream.of(back), contact).toList();
    }

    private static String number(long value) { return Long.toString(value, 36); }
    private static long parse(String value) { return Long.parseLong(value, 36); }
    private static String compact(UUID value) { return value.toString().replace("-", ""); }
}
