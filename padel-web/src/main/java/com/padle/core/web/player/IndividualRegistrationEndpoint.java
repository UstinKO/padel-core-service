package com.padle.core.web.player;

import org.springframework.http.ResponseEntity;

public interface IndividualRegistrationEndpoint {
    ResponseEntity<?> register(long tournamentId, Object principal);
}
