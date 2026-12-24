package com.padle.core.padelcoreservice.service.americano;

import com.padle.core.application.conduct.playoff.PlayoffPhaseQueries;
import com.padle.core.application.conduct.playoff.PlayoffRoster;
import com.padle.core.application.conduct.playoff.PlayoffStageTransitions;
import com.padle.core.application.conduct.playoff.PlayoffTournamentCommands;
import com.padle.core.application.conduct.playoff.SoloRosterTeams;
import com.padle.core.application.conduct.playoff.TeamPlayoffMatchCommands;
import com.padle.core.application.conduct.playoff.TeamPlayoffParticipants;
import com.padle.core.application.conduct.playoff.TeamPlayoffQuarterFinals;
import com.padle.core.application.conduct.playoff.TeamPlayoffReads;
import com.padle.core.application.conduct.playoff.TeamPlayoffWrites;
import com.padle.core.application.conduct.playoff.TeamQualificationScheduling;
import com.padle.core.application.registration.TournamentRegistrations;
import com.padle.core.engines.playoff.PlayoffMatchingEngine;
import com.padle.core.padelcoreservice.service.WebSocketService;
import java.util.*;

final class PlayoffServiceFixture {
    private PlayoffServiceFixture() {}

    static TeamPlayoffService create(TeamPlayoffReadService views, TeamPlayoffWrites writes, TeamPlayoffMatchCommands matches,
            TeamPlayoffParticipants players, TournamentRegistrations registrations, WebSocketService socket,
            PlayoffMatchingEngine engine, SoloRosterTeams teams, TeamQualificationScheduling schedule,
            TeamPlayoffQuarterFinals quarterFinals, TeamPlayoffReads reads) {
        var events = new PlayoffWebSocketEvents(socket, views);
        var roster = new PlayoffRoster(writes, players, registrations, teams);
        var phases = new PlayoffPhaseQueries(reads, engine, schedule);
        var stages = new PlayoffStageTransitions(writes, matches, roster, events, engine, quarterFinals, phases);
        var commands = new PlayoffTournamentCommands(stages, writes, matches, players, roster, events, engine, schedule, quarterFinals, phases, reads);
        return new TeamPlayoffService(commands, views, writes, schedule, reads);
    }
}
