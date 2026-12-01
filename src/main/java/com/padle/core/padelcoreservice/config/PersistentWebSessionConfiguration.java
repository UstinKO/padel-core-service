package com.padle.core.padelcoreservice.config;

import java.time.Clock;
import javax.sql.DataSource;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.session.jdbc.config.annotation.web.http.EnableJdbcHttpSession;
import org.springframework.session.web.http.CookieSerializer;
import com.padle.core.padelcoreservice.security.AdminSessionCookieSerializer;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.security.persistent-web-sessions", havingValue = "true")
@EnableJdbcHttpSession
public class PersistentWebSessionConfiguration {
    @Bean
    public TransactionOperations springSessionTransactionOperations(DataSource dataSource) {
        var transactions = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transactions;
    }

    @Bean
    public Clock adminSessionClock() {
        return Clock.systemUTC();
    }

    @Bean
    public CookieSerializer cookieSerializer(Clock adminSessionClock) {
        return new AdminSessionCookieSerializer(adminSessionClock);
    }
}
