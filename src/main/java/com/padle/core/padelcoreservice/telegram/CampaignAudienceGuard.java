package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.telegram.TelegramAudienceData;
import com.padle.core.application.telegram.TelegramAudienceData.Player;
import com.padle.core.application.telegram.TelegramCampaignStore;
import com.padle.core.application.telegram.TelegramCampaignStore.Header;
import com.padle.core.application.telegram.TelegramCampaignStore.Link;
import com.padle.core.application.telegram.TelegramCampaignStore.StoredRecipient;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.padelcoreservice.config.PlayerTelegramProperties;
import com.padle.core.padelcoreservice.config.TelegramCampaignProperties;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.OwnerPrincipalMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.telegram.CampaignModels.Texts;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ContactPreference;
import java.util.Objects;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class CampaignAudienceGuard {
    private final OwnerAccounts owners;
    private final OwnerPrincipalMapper principals;
    private final TelegramAudienceData audience;
    private final TournamentAccessService access;
    private final PlayerTelegramAccess pilot;
    private final PlayerTelegramStore connections;
    private final TelegramCampaignStore store;
    private final PlayerTelegramProperties properties;
    private final TelegramCampaignProperties campaigns;
    private final PlayerTelegramApi api;

    public Owner actor(long id) {
        return activeOwner(id)
                .orElseThrow(() -> new AccessDeniedException("Отправитель недоступен"));
    }
    public void scope(Owner actor, Long event) {
        if (event == null) {
            if (!actor.isSuperAdmin()) throw new AccessDeniedException("Общая рассылка недоступна");
        } else {
            access.assertCanManageTournament(actor, event);
        }
    }
    public boolean enabled() { return campaigns.enabled() && api.available(); }
    public boolean ready(Long event) { return enabled() && (!pilot.pilot() || event!=null && pilot.allowsEvent(event)); }
    public void requireEnabled(Long event) {
        if (!ready(event)) throw new AccountException(HttpStatus.CONFLICT, "TELEGRAM_CAMPAIGNS_DISABLED");
    }
    public Optional<Link> self(Owner actor, Long event) {
        if (pilot.pilot() && (event == null || !pilot.allowsEvent(event))) {
            return Optional.empty();
        }
        return Optional.ofNullable(properties.organizerChatId()).filter(chat -> chat > 0)
                .filter(chat -> actor.isSuperAdmin() && Objects.equals(actor.getId(), properties.organizerOwnerId()))
                .flatMap(connections::byUser).filter(connection -> pilot.allowsPlayer(connection.playerId()))
                .filter(connection -> event == null || pilot.allowsEvent(event))
                .flatMap(connection -> audience.player(connection.playerId()))
                .filter(Player::active).filter(player -> !player.guest())
                .filter(player -> connections.preference(player.id()) != ContactPreference.WHATSAPP)
                .flatMap(player -> store.connection(player.id()));
    }

    public Optional<String> reason(Header campaign, StoredRecipient recipient) {
        if (Texts.fromStored(campaign.texts()).localized() && recipient.text().isBlank()) {
            return Optional.of("TRANSLATION_MISSING");
        }
        var owner = activeOwner(campaign.ownerId());
        if (owner.isEmpty()) {
            return Optional.of("ACCESS_CHANGED");
        }
        var actor = owner.orElseThrow();
        Long tournamentId = campaign.tournamentId();
        long playerId = recipient.playerId();
        try {
            scope(actor, tournamentId);
        } catch (AccessDeniedException | ResourceNotFoundException exception) {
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
        if (connections.preference(playerId) == ContactPreference.WHATSAPP) {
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

    private Optional<Owner> activeOwner(long id) {
        return owners.findById(id).filter(OwnerAccount::isActive).map(principals::toPrincipal);
    }
}
