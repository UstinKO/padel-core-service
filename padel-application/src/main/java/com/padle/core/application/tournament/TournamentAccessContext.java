package com.padle.core.application.tournament;

/** Данные турнира для проверки прав управляющего. */
public record TournamentAccessContext(Long tournamentId, Long ownerId, Long clubId) {
}
