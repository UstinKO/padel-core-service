package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.OwnerDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.Optional;

public interface OwnerProfiles {
    OwnerDto getOwnerById(Long id, Owner currentOwner);

    Optional<OwnerDto> getSuperAdmin();

    OwnerDto updateOwner(Long id, OwnerDto ownerDto, Owner currentOwner);
}
