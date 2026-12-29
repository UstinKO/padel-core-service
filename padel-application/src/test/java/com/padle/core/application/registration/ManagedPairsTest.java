package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.tournament.Nivel;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.assertj.core.api.Assertions.assertThat;

class ManagedPairsTest {
    private final Profile a = player(1L);
    private final Profile b = player(2L);
    private final UUID booking = UUID.randomUUID();

    private static Profile player(long id) {
        return new Profile(id, "Игрок", Long.toString(id), null, null, null, Nivel.C7,
                "ru", false, null, true, true, null, null, null);
    }

    private PairRegistration member(Profile player, Profile partner, RegistrationStatus status) {
        return PairRegistration.builder().id(player.id()).player(player).partner(partner).status(status)
                .isDoubleRegistration(true).pairBookingId(booking).build();
    }

    @ParameterizedTest
    @EnumSource(RegistrationStatus.class)
    void onlyConfirmedAndWaitingPairsCanBeChanged(RegistrationStatus status) {
        assertThat(ManagedPairs.matches(member(a, b, status), member(b, a, status)))
                .isEqualTo(status == RegistrationStatus.CONFIRMED || status == RegistrationStatus.WAITLIST);
    }

    @Test
    void compositionRequiresMutualLinksAndOneActiveBooking() {
        var first = member(a, b, RegistrationStatus.CONFIRMED);
        var second = member(b, a, RegistrationStatus.CONFIRMED);
        second.setPartner(player(3));
        assertThat(ManagedPairs.matches(first, second)).isFalse();
        second.setPartner(a);
        second.setPairBookingId(UUID.randomUUID());
        assertThat(ManagedPairs.matches(first, second)).isFalse();
        second.setPairBookingId(booking);
        first.setIsActive(false);
        assertThat(ManagedPairs.matches(first, second)).isFalse();
    }
}
