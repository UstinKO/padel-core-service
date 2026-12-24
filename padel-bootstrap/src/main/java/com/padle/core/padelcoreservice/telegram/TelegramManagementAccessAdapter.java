package com.padle.core.padelcoreservice.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.telegram.TelegramManagementAccess;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.OwnerPrincipalMapper;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class TelegramManagementAccessAdapter implements TelegramManagementAccess {
    private final TournamentAccessService access;
    private final OwnerPrincipalMapper principals;

    public void assertCanManageTournament(OwnerAccount owner, long id) {
        access.assertCanManageTournament(principals.toPrincipal(owner), id);
    }

    public boolean canManage(OwnerAccount owner, long id) {
        try {
            assertCanManageTournament(owner, id);
            return true;
        } catch (AccessDeniedException | ResourceNotFoundException changed) {
            return false;
        }
    }

    public RuntimeException rejected(Failure failure, String code, String... fields) {
        return switch (failure) {
            case CONFLICT -> new AccountException(HttpStatus.CONFLICT, code, fields);
            case INVALID -> new AccountException(HttpStatus.UNPROCESSABLE_ENTITY, code, fields);
            case BAD_REQUEST -> new AccountException(HttpStatus.BAD_REQUEST, code, fields);
            case NOT_FOUND -> new AccountException(HttpStatus.NOT_FOUND, code, fields);
            case LIMIT -> new AccountException(HttpStatus.TOO_MANY_REQUESTS, code, fields);
            case DENIED -> new AccessDeniedException(code);
        };
    }
}
