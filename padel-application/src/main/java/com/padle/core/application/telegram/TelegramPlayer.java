package com.padle.core.application.telegram;

import java.util.Locale;

public record TelegramPlayer(long id, String name, boolean active, boolean guest, Locale locale) {}
