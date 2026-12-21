package com.padle.core.web.consent;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public interface MarketingConsentRevocation {
    void revoke(HttpServletRequest request, HttpServletResponse response);
}
