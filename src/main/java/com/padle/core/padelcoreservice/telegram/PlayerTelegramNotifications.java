package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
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
    private final TournamentRegistrationRepository registrations;
    private final PlayerRepository players;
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
        registrations.findById(registrationId)
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()) && row.isConfirmed())
                .filter(row -> access.allowsEvent(row.getTournament().getId()))
                .filter(row -> TelegramParticipationCoordinator.upcoming(row.getTournament()))
                .ifPresent(row -> recipient(row).ifPresent(player -> send(row, player, reminder)));
    }

    private Optional<PlayerPadel> recipient(TournamentRegistration row) {
        return participation.recipient(row, participation.current(row)).flatMap(players::findById)
                .filter(player -> access.allowsPlayer(player.getId())).filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount());
    }

    private void send(TournamentRegistration row, PlayerPadel player, boolean reminder) {
        store.connection(player.getId()).filter(Connection::enabled).ifPresent(connection -> {
            var request = participation.current(row);
            boolean pending = request.map(Request::status)
                    .filter(status -> status == ParticipationStatus.PENDING).isPresent();
            if (!reminder && !pending) {
                return;
            }
            var locale = player.getLocale();
            var tournament = row.getTournament();
            var club = clubReads.findById(tournament.getClubId());
            String clubName = club.map(ClubDetails::name).orElse("");
            String address = club.map(ClubDetails::address).orElse("");
            String when = tournament.getFechaHoraInicioCompleta().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
            String text = messages.text(reminder ? "reminder" : "request", locale,
                    row.getPlayer().getNombreCompleto(), messages.eventName(tournament.getNombre(), locale), when, clubName, address);
            var receiptRegistration = new RegistrationRef(row.getId(), row.getCancellationVersion(), row.getPlayer().getId(), tournament.getId());
            var receiptButtons = receipts.buttons(receiptRegistration, player.getId(), locale);
            if (!receiptButtons.isEmpty()) {
                text += "\n\n" + messages.text("receipt.instruction", locale);
            }
            var buttons = buttons(row, player, request.filter(r -> pending), receiptButtons);
            String key = row.getId() + ":" + row.getCancellationVersion() + ":" + player.getId()
                    + ":" + (reminder ? "REMINDER" : "REQUEST") + ":"
                    + TelegramParticipationCoordinator.startsAt(tournament);
            delivery.sendOnce(key, tournament.getId(), row.getId(), connection.chatId(), text, buttons);
        });
    }

    private List<List<Button>> buttons(TournamentRegistration row, PlayerPadel player,
                                       Optional<Request> pending, List<List<Button>> receiptButtons) {
        var locale = player.getLocale();
        var links = List.of(Button.link(messages.text("view", locale), baseUrl + "/torneo/" + row.getTournament().getId()),
                Button.link(messages.text("cancel", locale), baseUrl + "/players/dashboard"));
        var original = pending.map(request -> List.of(
                List.of(Button.action(messages.text("confirm", locale), "c:" + request.id() + ":" + Long.toString(
                        TelegramParticipationCoordinator.startsAt(row.getTournament()).getEpochSecond(), 36))), links))
                .orElseGet(() -> List.of(links));
        return Stream.concat(original.stream(), receiptButtons.stream()).toList();
    }
}
