package com.padle.core.application.conduct.bracket;

import java.time.LocalDateTime;

public record ClassicMatchData(
        Long id, Long tournamentId, Integer ronda, Integer partidoNumero, MatchType tipo,
        Long player1Id, Long player2Id, Long player3Id, Long player4Id, String equipo1Nombre, String equipo2Nombre,
        Integer set1Equipo1, Integer set1Equipo2, Integer set2Equipo1, Integer set2Equipo2,
        Integer set3Equipo1, Integer set3Equipo2, Integer superSetEquipo1, Integer superSetEquipo2,
        Long ganadorId, Long perdedorId, Integer puntosEquipo1, Integer puntosEquipo2, MatchStatus estado,
        LocalDateTime fechaProgramada, LocalDateTime fechaInicio, LocalDateTime fechaFin,
        String cancha, String arbitro, String observaciones
) {
}
