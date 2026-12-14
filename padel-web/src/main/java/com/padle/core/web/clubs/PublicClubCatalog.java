package com.padle.core.web.clubs;

import com.padle.core.contract.clubs.Club;

import java.util.List;

public interface PublicClubCatalog {
    List<Club> clubs();

    Club club(Long id);
}
