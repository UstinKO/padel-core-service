package com.padle.core.web.registration;

import com.padle.core.application.registration.CanchaBookingPricing.Channel;
import com.padle.core.application.registration.CanchaBookingPricing.Quote;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.model.Owner;

public interface IndividualRegistrations {
    TournamentRegistrationDto register(long tournamentId, long playerId);
    TournamentRegistrationDto register(long tournamentId, long playerId, Channel channel, Quote quote);
    void promote(TournamentCard event);
    void moveToWaitlist(TournamentCard event, View row);
    void moveToMain(TournamentCard event, View row);
    void cancelByPlayer(TournamentCard event, View row, long playerId, String reason, Long expectedVersion);
    void withdraw(TournamentCard event, View row, long actorId, String reason);
    void deactivate(TournamentCard event, View row);
    void removeByOrganizer(TournamentCard event, View row, Owner owner, String comment);
}
