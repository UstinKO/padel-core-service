package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueOperations;
import com.padle.core.application.league.LeagueOperationsStore;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

@Component
public class LeagueOperationsJob {
    private final LeagueOperations operations;
    private final LeagueOperationsStore store;
    private final LeagueOperationMessages messages;
    private final LeagueTelegramSender sender;

    public LeagueOperationsJob(LeagueOperations operations, LeagueOperationsStore store,
                               LeagueOperationMessages messages, LeagueTelegramSender sender) {
        this.operations=operations;
        this.store=store;
        this.messages=messages;
        this.sender=sender;
    }

    @Scheduled(fixedDelay=5000)
    public void bookings() {
        if (!operations.enabled() || !sender.available()) return;
        var now=Instant.now();
        for (int index=0; index<10; index++) {
            if (!operations.closeNext(now)) break;
        }
        for (int index=0; index<10; index++) {
            if (!operations.openNext(now)) break;
        }
        store.recoverMessages(now.minus(2,ChronoUnit.MINUTES));
        for (int index=0;index<10;index++) {
            var item=store.claim().orElse(null);
            if(item==null) return;
            var id=item.action();
            var buttons=id==null ? List.<List<Button>>of() : List.of(List.of(
                    Button.action(messages.text("join"),"lo:j:"+id),
                    Button.action(messages.text("cancel"),"lo:x:"+id)));
            var result=sender.sendOperation(item,buttons);
            store.finishMessage(item.key(),item.version(),result.state(),result.messageId());
        }
    }

    @Scheduled(fixedDelay=60000)
    public void reports() {
        if (sender.available()) operations.queueReports(Instant.now());
    }
}
