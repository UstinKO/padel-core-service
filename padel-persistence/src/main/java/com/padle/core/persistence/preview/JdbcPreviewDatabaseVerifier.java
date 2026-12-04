package com.padle.core.persistence.preview;

import com.padle.core.application.preview.PreviewDatabaseVerifier;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.UUID;

@Component
@Profile("preview")
@RequiredArgsConstructor
public class JdbcPreviewDatabaseVerifier implements PreviewDatabaseVerifier {
    private final DataSource source;

    @Override
    public void verify(UUID expectedInstanceId) {
        try (var connection = source.getConnection();
             var statement = connection.prepareStatement("""
                     SELECT instance_id FROM ui_preview.control WHERE current_database()='padel_ui_v2_preview'
                     """);
             var result = statement.executeQuery()) {
            if (!result.next() || !expectedInstanceId.equals(result.getObject(1)) || result.next()) {
                throw new IllegalStateException("Маркер базы preview не совпадает");
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Не удалось проверить маркер базы preview", failure);
        }
    }
}
