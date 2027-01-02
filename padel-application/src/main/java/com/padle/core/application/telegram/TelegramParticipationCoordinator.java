package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.ParticipationStatus;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.telegram.PlayerTelegramConnections.Connection;
import com.padle.core.application.telegram.PlayerTelegramDeliveryStore.Delivery;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TelegramParticipationCoordinator implements PlayerTelegramScheduler.Preparation, TelegramNotifications.Participation {
    private final TelegramParticipationData data;
    private final ParticipationRequestStore requests;
    private final TelegramManagementAccess access;
    private final PlayerTelegramConnections store;
    private final PlayerTelegramDeliveryStore deliveryStore;
    private final PlayerTelegramAccess telegramAccess;
    private final RegistrationCancellationHistory cancellationHistory;

    @Transactional
    public List<Long> request(long tournamentId, OwnerAccount owner) {
        access.assertCanManageTournament(owner, tournamentId);
        if (!telegramAccess.allowsEvent(tournamentId)) {
            throw access.rejected(TelegramManagementAccess.Failure.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        return prepare(tournamentId);
    }

    @Transactional
    public List<Long> prepare(long tournamentId) {
        if (!telegramAccess.allowsEvent(tournamentId)) {
            return List.of();
        }
        var tournament = data.lockEvent(tournamentId).orElseThrow();
        if (!tournament.upcoming()) {
            return List.of();
        }
        var rows = activeRows(tournamentId).stream()
                .filter(row -> !telegramAccess.pilot() || telegramAccess.allowsPlayer(row.player().id()))
                .toList();
        rows.forEach(row -> {
            if (row.player().guest()) {
                Optional.ofNullable(row.bookedBy()).flatMap(data::player)
                        .filter(player -> player.active() && !player.guest())
                        .ifPresentOrElse(player -> requests.open(row.id(), player.id(), Trigger.ORGANIZER, OffsetDateTime.now()),
                                () -> requests.open(row.id(), null, Trigger.ORGANIZER, OffsetDateTime.now()));
            } else {
                requests.open(row.id(), null, Trigger.ORGANIZER, OffsetDateTime.now());
            }
        });
        return rows.stream().map(Registration::id).toList();
    }

    public TelegramParticipationSummary summary(long tournamentId, OwnerAccount owner) {
        access.assertCanManageTournament(owner, tournamentId);
        var tournament = data.event(tournamentId).orElseThrow();
        var rows = activeRows(tournamentId).stream()
                .filter(row -> !telegramAccess.pilot() || (telegramAccess.allowsEvent(tournamentId)
                        && telegramAccess.allowsPlayer(row.player().id()))).toList();
        var current = requests.findCurrent(rows.stream().map(Registration::id).toList()).stream()
                .collect(Collectors.toMap(Request::registrationId, Function.identity()));
        var deliveries = deliveryStore.deliveries(tournamentId);
        var preferences = store.preferences(rows.stream().map(row -> row.player().id()).distinct().toList());
        var participants = rows.stream().map(row -> {
            var request = Optional.ofNullable(current.get(row.id()));
            var recipient = recipient(row, request);
            boolean connected = recipient.flatMap(store::connection).filter(Connection::enabled).isPresent();
            String state = deliveries.stream().filter(d -> d.registrationId() == row.id())
                    .filter(d -> d.key().startsWith(row.id() + ":" + row.version() + ":"))
                    .filter(d -> d.key().endsWith(":" + tournament.startsAt()))
                    .map(Delivery::state).findFirst().orElse("NOT_SENT");
            return new TelegramParticipationSummary.Recipient(row.id(), row.player().id(), row.player().name(),
                    request.map(Request::status).orElse(ParticipationStatus.NOT_REQUIRED).name(),
                    connected, state, preferences.getOrDefault(row.player().id(), PlayerTelegramConnections.Preference.UNSPECIFIED));
        }).toList();
        var declines = telegramAccess.allowsEvent(tournamentId)
                ? cancellationHistory.telegramDeclines(tournamentId, tournament.individualClinic()).stream()
                        .filter(reply -> !telegramAccess.pilot() || telegramAccess.allowsPlayer(reply.playerId()))
                        .map(reply -> new TelegramParticipationSummary.Decline(reply.name(), reply.respondedAt()))
                        .toList()
                : List.<TelegramParticipationSummary.Decline>of();
        return new TelegramParticipationSummary(tournamentId, tournament.name(), participants, tournament.timeZone(), declines);
    }

    @Override
    public Optional<Registration> registrationForRequest(UUID requestId) {
        return requests.findById(requestId)
                .flatMap(request -> data.registration(request.registrationId())
                        .filter(row -> request.sameCycle(row.version(), false)));
    }

    public Optional<Request> current(Registration row) {
        return requests.findCurrent(row.id());
    }

    public Optional<Long> recipient(Registration row, Optional<Request> request) {
        return row.player().guest()
                ? request.map(Request::delegatePlayerId)
                : Optional.of(row.player().id());
    }

    private List<Registration> activeRows(long tournamentId) {
        return data.registrations(tournamentId).stream()
                .filter(row -> row.active() && row.confirmed()).toList();
    }

}
