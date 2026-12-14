package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.americano.PlayoffOpponentSources;
import com.padle.core.web.live.PublicLiveDtos.Playoff;
import com.padle.core.padelcoreservice.dto.live.TelevisionSnapshot;
import com.padle.core.application.tournament.TournamentCard;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface TelevisionMapper {
    @Mapping(target = "category", source = "event.fields.categoriaNivel")
    @Mapping(target = "gender", source = "event.fields.generoFormato")
    @Mapping(target = "pollSeconds", constant = "10")
    TelevisionSnapshot snapshot(TournamentCard event, Playoff live, int courts, PlayoffOpponentSources bracket);
}
