package com.padle.core.web.player;

import com.padle.core.application.registration.ParticipationFailure;
import com.padle.core.padelcoreservice.exception.AccountException;
import org.springframework.http.HttpStatus;

import java.util.function.Supplier;

public final class ParticipationFailures {
    private ParticipationFailures() {}

    public static <T> T inWeb(Supplier<T> command) {
        try {
            return command.get();
        } catch (ParticipationFailure failure) {
            var status = switch (failure.reason()) {
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> HttpStatus.CONFLICT;
            };
            throw new AccountException(status, failure.getMessage());
        }
    }

    public static void inWeb(Runnable command) {
        inWeb(() -> {
            command.run();
            return null;
        });
    }
}
