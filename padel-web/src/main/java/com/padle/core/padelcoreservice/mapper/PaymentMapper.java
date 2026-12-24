package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.Payments.Entry;
import com.padle.core.padelcoreservice.dto.PaymentDto;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface PaymentMapper {

    @Mapping(target = ".", source = "details")
    PaymentDto toDto(Entry payment);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "playerPlayingSide", source = "playingSide")
    void participantSide(Profile player, @MappingTarget PaymentManagementViewDto target);
}
