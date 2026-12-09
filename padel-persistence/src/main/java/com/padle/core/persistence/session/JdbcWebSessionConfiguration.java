package com.padle.core.persistence.session;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.jdbc.config.annotation.web.http.EnableJdbcHttpSession;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.security.persistent-web-sessions", havingValue = "true")
@EnableJdbcHttpSession
public class JdbcWebSessionConfiguration {
    @Bean
    public TransactionOperations springSessionTransactionOperations(PlatformTransactionManager transactionManager) {
        // Тот же менеджер приостанавливает привязанные к потоку EntityManager и JDBC connection.
        var transactions = new TransactionTemplate(transactionManager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactions;
    }
}
