package com.padle.core.application.preview;

import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentType;

public interface PreviewFixtureStorage {
    record Player(String firstName, String lastName, String email, String passwordHash, String phone) { }

    long createPreviewOwner(String passwordHash);

    long createPreviewClub(long ownerId);

    long createPilotClub(String name);

    long createPilotManager(String email, long clubId, String passwordHash);

    long createPlayer(Player player);

    long createPreviewEvent(long clubId, long ownerId, String name, TournamentType type, Modalidad mode);

    long createPilotEvent(long clubId, long ownerId, String name, int capacity);

    long createRegistration(long eventId, long playerId, RegistrationStatus status, boolean paired);

    void linkPair(long firstRegistrationId, long secondRegistrationId, long firstPlayerId, long secondPlayerId);

    void deleteEventPaymentAndMarketingData(long eventId);
}
