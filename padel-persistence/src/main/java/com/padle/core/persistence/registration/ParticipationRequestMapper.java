package com.padle.core.persistence.registration;

import com.padle.core.application.registration.ParticipationRequestStore.Request;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface ParticipationRequestMapper {
    @Mapping(target = "registrationId", source = "registration.id")
    Request toRequest(ParticipationRequest entity);
}
