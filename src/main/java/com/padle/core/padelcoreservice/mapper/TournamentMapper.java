package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentListDetails;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.service.contact.OrganizerContacts;
import org.mapstruct.AfterMapping;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TournamentMapper {

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "clubNombre", source = "clubNombre")
    @Mapping(target = "clubDireccion", source = "clubDireccion")
    @Mapping(target = "inscritosActuales", source = "inscritosActuales")
    @Mapping(target = "waitlistCount", source = "waitlistCount")
    void applyListDetails(TournamentListDetails.Details details, @MappingTarget TournamentDto target);

    @Mapping(target = ".", source = "fields")
    @Mapping(target = ".", source = "fields.contact")
    @Mapping(target = "organizerContact", ignore = true)
    TournamentDto toDto(TournamentCard tournament);

    @AfterMapping
    default void prepareOrganizerContact(TournamentCard source, @MappingTarget TournamentDto target) {
        var stored = source.fields().contact();
        var contact = OrganizerContacts.resolve(stored);
        target.setOrganizerContact(contact);
        target.setOrganizerContactOriginal(stored.organizerContactOriginal() == null
                ? stored.contactoOrganizador() : stored.organizerContactOriginal());
        if (contact.valid()) {
            target.setOrganizerName(contact.name());
            target.setOrganizerPhone(contact.phone());
            target.setOrganizerCountry(contact.country());
        }
    }
}
