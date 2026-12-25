package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.registration.CanchaBookingEditor;
import com.padle.core.application.registration.CanchaSiteBookings;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings;
import com.padle.core.web.registration.CanchaSiteBooking;
import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface CanchaBookingMapper {
    CanchaBookingEditor.Input command(CanchaBookingSettings.Input input);
    CanchaBookingEditor.Publication command(CanchaBookingSettings.Publication input);
    CanchaBookingSettings.View view(CanchaBookingEditor.View input);
    CanchaSiteBooking.View view(CanchaSiteBookings.View input);
    CanchaSiteBooking.Review review(CanchaSiteBookings.Review input);
    CanchaSiteBooking.Confirmed confirmed(CanchaSiteBookings.Confirmed input);
    CanchaSiteBooking.SavedPrice price(CanchaSiteBookings.SavedPrice input);
}
