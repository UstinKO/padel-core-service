package com.padle.core.web.player;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class IndividualRegistrationController {
    private final IndividualRegistrationEndpoint registration;

    public IndividualRegistrationController(IndividualRegistrationEndpoint registration) {
        this.registration = registration;
    }

    @PostMapping("/players/tournaments/{tournamentId}/register")
    public ResponseEntity<?> register(@PathVariable long tournamentId, @AuthenticationPrincipal Object principal) {
        return registration.register(tournamentId, principal);
    }
}
