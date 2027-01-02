package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubAdministration.Rejected;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import org.springframework.security.access.AccessDeniedException;

import java.util.function.Supplier;

final class ClubFailures {
    private ClubFailures() {}

    static <T> T read(Supplier<T> action) {
        try {
            return action.get();
        } catch (Rejected failure) {
            throw switch (failure.reason()) {
                case MISSING -> new ResourceNotFoundException(failure.getMessage());
                case FORBIDDEN -> new AccessDeniedException(failure.getMessage());
                case IN_USE -> new InvalidStateException(failure.getMessage());
            };
        }
    }

    static void run(Runnable action) {
        read(() -> {
            action.run();
            return null;
        });
    }
}
