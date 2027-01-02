package com.padle.core.padelcoreservice.service;

import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.registration.PairRegistrations;
import com.padle.core.application.registration.PaymentAttendance;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.web.admin.AdminPaymentAttendance;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.Serializable;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@Transactional(readOnly = true)
public class PaymentAttendanceWorkflow implements AdminPaymentAttendance {
    private final PaymentService payments;
    private final PaymentAttendance attendance;

    public PaymentAttendanceWorkflow(PaymentService payments, PaymentAttendance.Conduct conduct, TournamentCardStore tournaments,
                                     PairRegistrations registrations, TeamPlayoffWrites roster) {
        this.payments = payments;
        this.attendance = new PaymentAttendance(id -> List.copyOf(payments.getPaymentManagementData(id)),
                conduct, tournaments, registrations, roster);
    }

    public record Candidate(long registrationId, boolean partnerRow, UUID bookingId,
                            String playerName) implements Serializable, AdminPaymentAttendance.Candidate {
        static Candidate from(PaymentAttendance.Candidate row) {
            return new Candidate(row.registrationId(), row.partnerRow(), row.bookingId(), row.playerName());
        }
    }

    @Transactional
    public List<Candidate> save(long tournamentId, List<PaymentUpdateDto> updates, long ownerId) {
        return inWeb(() -> attendance.save(tournamentId, updates,
                () -> payments.savePaymentManagementData(tournamentId, updates, ownerId)))
                .stream().map(Candidate::from).toList();
    }

    @Transactional
    public List<Candidate> saveAndInclude(long tournamentId, List<PaymentUpdateDto> updates, long ownerId,
                                          long registrationId) {
        return inWeb(() -> attendance.saveAndInclude(tournamentId, updates,
                () -> payments.savePaymentManagementData(tournamentId, updates, ownerId), registrationId))
                .stream().map(Candidate::from).toList();
    }

    @Transactional
    public void markArrived(long tournamentId, List<Arrival> arrivals) {
        inWeb(() -> {
            attendance.markArrived(tournamentId, arrivals);
            return null;
        });
    }

    public void describe(List<PaymentManagementViewDto> rows) {
        var states = attendance.presence(List.copyOf(rows));
        rows.stream().filter(PaymentManagementViewDto::isMainRow)
                .filter(row -> states.containsKey(row.getPairGroupId()))
                .forEach(row -> row.setPairPresence(states.get(row.getPairGroupId())));
    }

    private static <T> T inWeb(Supplier<T> command) {
        try {
            return command.get();
        } catch (PaymentAttendance.Stale failure) {
            throw new InvalidStateException(failure.getMessage());
        } catch (PaymentAttendance.Missing failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        }
    }
}
