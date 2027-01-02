package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.telegram.TelegramConfirmationModels.*;
import com.padle.core.application.telegram.TelegramNotifications.ConfirmationMessage;
import com.padle.core.application.telegram.TelegramParticipationData.Event;
import com.padle.core.application.telegram.TelegramParticipationData.Registration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TelegramConfirmationComposer {
    public interface Changes {
        void run(Runnable change);
    }

    public interface Drafts {
        void put(UUID id, Draft draft);
        Optional<Draft> find(UUID id);
        void invalidate(UUID id);
    }

    private final TelegramParticipationData data;
    private final TelegramManagementAccess access;
    private final PlayerTelegramAccess telegramAccess;
    private final PlayerTelegramApi api;
    private final TelegramParticipationCoordinator participation;
    private final TelegramNotifications notifications;
    private final Changes transactions;
    private final Drafts drafts;

    public record Snapshot(List<Registration> rows, List<ConfirmationMessage> messages) {}
    public record Draft(long ownerId, long tournamentId, Instant expiresAt, Snapshot snapshot) {}

    public Preview preview(long tournamentId, OwnerAccount owner) {
        assertAvailable(tournamentId, owner);
        var snapshot = snapshot(tournamentId);
        var id = UUID.randomUUID();
        var expires = Instant.now().plusSeconds(600);
        drafts.put(id, new Draft(owner.id(), tournamentId, expires, snapshot));
        var messages = snapshot.messages().stream().map(message -> new Message(message.row().id(),
                message.row().player().name(), message.locale().getLanguage(), message.text())).toList();
        return new Preview(id, expires, snapshot.rows().size(), messages);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public TelegramParticipationSummary send(long tournamentId, OwnerAccount owner, Send command) {
        assertAvailable(tournamentId, owner);
        var draft = drafts.find(command.draftId())
                .filter(saved -> saved.ownerId() == owner.id() && saved.tournamentId() == tournamentId)
                .filter(saved -> saved.expiresAt().isAfter(Instant.now())).orElseThrow(this::stale);
        synchronized (draft) {
            transactions.run(() -> {
                data.lockEvent(tournamentId).orElseThrow(this::stale);
                if (!draft.snapshot().equals(snapshot(tournamentId))) {
                    throw stale();
                }
                validate(command, draft);
                participation.request(tournamentId, owner);
            });
            var texts = command.messages().stream().collect(Collectors.toMap(Edit::registrationId, Edit::text));
            drafts.invalidate(command.draftId());
            draft.snapshot().messages().forEach(message -> notifications.sendConfirmation(message, texts.get(message.row().id())));
            return participation.summary(tournamentId, owner);
        }
    }

    private Snapshot snapshot(long tournamentId) {
        var rows = data.registrations(tournamentId).stream()
                .filter(row -> row.active() && row.confirmed())
                .filter(row -> telegramAccess.allowsPlayer(row.player().id()))
                .sorted(Comparator.comparingLong(Registration::id)).toList();
        var messages = rows.stream().flatMap(row -> notifications.confirmationDraft(row).stream()).toList();
        return new Snapshot(rows, messages);
    }

    private void validate(Send command, Draft draft) {
        var ids = command.messages().stream().map(Edit::registrationId).collect(Collectors.toSet());
        var expected = draft.snapshot().messages().stream().map(message -> message.row().id()).collect(Collectors.toSet());
        if (!command.confirmed() || expected.isEmpty() || !ids.equals(expected) || ids.size() != command.messages().size()
                || command.messages().stream().anyMatch(edit -> edit.text() == null || edit.text().isBlank() || edit.text().length() > 4096)) {
            throw access.rejected(TelegramManagementAccess.Failure.BAD_REQUEST, "TELEGRAM_CONFIRMATION_INVALID");
        }
    }

    private void assertAvailable(long tournamentId, OwnerAccount owner) {
        access.assertCanManageTournament(owner, tournamentId);
        if (!telegramAccess.allowsEvent(tournamentId) || !api.available()) {
            throw access.rejected(TelegramManagementAccess.Failure.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        data.event(tournamentId).filter(Event::upcoming).orElseThrow(this::stale);
    }

    private RuntimeException stale() {
        return access.rejected(TelegramManagementAccess.Failure.CONFLICT, "TELEGRAM_CONFIRMATION_STALE");
    }
}
