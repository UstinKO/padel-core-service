package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.ClubDto;
import com.padle.core.padelcoreservice.model.Owner;
import java.util.List;
import java.util.Optional;

public interface AdminClubs {
    ClubDto createClub(ClubDto clubDto, Long createdBy);

    void deleteClub(Long id, Owner currentOwner);

    List<ClubDto> getActiveClubsForAdmin();

    List<ClubDto> getAllClubsForAdmin();

    Optional<ClubDto> getClubById(Long id);

    ClubDto getClubByIdForAdmin(Long id);

    void toggleClubStatus(Long id);

    ClubDto updateClub(Long id, ClubDto clubDto, Owner currentOwner);
}
