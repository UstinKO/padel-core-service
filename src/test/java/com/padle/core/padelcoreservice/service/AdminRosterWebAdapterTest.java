package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminRosterMoves.Destination;
import com.padle.core.web.admin.AdminRosterMoves.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AdminRosterWebAdapterTest {
    @Mock TournamentService tournaments;
    @Mock TournamentAccessService access;
    @Mock DoubleTournamentRegistrationService doubles;
    @Mock MessageSource messages;
    @Mock SoloRosterService soloRoster;
    @InjectMocks AdminRosterWebAdapter adapter;

    @Test
    void accessDenialDoesNotEnterTheWriteTransaction() {
        var owner = new Owner();
        var authentication = new UsernamePasswordAuthenticationToken(owner, null, owner.getAuthorities());
        var denied = new AccessDeniedException("No tienes permiso para gestionar este torneo");
        doThrow(denied).when(access).assertCanManageTournament(owner, 42L);

        for (var destination : Destination.values()) {
            assertThat(adapter.move(42L, 3L, destination, authentication)).isEqualTo(new Result(false, denied.getMessage()));
        }
        assertThatThrownBy(() -> adapter.pair(42L, 3L, 4L, authentication, Locale.ENGLISH)).isSameAs(denied);
        verifyNoInteractions(tournaments, doubles, messages, soloRoster);
    }
}
