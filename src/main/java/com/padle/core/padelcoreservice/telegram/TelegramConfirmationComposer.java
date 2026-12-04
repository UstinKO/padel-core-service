package com.padle.core.padelcoreservice.telegram;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TelegramParticipationCoordinator;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramNotifications.ConfirmationMessage;
import com.padle.core.padelcoreservice.telegram.PlayerTelegramNotifications.RegistrationStamp;
import com.padle.core.persistence.tournament.TournamentRegistrationRepository;
import com.padle.core.persistence.tournament.TournamentRepository;
import com.padle.core.persistence.tournament.TournamentRegistration;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.*;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.time.Instant;
import java.util.List;
import java.util.Comparator;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TelegramConfirmationComposer {
    private final TournamentRepository tournaments;
    private final TournamentRegistrationRepository registrations;
    private final TournamentAccessService access;
    private final PlayerTelegramAccess telegramAccess;
    private final PlayerTelegramApi api;
    private final TelegramParticipationCoordinator participation;
    private final PlayerTelegramNotifications notifications;
    private final PlatformTransactionManager transactions;
    private final Cache<UUID, Draft> drafts = CacheBuilder.newBuilder().maximumSize(100)
            .expireAfterWrite(10, TimeUnit.MINUTES).build();

    private record Snapshot(List<RegistrationStamp> rows, List<ConfirmationMessage> messages) {}
    private record Draft(long ownerId, long tournamentId, Instant expiresAt, Snapshot snapshot) {}

    @Timed("telegram.confirmation.preview")
    public Preview preview(long tournamentId, Owner owner) {
        assertAvailable(tournamentId, owner);
        var snapshot = snapshot(tournamentId);
        var id = UUID.randomUUID();
        var expires = Instant.now().plusSeconds(600);
        drafts.put(id, new Draft(owner.getId(), tournamentId, expires, snapshot));
        var messages = snapshot.messages().stream().map(message -> new Message(message.row().id(),
                message.row().playerName(), message.locale().getLanguage(), message.text())).toList();
        return new Preview(id, expires, snapshot.rows().size(), messages);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @Timed("telegram.confirmation.send")
    public TelegramModels.Summary send(long tournamentId, Owner owner, Send command) {
        assertAvailable(tournamentId, owner);
        var draft = Optional.ofNullable(drafts.getIfPresent(command.draftId()))
                .filter(saved -> saved.ownerId() == owner.getId() && saved.tournamentId() == tournamentId)
                .filter(saved -> saved.expiresAt().isAfter(Instant.now())).orElseThrow(this::stale);
        synchronized (draft) {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                tournaments.lockById(tournamentId).orElseThrow(this::stale);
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
        var rows = registrations.findByTournamentId(tournamentId).stream()
                .filter(row -> Boolean.TRUE.equals(row.getIsActive()) && row.isConfirmed())
                .filter(row -> telegramAccess.allowsPlayer(row.getPlayer().getId()))
                .sorted(Comparator.comparingLong(TournamentRegistration::getId)).toList();
        var messages = rows.stream().flatMap(row -> notifications.confirmationDraft(row).stream()).toList();
        return new Snapshot(rows.stream().map(PlayerTelegramNotifications::stamp).toList(), messages);
    }

    private void validate(Send command, Draft draft) {
        var ids = command.messages().stream().map(Edit::registrationId).collect(Collectors.toSet());
        var expected = draft.snapshot().messages().stream().map(message -> message.row().id()).collect(Collectors.toSet());
        if (!command.confirmed() || expected.isEmpty() || !ids.equals(expected) || ids.size() != command.messages().size()
                || command.messages().stream().anyMatch(edit -> edit.text() == null || edit.text().isBlank() || edit.text().length() > 4096)) {
            throw new AccountException(HttpStatus.BAD_REQUEST, "TELEGRAM_CONFIRMATION_INVALID");
        }
    }

    private void assertAvailable(long tournamentId, Owner owner) {
        access.assertCanManageTournament(owner, tournamentId);
        if (!telegramAccess.allowsEvent(tournamentId) || !api.available()) {
            throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_UNAVAILABLE");
        }
        tournaments.findById(tournamentId).filter(TelegramParticipationCoordinator::upcoming).orElseThrow(this::stale);
    }

    private AccountException stale() {
        return new AccountException(HttpStatus.CONFLICT, "TELEGRAM_CONFIRMATION_STALE");
    }
}
