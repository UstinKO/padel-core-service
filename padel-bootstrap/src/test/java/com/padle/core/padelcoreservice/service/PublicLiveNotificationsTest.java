package com.padle.core.padelcoreservice.service;

import com.padle.core.web.live.PublicLiveDtos.Invalidation;
import com.padle.core.web.live.PublicLiveTopic;
import com.padle.core.application.conduct.live.PublicLiveData;
import com.padle.core.application.conduct.live.PublicLiveData.Event;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.conduct.KingOfCourtInstances;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.Optional;
import static org.mockito.Mockito.*;

class PublicLiveNotificationsTest {
    private final PublicLiveData data = mock(PublicLiveData.class);
    private final SimpMessagingTemplate broker=mock(SimpMessagingTemplate.class);
    private final KingOfCourtInstances kings = mock(KingOfCourtInstances.class);
    private final PublicLiveNotifications notifications = new PublicLiveNotifications(kings, data, new PublicLiveTopic(broker));
    private final TransactionTemplate transaction=new TransactionTemplate(new TestTransactionManager());

    @Test void oneSafeInvalidationAfterCommitEvenWithSeveralMutationPaths() {
        when(data.event(42L)).thenReturn(Optional.of(event(42L, TournamentType.KING_OF_COURT)));
        when(kings.tournamentId(19L)).thenReturn(Optional.of(42L));
        transaction.executeWithoutResult(status -> {
            notifications.kingChanged(19);
            notifications.changed(42);
            verifyNoInteractions(broker);
        });
        verify(broker).convertAndSend("/topic/public/live/42",new Invalidation(42,"CHANGED"));
        verifyNoMoreInteractions(broker);
        transaction.executeWithoutResult(status -> notifications.changed(42));
        verify(broker,times(2)).convertAndSend("/topic/public/live/42",new Invalidation(42,"CHANGED"));
    }

    @Test void rollbackAndIndividualAmericanoDoNotPublish() {
        when(data.event(42L)).thenReturn(Optional.of(event(42L, TournamentType.KING_OF_COURT)));
        transaction.executeWithoutResult(status -> { notifications.changed(42); status.setRollbackOnly(); });
        when(data.event(43L)).thenReturn(Optional.of(event(43L, TournamentType.AMERICANO)));
        transaction.executeWithoutResult(status -> notifications.changed(43));
        verifyNoInteractions(broker);
    }

    private Event event(long id, TournamentType type) {
        return new Event(id, "Турнир", type, Modalidad.INDIVIDUAL, TournamentStatus.REGISTRO_ABIERTO, true, false);
    }

    private static class TestTransactionManager extends AbstractPlatformTransactionManager {
        @Override protected Object doGetTransaction() { return new Object(); }
        @Override protected void doBegin(Object transaction, TransactionDefinition definition) {}
        @Override protected void doCommit(DefaultTransactionStatus status) {}
        @Override protected void doRollback(DefaultTransactionStatus status) {}
    }
}
