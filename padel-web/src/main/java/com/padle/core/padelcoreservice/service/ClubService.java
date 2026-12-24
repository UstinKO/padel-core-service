package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.ClubCatalogue;

import com.padle.core.web.admin.AdminClubs;

import com.padle.core.application.clubs.ClubAdminReadPort;
import com.padle.core.application.clubs.ClubAdministration;
import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.mapper.ClubDtoMapper;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
@Slf4j
@Transactional(readOnly = true)
public class ClubService implements AdminClubs, ClubCatalogue {

    private final ClubAdminReadPort clubReads;
    private final ClubAdministration administration;
    private final ClubDtoMapper clubMapper;

    // ========== Публичные методы для просмотра ==========

    public List<ClubDto> getAllClubs() {
        return clubMapper.toDto(clubReads.findAll());
    }

    public List<ClubDto> getActiveClubs() {
        return clubMapper.toDto(clubReads.findActive());
    }

    public Optional<ClubDto> getClubById(Long id) {
        return clubReads.findProfileById(id).map(clubMapper::toDto);
    }

    public Optional<ClubDto> getClubByNombre(String nombre) {
        return clubReads.findByName(nombre).map(clubMapper::toDto);
    }

    public List<ClubDto> getClubsByZona(String zona) {
        return clubMapper.toDto(clubReads.findByCity(zona));
    }

    public List<ClubDto> searchClubs(String searchTerm) {
        return clubMapper.toDto(clubReads.search(searchTerm));
    }

    // ========== Методы для админ-панели ==========

    @Transactional(readOnly = true)
    public List<ClubDto> getAllClubsForAdmin() {
        log.debug("Fetching all clubs for admin");
        return clubMapper.toDto(clubReads.findAllOrderedByName());
    }

    @Transactional(readOnly = true)
    public List<ClubDto> getActiveClubsForAdmin() {
        log.debug("Fetching active clubs for admin");
        return clubMapper.toDto(clubReads.findActiveOrderedByName());
    }

    public ClubDto getClubByIdForAdmin(Long id) {
        return clubMapper.toDto(ClubFailures.read(() -> administration.requireClub(id)));
    }

    @Transactional
    public ClubDto createClub(ClubDto clubDto, Long createdBy) {
        var saved = administration.create(clubMapper.toFields(clubDto), createdBy);
        log.info("Created new club: {} with id: {}", saved.fields().name(), saved.id());
        return clubMapper.toDto(saved);
    }

    @Transactional
    public ClubDto updateClub(Long id, ClubDto clubDto, Owner currentOwner) {
        var updated = ClubFailures.read(() -> administration.update(id, clubMapper.toFields(clubDto),
                currentOwner.isSuperAdmin()));
        log.info("Updated club with id: {}", id);
        return clubMapper.toDto(updated);
    }

    @Transactional
    public void deleteClub(Long id, Owner currentOwner) {
        ClubFailures.run(() -> administration.deactivate(id, currentOwner.isSuperAdmin()));
        log.info("Soft deleted club with id: {}", id);
    }

    @Transactional
    public void hardDeleteClub(Long id, Owner currentOwner) {
        ClubFailures.run(() -> administration.remove(id, currentOwner.isSuperAdmin()));
        log.info("Hard deleted club with id: {}", id);
    }

    @Transactional
    public void toggleClubStatus(Long id) {
        ClubFailures.run(() -> administration.toggle(id));
        log.info("Toggled club status with id: {}", id);
    }
}
