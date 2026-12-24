package com.padle.core.padelcoreservice.service;

import com.padle.core.application.clubs.ClubAdministration;
import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.mapper.ClubDtoMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.web.admin.AdminClubAccounts;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ClubAccountService implements AdminClubAccounts {
    private final ClubAdministration clubs;
    private final ClubDtoMapper mapper;

    public Set<Long> assignedClubIds(Owner account) {
        return ClubFailures.read(() -> clubs.assignedClubIds(account.getId()));
    }

    public List<ClubDto> availableClubs(Owner account) {
        return mapper.toDto(ClubFailures.read(() -> clubs.availableClubs(account.getId(), account.isClubAdmin())));
    }

    public void assertCanCreateAt(Owner account, Long clubId) {
        ClubFailures.run(() -> clubs.checkCreation(account.getId(), account.isClubAdmin(), clubId));
    }

    public void assertCanCreateAt(OwnerAccount account, Long clubId) {
        ClubFailures.run(() -> clubs.checkCreation(account.id(), account.isClubAdmin(), clubId));
    }

    public void assertCanViewClub(Owner account, Long clubId) {
        ClubFailures.run(() -> clubs.checkView(account.getId(), account.isClubAdmin(), clubId));
    }

    public List<OwnerAccount> accounts(Owner actor) {
        return ClubFailures.read(() -> clubs.accounts(actor.isSuperAdmin()));
    }

    public OwnerAccount account(Owner actor, Long id) {
        return ClubFailures.read(() -> clubs.account(actor.isSuperAdmin(), id));
    }

    public void assign(Owner actor, Long id, Set<Long> clubIds) {
        ClubFailures.run(() -> clubs.assign(actor.isSuperAdmin(), id, clubIds));
    }
}
