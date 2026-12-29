package com.padle.core.application.telegram;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.TelegramParticipationData.Player;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongPredicate;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class TelegramNotifications implements PlayerTelegramScheduler.Notification {
    private final TelegramParticipationData data;
    private final InternalClubReadPort clubReads;
    public interface Participation {
        Optional<Request> current(Registration row);
        Optional<Registration> organizerRegistration(UUID requestId);
        Optional<Long> recipient(Registration row, Optional<Request> request);
    }

    public interface ReceiptButtons {
        List<List<Button>> buttons(RegistrationRef registration, long playerId, Locale locale);
    }

    private final Participation participation;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramDeliveryStore deliveries;
    private final TelegramText messages;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramAccess access;
    private final ReceiptButtons receipts;
    private final String baseUrl;
    private final LongPredicate clinicCancellationAllowed;

    @Transactional(readOnly = true)
    public void send(long registrationId, boolean reminder) {
        data.registration(registrationId)
                .filter(row -> row.active() && row.confirmed())
                .filter(row -> access.allowsEvent(row.event().id()))
                .filter(row -> row.event().upcoming())
                .ifPresent(row -> recipient(row).ifPresent(player -> send(row, player, reminder)));
    }

    private Optional<Player> recipient(Registration row) {
        return participation.recipient(row, participation.current(row)).flatMap(data::player)
                .filter(player -> access.allowsPlayer(player.id())).filter(Player::active).filter(player -> !player.guest());
    }

    public record ConfirmationMessage(Registration row, long recipientId, Locale locale, Connection connection,
                               String generation, Optional<Request> request, String text) {}

    public Optional<ConfirmationMessage> confirmationDraft(Registration row) {
        if (!row.active() || !row.confirmed() || !row.event().upcoming()
                || !access.allowsEvent(row.event().id()) || !access.allowsPlayer(row.player().id())) {
            return Optional.empty();
        }
        var current = participation.current(row);
        if (current.filter(request -> request.status() != ParticipationStatus.PENDING).isPresent()) {
            return Optional.empty();
        }
        var recipient = row.player().guest()
                ? (current.isEmpty() ? Optional.ofNullable(row.bookedBy()) : current.map(Request::delegatePlayerId))
                        .flatMap(data::player)
                : Optional.of(row.player());
        return recipient.filter(player -> player.active() && !player.guest() && access.allowsPlayer(player.id()))
                .flatMap(player -> connections.connection(player.id()).filter(Connection::enabled)
                        .filter(connection -> deliveries.deliveryResult(deliveryKey(row, player, false)).isEmpty())
                        .flatMap(connection -> connections.generation(connection.userId()).map(TelegramMenuSession::id).map(generation ->
                                new ConfirmationMessage(row, player.id(), player.locale(), connection, generation,
                                        current, messageText(row, player, false)))));
    }

    @Transactional(readOnly = true)
    public void sendConfirmation(ConfirmationMessage expected, String text) {
        data.registration(expected.row().id()).filter(expected.row()::equals)
                .filter(row -> row.event().upcoming() && access.allowsEvent(row.event().id()))
                .ifPresent(row -> recipient(row)
                        .filter(player -> player.id() == expected.recipientId() && player.locale().equals(expected.locale()))
                        .ifPresent(player -> connections.connection(player.id()).filter(expected.connection()::equals)
                                .filter(connection -> connections.generation(connection.userId()).map(TelegramMenuSession::id)
                                        .filter(expected.generation()::equals).isPresent())
                                .ifPresent(connection -> sendConnected(row, player, false, Optional.of(text), connection))));
    }

    private String deliveryKey(Registration row, Player player, boolean reminder) {
        return row.id() + ":" + row.version() + ":" + player.id() + ":"
                + (reminder ? "REMINDER" : "REQUEST") + ":" + row.event().startsAt();
    }

    private List<List<Button>> receiptButtons(Registration row, Player player) {
        var reference = new RegistrationRef(row.id(), row.version(), row.player().id(), row.event().id());
        return receipts.buttons(reference, player.id(), player.locale());
    }

    private String messageText(Registration row, Player player, boolean reminder) {
        var tournament = row.event();
        var club = clubReads.findById(tournament.clubId());
        String when = tournament.start().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        String text = messages.text(reminder ? "reminder" : "request", player.locale(), row.player().name(),
                messages.eventName(tournament.name(), player.locale()), when,
                club.map(ClubDetails::name).orElse(""), club.map(ClubDetails::address).orElse(""));
        if (reminder && !receiptButtons(row, player).isEmpty()) {
            text += "\n\n" + messages.text("receipt.instruction", player.locale());
        }
        return text;
    }

    private void send(Registration row, Player player, boolean reminder) {
        connections.connection(player.id()).filter(Connection::enabled)
                .ifPresent(connection -> sendConnected(row, player, reminder, Optional.empty(), connection));
    }

    private void sendConnected(Registration row, Player player, boolean reminder,
                               Optional<String> approvedText, Connection connection) {
        var pending = participation.current(row).filter(request -> request.status() == ParticipationStatus.PENDING);
        if (!reminder && pending.isEmpty()) {
            return;
        }
        String text = approvedText.orElseGet(() -> messageText(row, player, reminder));
        var buttons = buttons(row, player, connection.userId(), pending,
                reminder ? receiptButtons(row, player) : List.of());
        delivery.sendOnce(deliveryKey(row, player, reminder), row.event().id(), row.id(), connection.chatId(), text, buttons);
    }

    public Optional<Button> clinicDeclineButton(UUID requestId, long playerId, long userId, long expectedStart, Locale locale) {
        return participation.organizerRegistration(requestId)
                .filter(row -> row.active() && row.confirmed() && row.event().startsAt().getEpochSecond() == expectedStart)
                .flatMap(row -> clinicDeclineButton(row, playerId, userId, locale));
    }

    private Optional<Button> clinicDeclineButton(Registration row, long playerId, long userId, Locale locale) {
        if (!row.event().individualClinic() || row.player().id() != playerId || !clinicCancellationAllowed.test(playerId)) {
            return Optional.empty();
        }
        return connections.generation(userId).map(TelegramMenuSession::id)
                .map(session -> Button.action(messages.text("cancel", locale), TelegramMenuActions.eventCallback(
                        "q", row.id(), row.version(), row.event().startsAt().getEpochSecond(), session)));
    }

    private List<List<Button>> buttons(Registration row, Player player, long userId,
                                       Optional<Request> pending, List<List<Button>> receiptButtons) {
        var locale = player.locale();
        var decline = pending.filter(request -> request.trigger() == Trigger.ORGANIZER)
                .flatMap(request -> clinicDeclineButton(row, player.id(), userId, locale))
                .orElseGet(() -> Button.link(messages.text("cancel", locale), baseUrl + "/players/dashboard"));
        var links = List.of(Button.link(messages.text("view", locale), baseUrl + "/torneo/" + row.event().id()), decline);
        var original = pending.map(request -> List.of(
                List.of(Button.action(messages.text("confirm", locale), "c:" + request.id() + ":" + Long.toString(
                        row.event().startsAt().getEpochSecond(), 36))), links))
                .orElseGet(() -> List.of(links));
        return Stream.concat(original.stream(), receiptButtons.stream()).toList();
    }
}
