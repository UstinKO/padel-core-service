package com.padle.core.web.admin;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import java.util.Set;

public interface AdminClubAccounts {
    OwnerAccount account(Owner actor, Long id);

    List<OwnerAccount> accounts(Owner actor);

    void assertCanCreateAt(Owner account, Long clubId);

    void assertCanViewClub(Owner account, Long clubId);

    void assign(Owner actor, Long id, Set<Long> clubIds);

    Set<Long> assignedClubIds(Owner account);

    List<ClubDto> availableClubs(Owner account);
}
