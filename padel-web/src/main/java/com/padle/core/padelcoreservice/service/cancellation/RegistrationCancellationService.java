package com.padle.core.padelcoreservice.service.cancellation;

import com.padle.core.application.registration.CancellationContext;
import com.padle.core.application.registration.CancellationHistory.ActorKind;
import com.padle.core.application.registration.CancellationHistory.Entry;
import com.padle.core.application.registration.CancellationHistory.Scope;
import com.padle.core.application.registration.CanchaBookingLifecycle;
import com.padle.core.application.registration.PairBookingTerms.Cancellation;
import com.padle.core.application.registration.RegistrationCancellationHistory;
import com.padle.core.application.registration.RegistrationCancellations;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.mapper.CancellationHistoryMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminTournamentAccess;
import java.util.Collection;
import java.util.List;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
@Transactional(readOnly = true)
public class RegistrationCancellationService extends RegistrationCancellations {
    private final RegistrationCancellationHistory history;
    private final AdminTournamentAccess access;
    private final MessageSource messages;

    public RegistrationCancellationService(CanchaBookingLifecycle prices, RegistrationCancellationHistory history,
            TournamentRegistrations registrations, CancellationHistoryMapper mapper, AdminTournamentAccess access,
            ObjectMapper json, MessageSource messages) {
        super(prices, history, registrations, new Receipts() {
            @Override
            public String encode(Cancellation quote) {
                return json.writeValueAsString(mapper.receipt(quote, ""));
            }

            @Override
            public Cancellation decode(String body, String token) {
                return mapper.receipt(json.readValue(body, Cancellation.class), token);
            }
        });
        this.history = history;
        this.access = access;
        this.messages = messages;
    }

    @Timed(name = "registration.cancellation.history.time", tags = {"operation=player"})
    public List<Entry> forPlayer(Long playerId, Collection<Long> eventIds) {
        if (playerId == null) {
            throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        }
        return history.forPlayer(playerId, eventIds);
    }

    @Timed(name = "registration.cancellation.history.time", tags = {"operation=manager"})
    public List<Entry> forManager(Owner owner, long tournamentId) {
        if (owner == null) throw new AccessDeniedException("CANCELLATION_HISTORY_FORBIDDEN");
        access.assertCanManageTournament(owner, tournamentId);
        return history.forManager(tournamentId);
    }

    public CancellationContext organizer(Owner owner, Scope scope, String comment) {
        try {
            return CancellationContext.organizer(owner == null ? ActorKind.UNKNOWN : ActorKind.OWNER,
                    owner == null ? null : owner.getId(), scope, comment);
        } catch (IllegalArgumentException exception) {
            throw new TournamentRegistrationException(messages.getMessage(
                    "registration.cancellation.comment.invalid", null, LocaleContextHolder.getLocale()));
        }
    }

}
