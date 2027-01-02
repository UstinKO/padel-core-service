package com.padle.core.application.registration;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.ParticipationRequestStore;
import com.padle.core.application.registration.ParticipationRequestStore.Request;
import com.padle.core.application.registration.ParticipationRequestStore.Trigger;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.View;
import lombok.RequiredArgsConstructor;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

@RequiredArgsConstructor
public class ParticipationDelivery implements PairTournamentRegistration.Participation, ParticipationReserveRequests {
    public interface Notice {
        void opened(Profile recipient, View row, java.util.UUID requestId, boolean guest);
    }

    private final ParticipationRequestStore requests;
    private final TournamentRegistrations registrations;
    private final PlayerProfiles players;
    private final Notice notice;
    private final boolean responseEmailEnabled;

    public boolean sendsResponseEmail() {
        return responseEmailEnabled;
    }

    public void open(long registrationId, Trigger trigger) {
        var row = registrations.find(registrationId).orElseThrow();
        open(row, trigger, row.pairBookedBy());
    }

    public void open(long registrationId, Trigger trigger, long bookedBy) {
        open(registrations.find(registrationId).orElseThrow(), trigger, bookedBy);
    }

    private void open(View row, Trigger trigger, Long bookedBy) {
        var guest = row.player().isGuestAccount();
        var recipient = guest ? Optional.ofNullable(bookedBy).flatMap(players::findById) : Optional.of(row.player());
        recipient = recipient.filter(Profile::activo).filter(player -> !player.isGuestAccount());
        Long delegateId = guest && recipient.isPresent() ? recipient.orElseThrow().id() : null;
        var opened = requests.open(row.id(), delegateId, trigger, OffsetDateTime.now());
        if (!responseEmailEnabled) {
            return;
        }
        recipient.filter(player -> player.email() != null && !player.email().isBlank())
                .ifPresent(player -> opened.ifPresent(requestId -> notice.opened(player, row, requestId, guest)));
    }

    public void close(long registrationId) {
        requests.close(registrationId, OffsetDateTime.now());
    }

    public Map<Long, Request> current(Collection<Long> registrationIds) {
        return requests.findCurrent(registrationIds).stream()
                .collect(Collectors.toMap(Request::registrationId, Function.identity()));
    }
}
