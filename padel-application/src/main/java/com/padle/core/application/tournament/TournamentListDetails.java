package com.padle.core.application.tournament;

import java.util.List;
import java.util.Map;

/** Место проведения и статистика состава для списка турниров, в единицах его модальности. */
public interface TournamentListDetails {
    record Key(Long id, Long clubId, Modalidad modalidad) {}
    record Details(String clubNombre, String clubDireccion, Integer inscritosActuales, Integer waitlistCount) {}

    Map<Long, Details> load(List<Key> tournaments);
}
