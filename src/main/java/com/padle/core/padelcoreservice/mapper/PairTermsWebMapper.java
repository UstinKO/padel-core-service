package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.padelcoreservice.service.PairTermsService;
import com.padle.core.web.player.PairTermsActions;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface PairTermsWebMapper {
    PairTermsActions.Offer offer(PairTermsService.Offer offer);

    PairTermsActions.BookingTerms bookingTerms(PairTermsService.BookingTerms terms);

    PairTermsActions.Cancellation cancellation(PairTermsService.Cancellation cancellation);

    @Mapping(target = "email", ignore = true)
    @Mapping(target = "telegramUsername", ignore = true)
    @Mapping(target = "isExistingUser", ignore = true)
    @Mapping(target = "pairTermsToken", ignore = true)
    PartnerRegistrationDto candidate(PairTermsActions.Candidate candidate);
}
