package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.dto.BracketMatchDto;
import java.util.List;

public interface AdminBracketRead {
    List<List<BracketMatchDto>> getTournamentBracket(Long tournamentId);
}
