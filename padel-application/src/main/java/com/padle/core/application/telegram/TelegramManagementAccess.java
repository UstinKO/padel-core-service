package com.padle.core.application.telegram;

import com.padle.core.application.identity.OwnerAccount;

public interface TelegramManagementAccess {
    enum Failure { CONFLICT, INVALID, BAD_REQUEST, NOT_FOUND, DENIED, LIMIT }

    void assertCanManageTournament(OwnerAccount owner, long tournamentId);

    boolean canManage(OwnerAccount owner, long tournamentId);

    RuntimeException rejected(Failure failure, String code, String... fields);
}
