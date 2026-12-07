package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.SoloRosterPayments;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface SoloRosterPaymentMapper {
    @Mapping(target = "registrationId", source = "registration.id")
    @Mapping(target = "method", source = "paymentMethod")
    @Mapping(target = "active", source = "isActive")
    SoloRosterPayments.Payment snapshot(Payment payment);
}
