package com.padle.core.persistence.tournament;

import com.padle.core.application.registration.Payments.Details;
import com.padle.core.application.registration.Payments.Entry;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
interface PaymentStorageMapper {
    @Mapping(target = "registrationId", source = "registration.id")
    @Mapping(target = "tournamentId", source = "registration.tournament.id")
    @Mapping(target = "playerName", source = "registration.player.nombre")
    @Mapping(target = "tournamentName", source = "registration.tournament.nombre")
    @Mapping(target = "active", source = "isActive")
    @Mapping(target = "details", source = "payment")
    Entry toEntry(Payment payment);

    Details toDetails(Payment payment);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "amount", source = "amount")
    @Mapping(target = "currency", source = "currency")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "paymentMethod", source = "paymentMethod")
    @Mapping(target = "paymentDate", source = "paymentDate")
    @Mapping(target = "transactionId", source = "transactionId")
    @Mapping(target = "paymentProvider", source = "paymentProvider")
    @Mapping(target = "notes", source = "notes")
    void apply(Details details, @MappingTarget Payment payment);
}
