package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources;
import com.padle.core.padelcoreservice.dto.live.PublicLiveDtos.Playoff;
import com.padle.core.padelcoreservice.dto.live.TelevisionSnapshot;
import com.padle.core.persistence.tournament.Tournament;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface TelevisionMapper {
    @Mapping(target = "category", source = "event.categoriaNivel")
    @Mapping(target = "gender", source = "event.generoFormato")
    @Mapping(target = "pollSeconds", constant = "10")
    TelevisionSnapshot snapshot(Tournament event, Playoff live, int courts, PlayoffOpponentSources bracket);
}
