package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.CurrencyPaymentBreakdownDto;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import java.util.List;

public interface AdminPayments {
    List<PaymentManagementViewDto> getPaymentManagementData(Long tournamentId);

    List<CurrencyPaymentBreakdownDto> getPaymentMethodBreakdown(List<PaymentManagementViewDto> players);
}
