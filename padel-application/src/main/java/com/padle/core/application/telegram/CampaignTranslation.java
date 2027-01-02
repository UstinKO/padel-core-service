package com.padle.core.application.telegram;

public interface CampaignTranslation {
    record Translation(String sourceLanguage, String es, String ru, String en) { }
    enum Error { UNAVAILABLE, FAILED }

    class Failure extends RuntimeException {
        private final Error error;
        public Failure(Error error) {
            super("TELEGRAM_TRANSLATION_" + error.name());
            this.error = error;
        }
        public Error error() { return error; }
    }

    Translation translate(String source);
}
