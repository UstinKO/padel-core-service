package com.padle.core.application.tournament;

import com.padle.core.application.registration.PairRosterChanges;
import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
@Transactional
public class TournamentEditing {
    private final TournamentCardStore cards;
    private final PairRosterChanges roster;

    public static void requireStartDate(LocalDate date, LocalDate today) {
        if (date.isBefore(today)) throw new IllegalArgumentException("Tournament start date cannot be in the past");
    }

    public Optional<TournamentCard> update(long id, Modalidad modality, Integer capacity,
            Consumer<TournamentCard> authorize, Supplier<RuntimeException> capacityError,
            Function<TournamentCard, TournamentCard.Fields> fieldsFromForm) {
        return cards.lock(id).map(current -> {
            authorize.accept(current);
            TournamentAdministration.assertEditable(current.fields().estado());
            int previousCapacity = current.fields().cupoMax();
            if (modality == Modalidad.DOBLES && capacity < previousCapacity && capacity < cards.occupiedPairCount(id)) {
                throw capacityError.get();
            }
            var fields = fieldsFromForm.apply(current);
            cards.update(id, fields);
            if (fields.cupoMax() > previousCapacity) roster.processWaitlist(id);
            return cards.find(id).orElseThrow();
        });
    }

    public TournamentCard changeStatus(TournamentCard current, TournamentStatus status) {
        TournamentAdministration.assertStatusTransition(current.fields().estado(), status);
        return cards.changeStatus(current.id(), status);
    }

    public boolean delete(long id) {
        return cards.find(id).map(current -> {
            TournamentAdministration.assertDeletable(current.isActive());
            cards.delete(id);
            return true;
        }).orElse(false);
    }

    public boolean deactivate(long id) {
        return cards.find(id).map(current -> {
            cards.deactivate(id);
            return true;
        }).orElse(false);
    }
}
