package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.clubs.ClubDetails;
import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import com.padle.core.padelcoreservice.telegram.TelegramModels.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.time.LocalDateTime;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.persistence.identity.PlayerPadel;
import com.padle.core.persistence.identity.PlayerRepository;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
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
                .ifPresent(row -> recipient(row).ifPresent(player -> send(row, player, reminder, Optional.empty())));
    }

    private Optional<PlayerPadel> recipient(TournamentRegistration row) {
        return participation.recipient(row, participation.current(row)).flatMap(players::findById)
                .filter(player -> access.allowsPlayer(player.getId())).filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount());
    }

    record RegistrationStamp(long id, long version, long playerId, String playerName, Locale locale,
                             boolean playerActive, boolean guest, Long bookedBy, boolean active,
                             RegistrationStatus status, long eventId, String eventName, Long clubId,
                             LocalDateTime start, String timeZone, TournamentStatus eventStatus,
                             boolean eventActive, boolean test) {}

    static RegistrationStamp stamp(TournamentRegistration row) {
        var player = row.getPlayer();
        var event = row.getTournament();
        return new RegistrationStamp(row.getId(), row.getCancellationVersion(), player.getId(),
                player.getNombreCompleto(), player.getLocale(), player.isActivo(), player.isGuestAccount(),
                row.getPairBookedBy(), Boolean.TRUE.equals(row.getIsActive()), row.getStatus(),
                event.getId(), event.getNombre(), event.getClubId(), event.getFechaHoraInicioCompleta(),
                event.getTimeZone(), event.getEstado(), Boolean.TRUE.equals(event.getIsActive()),
                Boolean.TRUE.equals(event.getTestTournament()));
    }

    record ConfirmationMessage(RegistrationStamp row, long recipientId, Locale locale, Connection connection, String generation,
                               String requestState, String text) {}

    Optional<ConfirmationMessage> confirmationDraft(TournamentRegistration row) {
        if (!Boolean.TRUE.equals(row.getIsActive()) || !row.isConfirmed() || !TelegramParticipationCoordinator.upcoming(row.getTournament())
                || !access.allowsEvent(row.getTournament().getId()) || !access.allowsPlayer(row.getPlayer().getId())) {
            return Optional.empty();
        }
        var current = participation.current(row);
        if (current.filter(request -> request.status() != ParticipationStatus.PENDING).isPresent()) {
            return Optional.empty();
        }
        var recipient = row.getPlayer().isGuestAccount()
                ? (current.isEmpty() ? Optional.ofNullable(row.getPairBookedBy()) : current.map(Request::delegatePlayerId)).flatMap(players::findById)
                : Optional.of(row.getPlayer());
        return recipient.filter(PlayerPadel::isActivo).filter(player -> !player.isGuestAccount() && access.allowsPlayer(player.getId()))
                .flatMap(player -> store.connection(player.getId()).filter(Connection::enabled)
                        .filter(connection -> store.deliveryResult(deliveryKey(row, player, false)).isEmpty())
                        .flatMap(connection -> store.menuSession(connection.userId()).map(generation ->
                                new ConfirmationMessage(stamp(row), player.getId(), player.getLocale(), connection, generation,
                                        current.map(Object::toString).orElse(""), messageText(row, player, false)))));
    }

    @Transactional(readOnly = true)
    public void sendConfirmation(ConfirmationMessage expected, String text) {
        registrations.findById(expected.row().id()).filter(row -> stamp(row).equals(expected.row()))
                .filter(row -> TelegramParticipationCoordinator.upcoming(row.getTournament()) && access.allowsEvent(row.getTournament().getId()))
                .ifPresent(row ->
                recipient(row).filter(player -> player.getId() == expected.recipientId() && player.getLocale().equals(expected.locale())).ifPresent(player ->
                        store.connection(player.getId()).filter(expected.connection()::equals)
                                .filter(connection -> store.menuSession(connection.userId())
                                        .filter(expected.generation()::equals).isPresent())
                                .ifPresent(connection -> sendConnected(row, player, false, Optional.of(text), connection))));
    }

    private String deliveryKey(TournamentRegistration row, PlayerPadel player, boolean reminder) {
        return row.getId() + ":" + row.getCancellationVersion() + ":" + player.getId() + ":"
                + (reminder ? "REMINDER" : "REQUEST") + ":" + TelegramParticipationCoordinator.startsAt(row.getTournament());
    }

    private String messageText(TournamentRegistration row, PlayerPadel player, boolean reminder) {
        var tournament = row.getTournament();
        var club = clubReads.findById(tournament.getClubId());
        String when = tournament.getFechaHoraInicioCompleta().format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        String text = messages.text(reminder ? "reminder" : "request", player.getLocale(), row.getPlayer().getNombreCompleto(),
                messages.eventName(tournament.getNombre(), player.getLocale()), when,
                club.map(ClubDetails::name).orElse(""), club.map(ClubDetails::address).orElse(""));
        if (!receipts.buttons(row, player.getId(), player.getLocale()).isEmpty()) {
            text += "\n\n" + messages.text("receipt.instruction", player.getLocale());
        }
        return text;
    }

    private void send(TournamentRegistration row, PlayerPadel player, boolean reminder, Optional<String> approvedText) {
        store.connection(player.getId()).filter(Connection::enabled)
                .ifPresent(connection -> sendConnected(row, player, reminder, approvedText, connection));
    }

    private void sendConnected(TournamentRegistration row, PlayerPadel player, boolean reminder, Optional<String> approvedText, Connection connection) {
        var request = participation.current(row);
        boolean pending = request.map(Request::status)
                .filter(status -> status == ParticipationStatus.PENDING).isPresent();
        if (!reminder && !pending) {
            return;
        }
        var locale = player.getLocale();
        var tournament = row.getTournament();
        String text = approvedText.orElseGet(() -> messageText(row, player, reminder));
        var receiptButtons = receipts.buttons(row, player.getId(), locale);
        var buttons = buttons(row, player, request.filter(r -> pending), receiptButtons);
        String key = deliveryKey(row, player, reminder);
        delivery.sendOnce(key, tournament.getId(), row.getId(), connection.chatId(), text, buttons);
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
