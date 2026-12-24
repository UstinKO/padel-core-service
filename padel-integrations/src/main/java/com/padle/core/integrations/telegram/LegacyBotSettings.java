package com.padle.core.integrations.telegram;

public interface LegacyBotSettings {
    boolean isEnabled();
    String getBotToken();
    String getChatId();
    Integer getThreadId();
}
