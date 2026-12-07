package com.padle.core.application.preview;

import java.util.Optional;
import java.util.UUID;

public interface PreviewFixtureState {
    Optional<String> read(UUID instanceId);

    Optional<String> readPlayoff(UUID instanceId);

    /** Блокирует управляющую строку и возвращает пустую строку до первой подготовки. */
    String lock(UUID instanceId);

    void lockPlayoff(UUID instanceId);

    void save(UUID instanceId, String json);

    void savePlayoff(UUID instanceId, String json);
}
