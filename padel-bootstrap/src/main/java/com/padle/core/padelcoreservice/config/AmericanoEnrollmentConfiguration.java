package com.padle.core.padelcoreservice.config;

import com.padle.core.application.clubs.InternalClubReadPort;
import com.padle.core.application.conduct.americano.AmericanoEnrollment;
import com.padle.core.application.registration.CancellationHistory.Candidate;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.integrations.notification.AmericanoEnrollmentMail;
import com.padle.core.padelcoreservice.service.EmailService;
import com.padle.core.padelcoreservice.service.cancellation.RegistrationCancellationService;
import com.padle.core.padelcoreservice.util.AfterCommit;
import com.padle.core.web.conduct.americano.AmericanoCancellation;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

@Configuration(proxyBeanMethods = false)
@Import(AmericanoEnrollment.class)
class AmericanoEnrollmentConfiguration {
    @Bean
    AmericanoEnrollmentMail americanoEnrollmentMail(InternalClubReadPort clubs, EmailService mail) {
        return new AmericanoEnrollmentMail(clubs, mail, AfterCommit::run);
    }

    @Bean
    AmericanoCancellation americanoCancellation(RegistrationCancellationService cancellations) {
        return (registration, owner, reason) -> cancellations.cancel(List.of(Candidate.from(registration)),
                cancellations.organizer(owner, Scope.PARTICIPANT, reason), reason);
    }
}
