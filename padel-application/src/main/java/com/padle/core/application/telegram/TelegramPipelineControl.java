package com.padle.core.application.telegram;

/** Состояние приёма задач через Telegram. */
public interface TelegramPipelineControl {

    boolean isPaused();

    /** Переключает паузу, записывает автора и возвращает новое состояние. */
    boolean togglePaused(String updatedBy);
}
