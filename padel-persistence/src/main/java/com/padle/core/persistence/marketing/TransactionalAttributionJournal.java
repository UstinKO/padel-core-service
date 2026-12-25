package com.padle.core.persistence.marketing;

import com.padle.core.application.marketing.RegistrationAttributionJournal;
import com.padle.core.application.marketing.InternalAttribution;
import com.padle.core.application.registration.RegistrationAttributionSnapshots;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
@RequiredArgsConstructor
@Slf4j
class TransactionalAttributionJournal implements RegistrationAttributionJournal {
    private final RegistrationAttributionSnapshots snapshots;
    private final InternalAttribution attribution;
    private final ObjectProvider<PlatformTransactionManager> transactions;

    @Override
    public void record(long registrationId, Optional<Long> actor, Optional<UUID> visitor, Instant recordedAt) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                save(registrationId, actor, visitor, recordedAt);
            }
        });
    }

    private void save(Long id, Optional<Long> actor, Optional<UUID> visitor, Instant at) {
        var transaction = new TransactionTemplate(transactions.getObject());
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            transaction.executeWithoutResult(status -> snapshot(id, actor.orElse(-1L), visitor.orElse(new UUID(0, 0)), at));
        } catch (DataAccessException | TransactionException error) {
            log.error("Не удалось сохранить внутренний источник регистрации {}", id, error);
        }
    }

    private void snapshot(Long id, Long actor, UUID visitor, Instant at) {
        attribution.bind(visitor, actor);
        snapshots.record(id, actor, visitor, at);
    }
}
