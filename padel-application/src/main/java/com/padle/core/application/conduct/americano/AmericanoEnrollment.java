package com.padle.core.application.conduct.americano;

import com.padle.core.application.conduct.ConductCommandFailure;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.registration.RegistrationStatus;
import com.padle.core.application.registration.TournamentRegistrationException;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.application.registration.TournamentRegistrations.Placement;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentCard;
import com.padle.core.application.tournament.TournamentCardStore;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

@RequiredArgsConstructor
public class AmericanoEnrollment {
    private static final System.Logger LOG = System.getLogger(AmericanoEnrollment.class.getName());
    public interface Notices {
        void registered(Profile player, TournamentCard tournament, RegistrationStatus status, int position);
        void promoted(Profile player, TournamentCard tournament);
        void cancelled(Profile player, TournamentCard tournament, String reason);
    }
    private final TournamentCardStore tournaments;
    private final TournamentRegistrations registrations;
    private final AmericanoConduct conduct;
    private final PlayerProfiles profiles;
    private final Notices notices;

    @Transactional
    public View registerForAmericano(Long tournamentId, Long playerId, Consumer<TournamentAccessContext> authorize) {
        LOG.log(System.Logger.Level.INFO, "Registering player {0} for Americano tournament {1}", playerId, tournamentId);

        TournamentCard tournament = requireTournament(tournamentId);

        authorize.accept(tournament.accessContext());

        validateTournamentForRegistration(tournament);
        return registerPlayerInternal(tournamentId, playerId);
    }

    private void validateTournamentForRegistration(TournamentCard tournament) {
        if (tournament.fields().tipo() != TournamentType.AMERICANO) {
            throw new TournamentRegistrationException("Este no es un torneo de tipo Americano");
        }
        if (tournament.fields().modalidad() != Modalidad.INDIVIDUAL) {
            throw new TournamentRegistrationException(
                    "Los torneos Americano solo están disponibles en modalidad individual");
        }
        if (tournament.fields().estado() != TournamentStatus.REGISTRO_ABIERTO &&
                tournament.fields().estado() != TournamentStatus.PUBLICADO) {
            throw new TournamentRegistrationException(
                    "El registro para este torneo no está abierto");
        }
        if (tournament.fields().fechaInicio().isBefore(LocalDate.now())) {
            throw new TournamentRegistrationException("El torneo ya ha comenzado");
        }
    }

    private View registerPlayerInternal(Long tournamentId, Long playerId) {
        TournamentCard tournament = requireTournament(tournamentId);
        if (conduct.initialized(tournamentId)) {
            throw new TournamentRegistrationException(
                    "El torneo ya ha sido inicializado. No se pueden agregar más jugadores.");
        }
        Profile player = profiles.findById(playerId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Jugador no encontrado"));

        return registrations.forPlayer(tournamentId, playerId)
                .map(existing -> reactivateRegistration(existing, tournament, player))
                .orElseGet(() -> registerPlayer(tournament, player));
    }

    private View registerPlayer(TournamentCard tournament, Profile player) {
        Placement placement = placement(tournament);
        View saved = registrations.register(tournament.id(), player.id(), placement, LocalDateTime.now());
        notices.registered(player, tournament, placement.status(), placementPosition(placement));
        LOG.log(System.Logger.Level.INFO, "Player registered successfully with status: {0}", placement.status());
        return saved;
    }

    private View reactivateRegistration(View existing, TournamentCard tournament, Profile player) {
        if (Boolean.TRUE.equals(existing.isActive())) {
            throw new TournamentRegistrationException("Ya estás registrado en este torneo");
        }
        LOG.log(System.Logger.Level.INFO, "Reactivating cancelled registration id={0}", existing.id());
        registrations.beginReactivation(existing.id(), LocalDateTime.now());

        Placement placement = placement(tournament);
        registrations.place(existing.id(), placement);
        notices.registered(player, tournament, placement.status(), placementPosition(placement));
        return registrations.find(existing.id())
                .orElseThrow(() -> ConductCommandFailure.notFound("Registro no encontrado"));
    }

    private Placement placement(TournamentCard tournament) {
        long tournamentId = tournament.id();
        if (registrations.activeCount(tournamentId) < tournament.fields().cupoMax()) {
            return Placement.confirmed(registrations.confirmedCount(tournamentId) + 1);
        }
        return Placement.waiting(registrations.nextWaitlistPosition(tournamentId));
    }

    private static int placementPosition(Placement placement) {
        return placement.status() == RegistrationStatus.CONFIRMED ? placement.position() : placement.waitlistPosition();
    }

    @Transactional
    public void cancelRegistration(Long tournamentId, Long playerId, String reason, Consumer<TournamentAccessContext> authorize, Consumer<View> cancel) {
        LOG.log(System.Logger.Level.INFO, "Cancelling registration player={0} tournament={1}", playerId, tournamentId);
        TournamentCard tournament = tournaments.lock(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found"));
        authorize.accept(tournament.accessContext());

        View registration = registrations.forPlayer(tournamentId, playerId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Registro no encontrado"));

        if (!Boolean.TRUE.equals(registration.isActive())) {
            return;
        }
        validateCancellation(tournament);
        if (Boolean.TRUE.equals(registration.isDoubleRegistration())) {
            throw new TournamentRegistrationException(
                    "Este es un registro de dobles. No válido para Americano");
        }

        cancel.accept(registration);
        notices.cancelled(registration.player(), tournament, reason);

        if (registration.status() == RegistrationStatus.CONFIRMED) {
            processWaitlistAfterCancellation(tournamentId);
        }
    }

    private void validateCancellation(TournamentCard tournament) {
        var fields = tournament.fields();
        var deadline = TournamentCard.effectiveCancellationDeadline(
                fields.fechaInicio(), fields.horaInicio(), fields.deadlineCancelacion());
        if (!LocalDateTime.now().isBefore(deadline)) {
            throw new TournamentRegistrationException(
                    "No se puede cancelar la registración después de la fecha límite");
        }
        if (conduct.initialized(tournament.id())) {
            throw new TournamentRegistrationException(
                    "El torneo ya ha sido inicializado. No se puede cancelar la registración.");
        }
    }

    @Transactional
    private void processWaitlistAfterCancellation(Long tournamentId) {
        TournamentCard tournament = requireTournament(tournamentId);
        int available = tournament.fields().cupoMax() - registrations.confirmedCount(tournamentId);
        if (available <= 0) {
            return;
        }

        registrations.waitlist(tournamentId).stream()
                .limit(available)
                .map(id -> registrations.find(id)
                        .orElseThrow(() -> ConductCommandFailure.notFound("Registro no encontrado")))
                .forEach(reg -> moveFromWaitlistToConfirmed(reg, tournament));
    }

    private void moveFromWaitlistToConfirmed(View registration, TournamentCard tournament) {
        int position = registrations.confirmedCount(tournament.id()) + 1;
        registrations.place(registration.id(), Placement.confirmed(position));
        notices.promoted(registration.player(), tournament);
    }

    private TournamentCard requireTournament(Long tournamentId) {
        return tournaments.find(tournamentId)
                .orElseThrow(() -> ConductCommandFailure.notFound("Tournament not found"));
    }
}
