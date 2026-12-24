package com.padle.core.padelcoreservice.preview;

import com.padle.core.persistence.preview.JdbcPreviewDatabaseVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PreviewMigrationBoundaryTest {
    @Test
    void wrongMarkerPreventsMigrationInitialization() throws Exception {
        verifyBoundary(1, false);
    }

    @Test
    void correctMarkerAllowsMigrationInitialization() throws Exception {
        verifyBoundary(1, true);
    }

    @Test
    void missingMarkerPreventsMigrationInitialization() throws Exception {
        verifyBoundary(0, false);
    }

    @Test
    void multipleMarkersPreventMigrationInitialization() throws Exception {
        verifyBoundary(2, true);
    }

    private void verifyBoundary(int rowsFound, boolean firstMatches) throws Exception {
        boolean valid = rowsFound == 1 && firstMatches;
        var marker = UUID.randomUUID();
        var source = mock(DataSource.class);
        var connection = mock(Connection.class);
        var statement = mock(PreparedStatement.class);
        var rows = mock(ResultSet.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(rows);
        when(rows.next()).thenReturn(rowsFound > 0, rowsFound > 1, false);
        when(rows.getObject(1)).thenReturn(firstMatches ? marker : UUID.randomUUID());
        var migrated = new AtomicBoolean();
        new ApplicationContextRunner()
                .withUserConfiguration(PreviewConfiguration.class, JdbcPreviewDatabaseVerifier.class)
                .withPropertyValues("spring.profiles.active=preview", "app.preview.instance-id=" + marker)
                .withBean(DataSource.class, () -> source)
                .withBean(PreviewFixtureService.class, () -> mock(PreviewFixtureService.class))
                .withBean("liquibase", InitializingBean.class, () -> () -> migrated.set(true))
                .run(context -> {
                    assertThat(migrated.get()).isEqualTo(valid);
                    if (valid) {
                        assertThat(context).hasNotFailed();
                    } else {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).hasRootCauseMessage("Маркер базы preview не совпадает");
                    }
                });
    }
}
