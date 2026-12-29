package com.padle.core.application.telegram;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

@FunctionalInterface
public interface LeagueTelegramLinks {
    Stream<List<PlayerTelegramApi.Button>> buttons(Locale locale);
}
