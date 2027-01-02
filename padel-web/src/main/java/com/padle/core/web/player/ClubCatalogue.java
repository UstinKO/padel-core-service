package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import java.util.Optional;

public interface ClubCatalogue {
    ClubDto createClub(ClubDto clubDto, Long createdBy);

    void deleteClub(Long id, Owner currentOwner);

    List<ClubDto> getActiveClubs();

    List<ClubDto> getAllClubs();

    Optional<ClubDto> getClubById(Long id);

    Optional<ClubDto> getClubByNombre(String nombre);

    List<ClubDto> getClubsByZona(String zona);

    void hardDeleteClub(Long id, Owner currentOwner);

    List<ClubDto> searchClubs(String searchTerm);

    ClubDto updateClub(Long id, ClubDto clubDto, Owner currentOwner);
}
