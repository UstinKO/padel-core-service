package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;

import java.util.function.Supplier;

public final class ConductCommandErrors {
    private ConductCommandErrors() {
    }

    public static <T> T translate(Supplier<T> command) {
        try {
            return command.get();
        } catch (ConductCommandFailure failure) {
            if (failure.missing()) {
                throw new ResourceNotFoundException(failure.getMessage());
            }
            throw new InvalidStateException(failure.getMessage(), failure);
        }
    }

    public static void translate(Runnable command) {
        translate(() -> {
            command.run();
            return Boolean.TRUE;
        });
    }
}
