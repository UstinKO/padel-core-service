package com.padle.core.integrations.scheduling;

import com.padle.core.application.vouchers.VoucherDispatch;
import org.springframework.scheduling.annotation.Scheduled;

public class VoucherReminderJobs {
    private final VoucherDispatch dispatch;

    public VoucherReminderJobs(VoucherDispatch dispatch) {
        this.dispatch = dispatch;
    }

    @Scheduled(fixedDelay = 300_000)
    public void remind() {
        dispatch.scheduled();
    }
}
