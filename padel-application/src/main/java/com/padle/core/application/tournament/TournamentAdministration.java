package com.padle.core.application.tournament;

import com.padle.core.application.clubs.ClubAdminReadPort;
import com.padle.core.application.identity.OwnerAccounts;

public class TournamentAdministration {
    private final OwnerAccounts owners;
    private final ClubAdminReadPort clubs;

    public TournamentAdministration(OwnerAccounts owners, ClubAdminReadPort clubs) {
        this.owners = owners;
        this.clubs = clubs;
    }

    /** Проверяет право автора на событие. Назначение клуба само по себе этого права не даёт. */
    public static boolean canManage(Long organizerId, boolean canManageAll, Long eventOrganizerId) {
        return canManageAll || eventOrganizerId != null && eventOrganizerId.equals(organizerId);
    }

    public CreationClubAccess checkCreationClub(Long organizerId, Long clubId) {
        if (clubId == null) {
            return CreationClubAccess.DENIED;
        }
        return owners.findById(organizerId)
                .map(organizer -> organizer.assignedClubIds().contains(clubId) && clubs.existsActiveById(clubId)
                        ? CreationClubAccess.ALLOWED : CreationClubAccess.DENIED)
                .orElse(CreationClubAccess.ACCOUNT_NOT_FOUND);
    }

    public static TournamentStatus creationStatus(boolean clubOrganizer, TournamentStatus requested) {
        return clubOrganizer || requested == null ? TournamentStatus.REGISTRO_ABIERTO : requested;
    }

    public static void assertEditable(TournamentStatus current) {
        if (current == TournamentStatus.FINALIZADO || current == TournamentStatus.CANCELADO) {
            throw new IllegalStateException("Cannot edit finished or cancelled tournament");
        }
    }

    public static void assertDeletable(boolean active) {
        if (active) {
            throw new IllegalStateException("Cannot delete active tournament. Please deactivate it first.");
        }
    }

    public static void assertStatusTransition(TournamentStatus current, TournamentStatus newStatus) {
        // Повтор команды со старым статусом допустим.
        if (current == newStatus) {
            return;
        }

        // Нельзя изменить FINALIZADO или CANCELADO - это конечные статусы
        if (current == TournamentStatus.FINALIZADO || current == TournamentStatus.CANCELADO) {
            throw new IllegalStateException(
                    "Cannot change status from %s - tournament is finished or cancelled".formatted(current)
            );
        }

        // Разрешенные переходы
        boolean isValid = switch (current) {
            case BORRADOR ->
                    newStatus == TournamentStatus.PUBLICADO ||
                            newStatus == TournamentStatus.CANCELADO ||
                            newStatus == TournamentStatus.REGISTRO_ABIERTO; // Можно сразу открыть регистрацию

            case PUBLICADO ->
                    newStatus == TournamentStatus.REGISTRO_ABIERTO ||
                            newStatus == TournamentStatus.BORRADOR ||      // Можно вернуться в черновик
                            newStatus == TournamentStatus.CANCELADO;

            case REGISTRO_ABIERTO ->
                    newStatus == TournamentStatus.CERRADO ||
                            newStatus == TournamentStatus.PUBLICADO ||     // Можно вернуться к публикации
                            newStatus == TournamentStatus.BORRADOR ||      // Можно вернуться в черновик
                            newStatus == TournamentStatus.CANCELADO ||
                            newStatus == TournamentStatus.FINALIZADO;

            case CERRADO ->
                    newStatus == TournamentStatus.REGISTRO_ABIERTO ||  // Можно снова открыть регистрацию
                            newStatus == TournamentStatus.PUBLICADO ||         // Можно вернуться к публикации
                            newStatus == TournamentStatus.FINALIZADO ||
                            newStatus == TournamentStatus.CANCELADO;

            case FINALIZADO, CANCELADO -> false;  // Эти статусы нельзя изменить
        };

        if (!isValid) {
            throw new IllegalStateException(
                    "Invalid status transition from %s to %s".formatted(current, newStatus)
            );
        }
    }

    public enum CreationClubAccess {
        ALLOWED, DENIED, ACCOUNT_NOT_FOUND
    }
}
