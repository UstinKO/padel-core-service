package com.padle.core.web.admin;

import com.padle.core.application.registration.SoloRoster.Board;
import com.padle.core.application.registration.SoloRoster.Command;
import com.padle.core.application.registration.SoloRoster.Found;
import com.padle.core.application.registration.SoloRoster.Preview;
import com.padle.core.application.registration.SoloRoster.Result;
import org.springframework.security.core.Authentication;

import java.util.List;

public interface SoloRosterActions {
    Board board(long tournamentId, Authentication authentication);

    List<Found> search(long tournamentId, Authentication authentication, String query);

    Preview preview(long tournamentId, Authentication authentication, Command command);

    Result apply(long tournamentId, Authentication authentication, Command command);
}
