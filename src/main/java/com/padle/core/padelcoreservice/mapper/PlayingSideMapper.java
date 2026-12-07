package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.PlayingSideDtos;
import com.padle.core.application.identity.PlayerSidePreferences.State;
import com.padle.core.application.identity.PlayerSidePreferences.Participant;
import com.padle.core.application.tournament.Nivel;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", imports = Nivel.class)
public interface PlayingSideMapper {
    PlayingSideDtos.Participant participant(Participant player);

    @Mapping(target = "ask", source = "ask")
    @Mapping(target = "levelMissing", expression = "java(player.nivelJugador() == null || player.nivelJugador() == Nivel.SIN_ESPECIFICAR)")
    PlayingSideDtos.State state(State player, boolean ask);
}
