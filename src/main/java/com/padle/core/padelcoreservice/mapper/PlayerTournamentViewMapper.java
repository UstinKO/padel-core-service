package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.tournament.PlayerTournamentReads.TournamentSnapshot;
import com.padle.core.application.tournament.TournamentListDetails.Details;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.service.contact.OrganizerContacts;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface PlayerTournamentViewMapper {

    @Mapping(target = "id", source = "snapshot.id")
    @Mapping(target = "clubNombre", source = "details.clubNombre")
    @Mapping(target = "clubDireccion", source = "details.clubDireccion")
    @Mapping(target = "inscritosActuales", source = "details.inscritosActuales")
    @Mapping(target = "waitlistCount", source = "details.waitlistCount")
    @Mapping(target = "organizerContact", ignore = true)
    @Mapping(target = "disponibles", ignore = true)
    @Mapping(target = "canchaBookingCopySourceId", ignore = true)
    @Mapping(target = "mostrarParticipantes", ignore = true)
    TournamentDto toDto(TournamentSnapshot snapshot, Details details);

    @AfterMapping
    default void prepareOrganizerContact(TournamentSnapshot source, @MappingTarget TournamentDto target) {
        var contact = OrganizerContacts.input(target);
        target.setOrganizerContact(contact);
        target.setOrganizerContactOriginal(source.organizerContactOriginal() == null
                ? source.contactoOrganizador() : source.organizerContactOriginal());
        if (contact.valid()) {
            target.setOrganizerName(contact.name());
            target.setOrganizerPhone(contact.phone());
            target.setOrganizerCountry(contact.country());
        }
    }
}
