package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.telegram.TelegramParticipationData;
import com.padle.core.application.telegram.TelegramParticipationData.Player;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class PlayerTelegramNotifications {
    private final TelegramParticipationData data;
    private final InternalClubReadPort clubReads;
    private final TelegramParticipationCoordinator participation;
    private final PlayerTelegramStore store;
    private final PlayerTelegramMessages messages;
    private final PlayerTelegramDelivery delivery;
    private final PlayerTelegramAccess access;
    private final PlayerTelegramReceipts receipts;
    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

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

    private void send(Registration row, Player player, boolean reminder) {
        store.connection(player.id()).filter(Connection::enabled).ifPresent(connection -> {
            var request = participation.current(row);
            boolean pending = request.map(Request::status)
                    .filter(status -> status == ParticipationStatus.PENDING).isPresent();
            if (!reminder && !pending) {
                return;
            }
            var locale = player.locale();
            var tournament = row.event();
            var club = clubReads.findById(tournament.clubId());
            String clubName = club.map(ClubDetails::name).orElse("");
            String address = club.map(ClubDetails::address).orElse("");
            String when = tournament.start().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            String text = messages.text(reminder ? "reminder" : "request", locale,
                    row.player().name(), messages.eventName(tournament.name(), locale), when, clubName, address);
            var receiptRegistration = new RegistrationRef(row.id(), row.version(), row.player().id(), tournament.id());
            var receiptButtons = receipts.buttons(receiptRegistration, player.id(), locale);
            if (!receiptButtons.isEmpty()) {
                text += "\n\n" + messages.text("receipt.instruction", locale);
            }
            var buttons = buttons(row, player, request.filter(r -> pending), receiptButtons);
            String key = row.id() + ":" + row.version() + ":" + player.id()
                    + ":" + (reminder ? "REMINDER" : "REQUEST") + ":"
                    + tournament.startsAt();
            delivery.sendOnce(key, tournament.id(), row.id(), connection.chatId(), text, buttons);
        });
    }

    private List<List<Button>> buttons(Registration row, Player player,
                                       Optional<Request> pending, List<List<Button>> receiptButtons) {
        var locale = player.locale();
        var links = List.of(Button.link(messages.text("view", locale), baseUrl + "/torneo/" + row.event().id()),
                Button.link(messages.text("cancel", locale), baseUrl + "/players/dashboard"));
        var original = pending.map(request -> List.of(
                List.of(Button.action(messages.text("confirm", locale), "c:" + request.id() + ":" + Long.toString(
                        row.event().startsAt().getEpochSecond(), 36))), links))
                .orElseGet(() -> List.of(links));
        return Stream.concat(original.stream(), receiptButtons.stream()).toList();
    }
}
