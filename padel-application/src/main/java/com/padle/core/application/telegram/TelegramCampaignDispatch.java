package com.padle.core.application.telegram;

import com.padle.core.application.telegram.TelegramCampaignStore.Dispatch;
import java.util.Optional;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class TelegramCampaignDispatch {
    private final TelegramCampaignStore store;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramDeliveryStore outcomes;
    public interface Audience {
        boolean enabled();
        Optional<String> reason(TelegramCampaignStore.Header campaign, TelegramCampaignStore.StoredRecipient recipient);
    }
    private final Audience guard;
    private final PlayerTelegramDelivery delivery;

    @Transactional
    public void send(Dispatch dispatch) {
        connections.guardConnections();
        var header = store.find(dispatch.campaignId()).orElseThrow();
        var row = store.rows(header.id()).stream().filter(r -> r.playerId()==dispatch.playerId()).findFirst().orElseThrow();
        if (!row.state().equals("IN_FLIGHT") || row.attempt()!=dispatch.attempt()) return;
        var reason = guard.reason(header,row);
        if (!guard.enabled() || reason.isPresent()) {
            store.result(header.id(),row.playerId(),"SKIPPED",reason.orElse("DISABLED"));
        } else {
            delivery.sendOnce(dispatch.key(),header.tournamentId(),null,row.chatId(),row.text().isEmpty() ? header.text() : row.text(),List.of());
            var result = outcomes.deliveryResult(dispatch.key()).orElseGet(() -> new PlayerTelegramDeliveryStore.Outcome("FAILED", null));
            store.result(header.id(),row.playerId(),result.state(),result.state().equals("FAILED") ? "PROVIDER_REJECTED" : result.state());
        }
        store.finishCampaigns();
    }
}
