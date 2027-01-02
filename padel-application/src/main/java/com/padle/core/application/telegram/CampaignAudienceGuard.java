package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.telegram.PlayerTelegramConnections.Preference;
import com.padle.core.application.telegram.TelegramAudienceData.Player;
import com.padle.core.application.telegram.TelegramCampaignStore.Header;
import com.padle.core.application.telegram.TelegramCampaignStore.Link;
import com.padle.core.application.telegram.TelegramCampaignStore.StoredRecipient;
import com.padle.core.application.telegram.TelegramManagementAccess.Failure;
import com.padle.core.application.tournament.TournamentStatus;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
public class CampaignAudienceGuard implements TelegramCampaignDispatch.Audience {
    private final OwnerAccounts owners;
    private final TelegramAudienceData audience;
    private final TelegramManagementAccess access;
    private final PlayerTelegramAccess pilot;
    private final PlayerTelegramConnections connections;
    private final TelegramCampaignStore store;
    private final Settings settings;
    private final PlayerTelegramApi api;

    public interface Settings {
        boolean enabled();
        Long organizerChatId();
        Long organizerOwnerId();
    }

    public OwnerAccount actor(long id) {
        return activeOwner(id)
                .orElseThrow(() -> access.rejected(Failure.DENIED, "Отправитель недоступен"));
    }
    public void scope(OwnerAccount actor, Long event) {
        if (event == null) {
            if (!actor.isSuperAdmin()) throw access.rejected(Failure.DENIED, "Общая рассылка недоступна");
        } else {
            access.assertCanManageTournament(actor, event);
        }
    }
    public boolean enabled() { return settings.enabled() && api.available(); }
    public boolean ready(Long event) { return enabled() && (!pilot.pilot() || event!=null && pilot.allowsEvent(event)); }
    public void requireEnabled(Long event) {
        if (!ready(event)) throw access.rejected(Failure.CONFLICT, "TELEGRAM_CAMPAIGNS_DISABLED");
    }
    public Optional<Link> self(OwnerAccount actor, Long event) {
        if (pilot.pilot() && (event == null || !pilot.allowsEvent(event))) {
            return Optional.empty();
        }
        return Optional.ofNullable(settings.organizerChatId()).filter(chat -> chat > 0)
                .filter(chat -> actor.isSuperAdmin() && Objects.equals(actor.id(), settings.organizerOwnerId()))
                .flatMap(connections::byUser).filter(connection -> pilot.allowsPlayer(connection.playerId()))
                .filter(connection -> event == null || pilot.allowsEvent(event))
                .flatMap(connection -> audience.player(connection.playerId()))
                .filter(Player::active).filter(player -> !player.guest())
                .filter(player -> connections.preference(player.id()) != Preference.WHATSAPP)
                .flatMap(player -> store.connection(player.id()));
    }

    public Optional<String> reason(Header campaign, StoredRecipient recipient) {
        if (CampaignTextSnapshots.fromStored(campaign.texts()).localized() && recipient.text().isBlank()) {
            return Optional.of("TRANSLATION_MISSING");
        }
        var owner = activeOwner(campaign.ownerId());
        if (owner.isEmpty()) {
            return Optional.of("ACCESS_CHANGED");
        }
        var actor = owner.orElseThrow();
        Long tournamentId = campaign.tournamentId();
        long playerId = recipient.playerId();
        if (tournamentId == null ? !actor.isSuperAdmin() : !access.canManage(actor, tournamentId)) {
            return Optional.of("ACCESS_CHANGED");
        }
        if (tournamentId != null && audience.event(tournamentId)
                .filter(event -> event.active() && event.status() != TournamentStatus.CANCELADO && !event.test()).isEmpty()) {
            return Optional.of("EVENT_UNAVAILABLE");
        }
        if (!pilot.allowsPlayer(playerId) || pilot.pilot() && tournamentId == null
                || tournamentId != null && !pilot.allowsEvent(tournamentId)) {
            return Optional.of("OUTSIDE_PILOT");
        }
        if (audience.player(playerId).filter(Player::active).filter(player -> !player.guest()).isEmpty()) {
            return Optional.of("INACTIVE");
        }
        if (tournamentId != null && (!actor.isSuperAdmin() || !recipient.groups().isBlank())
                && !audience.hasCurrentRegistration(tournamentId, playerId)) {
            return Optional.of("REGISTRATION_CHANGED");
        }
        if (connections.preference(playerId) == Preference.WHATSAPP) {
            return Optional.of("WHATSAPP");
        }
        var link = store.connection(playerId);
        if (link.isEmpty()) {
            return Optional.of("NOT_CONNECTED");
        }
        var actual = link.orElseThrow();
        if (!Objects.equals(recipient.chatId(), actual.chatId()) || !Objects.equals(recipient.connectedAt(), actual.connectedAt())) {
            return Optional.of("CONNECTION_CHANGED");
        }
        if (campaign.kind().equals("TEST") && self(actor, tournamentId).filter(actual::equals).isEmpty()) {
            return Optional.of("TEST_UNAVAILABLE");
        }
        return Optional.empty();
    }

    private Optional<OwnerAccount> activeOwner(long id) {
        return owners.findById(id).filter(OwnerAccount::isActive);
    }
}
