package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.PartnerRegistrationDto;
import com.padle.core.application.registration.PairBookingTerms;
import com.padle.core.web.player.PairTermsActions;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface PairTermsWebMapper {
    PairTermsActions.Offer offer(PairBookingTerms.Offer offer);

    PairTermsActions.BookingTerms bookingTerms(PairBookingTerms.BookingTerms terms);

    PairTermsActions.Cancellation cancellation(PairBookingTerms.Cancellation cancellation);

    @Mapping(target = "email", ignore = true)
    @Mapping(target = "telegramUsername", ignore = true)
    @Mapping(target = "isExistingUser", ignore = true)
    @Mapping(target = "pairTermsToken", ignore = true)
    PartnerRegistrationDto candidate(PairTermsActions.Candidate candidate);
}
