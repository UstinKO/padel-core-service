package com.padle.core.web.clubs;

import com.padle.core.application.clubs.ClubProfile;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ClubPageMapper {
    @Mapping(target = "nombre", source = "fields.name")
    @Mapping(target = "direccion", source = "fields.address")
    @Mapping(target = "zonaCiudad", source = "fields.city")
    @Mapping(target = "telefonoContacto", source = "fields.phone")
    @Mapping(target = "emailContacto", source = "fields.email")
    @Mapping(target = "descripcion", source = "fields.description")
    @Mapping(target = "websiteUrl", source = "fields.websiteUrl")
    @Mapping(target = "mapaUrl", source = "fields.mapUrl")
    ClubPage toPage(ClubProfile profile);
}
