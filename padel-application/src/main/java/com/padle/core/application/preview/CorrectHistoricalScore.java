package com.padle.core.application.preview;

public interface CorrectHistoricalScore {
    class UnknownMatch extends RuntimeException {
        public UnknownMatch() { super("Матч отсутствует в проверенной истории"); }
    }
    class InvalidScore extends RuntimeException {
        public InvalidScore() { super("Недопустимый счёт"); }
    }

    void correctScore(String matchKey, int left, int right, String reason);
}
