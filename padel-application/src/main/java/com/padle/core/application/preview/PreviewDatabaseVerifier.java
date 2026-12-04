package com.padle.core.application.preview;

import java.util.UUID;

public interface PreviewDatabaseVerifier {
    void verify(UUID expectedInstanceId);
}
