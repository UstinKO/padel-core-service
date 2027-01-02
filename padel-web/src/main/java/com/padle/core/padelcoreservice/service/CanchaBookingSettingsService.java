package com.padle.core.padelcoreservice.service;

import com.padle.core.application.registration.CanchaBookingEditor;
import com.padle.core.application.registration.IndividualEnrollment;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Input;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.Publication;
import com.padle.core.padelcoreservice.dto.CanchaBookingSettings.View;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.CanchaBookingMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminBookingSettings;
import com.padle.core.web.admin.AdminTournamentAccess;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class CanchaBookingSettingsService implements AdminBookingSettings {
    private final CanchaBookingEditor editor;
    private final CanchaBookingMapper mapper;
    private final AdminTournamentAccess access;

    public View read(long eventId, Owner actor) {
        return view(() -> editor.read(eventId, new Manager(actor, access)));
    }

    public View preview(long eventId, Input input, Owner actor) {
        return view(() -> editor.preview(eventId, mapper.command(input), new Manager(actor, access)));
    }

    public View save(long eventId, Input input, Owner actor) {
        return view(() -> editor.save(eventId, mapper.command(input), new Manager(actor, access)));
    }

    public View publish(long eventId, Publication input, Owner actor) {
        return view(() -> editor.publish(eventId, mapper.command(input), new Manager(actor, access)));
    }

    public void copy(long sourceId, long targetId, Owner actor) {
        try {
            editor.copy(sourceId, targetId, new Manager(actor, access));
        } catch (IndividualEnrollment.Missing missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        }
    }

    public void assertCopySource(long sourceId, Owner actor) {
        try {
            editor.assertCopySource(sourceId, new Manager(actor, access));
        } catch (IndividualEnrollment.Missing missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        }
    }

    private View view(Supplier<CanchaBookingEditor.View> operation) {
        try {
            return mapper.view(operation.get());
        } catch (IndividualEnrollment.Missing missing) {
            throw new ResourceNotFoundException(missing.getMessage());
        }
    }

    private record Manager(Owner owner, AdminTournamentAccess access) implements CanchaBookingEditor.Manager {
        public long id() { return owner.getId(); }

        public void requireSettings() {
            if (owner == null || owner.isAdminRole()) { throw new AccessDeniedException("Forbidden"); }
        }

        public void requireAccess(long eventId) {
            access.assertCanManageTournament(owner, eventId);
        }

        public void requireAccess(TournamentCard event) {
            if (!access.canManage(owner, event.ownerId(), event.fields().clubId())) {
                throw new AccessDeniedException("Forbidden");
            }
        }
    }
}
