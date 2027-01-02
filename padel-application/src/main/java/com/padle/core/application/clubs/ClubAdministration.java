package com.padle.core.application.clubs;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.application.tournament.TournamentAdministration;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Set;

@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ClubAdministration {
    public enum Reason { MISSING, FORBIDDEN, IN_USE }

    public static final class Rejected extends RuntimeException {
        private final Reason reason;

        private Rejected(Reason reason, String message) {
            super(message);
            this.reason = reason;
        }

        public Reason reason() { return reason; }
    }

    private final ClubAdminReadPort clubs;
    private final ClubAdminWritePort changes;
    private final ClubTournamentUsage tournaments;
    private final OwnerAccounts owners;
    private final TournamentAdministration tournamentAdministration;

    public ClubProfile requireClub(Long id) {
        return clubs.findProfileById(id)
                .orElseThrow(() -> new Rejected(Reason.MISSING, "Club not found with id: " + id));
    }

    @Transactional
    public ClubProfile create(ClubProfile.Fields fields, Long ownerId) {
        requireAvailableName(fields.name());
        return changes.create(fields, ownerId);
    }

    @Transactional
    public ClubProfile update(Long id, ClubProfile.Fields fields, boolean superAdmin) {
        var club = requireClub(id);
        if (!club.fields().name().equals(fields.name())) {
            requireAvailableName(fields.name());
        }
        check(superAdmin, "No tienes permiso para editar este Club");
        return changes.update(id, fields);
    }

    @Transactional
    public void deactivate(Long id, boolean superAdmin) {
        requireClub(id);
        check(superAdmin, "No tienes permiso para eliminar este Club");
        changes.setActive(id, false);
    }

    @Transactional
    public void remove(Long id, boolean superAdmin) {
        requireClub(id);
        check(superAdmin, "No tienes permiso para cambiar el estado de los clubes");
        if (tournaments.existsByClubId(id)) {
            throw new Rejected(Reason.IN_USE, "No se puede eliminar el club porque tiene torneos asociados");
        }
        changes.delete(id);
    }

    @Transactional
    public void toggle(Long id) {
        changes.setActive(id, !requireClub(id).active());
    }

    public Set<Long> assignedClubIds(Long ownerId) {
        return requireAccount(ownerId).assignedClubIds();
    }

    public List<ClubProfile> availableClubs(Long ownerId, boolean clubAdmin) {
        if (!clubAdmin) {
            return clubs.findActiveOrderedByName();
        }
        var assigned = assignedClubIds(ownerId);
        return clubs.findActiveOrderedByName().stream().filter(club -> assigned.contains(club.id())).toList();
    }

    public void checkCreation(Long ownerId, boolean clubAdmin, Long clubId) {
        if (!clubAdmin) return;
        switch (tournamentAdministration.checkCreationClub(ownerId, clubId)) {
            case ALLOWED -> { }
            case DENIED -> throw new Rejected(Reason.FORBIDDEN, "club_access.denied");
            case ACCOUNT_NOT_FOUND -> throw new Rejected(Reason.MISSING, "Account not found");
        }
    }

    public void checkView(Long ownerId, boolean clubAdmin, Long clubId) {
        check(!clubAdmin || assignedClubIds(ownerId).contains(clubId), "club_access.denied");
    }

    public List<OwnerAccount> accounts(boolean superAdmin) {
        check(superAdmin, "club_access.denied");
        return owners.findByRole(OwnerAccount.Role.CLUB_ADMIN);
    }

    public OwnerAccount account(boolean superAdmin, Long id) {
        check(superAdmin, "club_access.denied");
        var target = requireAccount(id);
        check(target.isClubAdmin(), "club_access.denied");
        return target;
    }

    @Transactional
    public void assign(boolean superAdmin, Long id, Set<Long> clubIds) {
        account(superAdmin, id);
        var selected = Set.copyOf(clubIds);
        if (!clubs.findExistingIds(selected).equals(selected)) {
            throw new IllegalArgumentException("club_access.invalid_club");
        }
        owners.replaceClubAssignments(id, selected.isEmpty() ? null : Collections.min(selected), selected);
    }

    private void requireAvailableName(String name) {
        if (clubs.existsByName(name)) {
            throw new RuntimeException("Ya existe un club con el nombre: " + name);
        }
    }

    private OwnerAccount requireAccount(Long id) {
        return owners.findById(id).orElseThrow(() -> new Rejected(Reason.MISSING, "Account not found"));
    }

    private static void check(boolean allowed, String message) {
        if (!allowed) throw new Rejected(Reason.FORBIDDEN, message);
    }
}
