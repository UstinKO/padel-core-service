package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.OwnerProfiles;

import com.padle.core.application.admin.AdminOwners;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.identity.OwnerAccounts;
import com.padle.core.padelcoreservice.dto.OwnerDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.mapper.OwnerMapper;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.OwnerRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
public class OwnerService implements AdminOwners, OwnerProfiles {

    private final OwnerAccounts owners;
    private final com.padle.core.application.identity.OrganizerProfiles profiles;
    private final OwnerMapper ownerMapper;

    @Transactional(readOnly = true)
    public OwnerDto getOwnerById(Long id, Owner currentOwner) {
        return ownerMapper.toDto(withAccess(() -> profiles.view(id, currentOwner.getId(), currentOwner.isSuperAdmin(),
                currentOwner.getRole() == OwnerRole.ORGANIZER)));
    }

    @Transactional(readOnly = true)
    public Optional<OwnerDto> getSuperAdmin() {
        return owners.findActiveSuperAdmin()
                .map(ownerMapper::toDto);
    }

    // Метод для обновления данных владельца (для будущей админки)
    @Transactional
    public OwnerDto updateOwner(Long id, OwnerDto ownerDto, Owner currentOwner) {
        var fields = new OwnerAccounts.Profile(ownerDto.getFirstName(), ownerDto.getLastName(), ownerDto.getPhone(), ownerDto.getIsActive());
        OwnerAccount updatedOwner = withAccess(() -> profiles.update(id, currentOwner.getId(), currentOwner.isSuperAdmin(),
                currentOwner.getRole() == OwnerRole.ORGANIZER, fields));
        log.info("Updated owner with id: {}", id);

        return ownerMapper.toDto(updatedOwner);
    }

    @Transactional(readOnly = true)
    public long getTotalActiveOwners() {
        return owners.countActive();
    }

    @Transactional(readOnly = true)
    public Optional<Long> findIdByEmail(String email) {
        log.debug("Finding owner by email: {}", email);
        return owners.findIdByEmail(email);
    }

    static <T> T withAccess(java.util.function.Supplier<T> action) {
        try {
            return action.get();
        } catch (com.padle.core.application.identity.OrganizerProfiles.Missing failure) {
            throw new ResourceNotFoundException(failure.getMessage());
        } catch (com.padle.core.application.identity.OrganizerProfiles.Denied failure) {
            throw new AccessDeniedException(failure.getMessage());
        }
    }
}
