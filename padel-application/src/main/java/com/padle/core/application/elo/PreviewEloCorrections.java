package com.padle.core.application.elo;

import java.util.Map;

public interface PreviewEloCorrections {
    record Score(int left, int right) { }

    void initialize();

    Map<String, Score> scores();

    void save(String matchKey, int left, int right, String reason);
}
