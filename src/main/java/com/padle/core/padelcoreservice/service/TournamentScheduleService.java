package com.padle.core.padelcoreservice.service;

import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.mapper.PublicParticipantsMapper;
import com.padle.core.padelcoreservice.mapper.PublicTournamentMapper;
import com.padle.core.web.discovery.PublicTournamentDto;
import com.padle.core.web.discovery.TournamentSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TournamentScheduleService implements TournamentSchedule {
    private final TournamentService tournaments;
    private final PublicTournamentMapper tournamentMapper;
    private final PublicParticipantsMapper participantsMapper;

    @Value("${app.base-url:http://localhost:8080}")
    private String baseUrl;

    @Override
    @Timed(name = "public.schedule.list.time", tags = {"service=public-schedule", "operation=list"})
    public List<PublicTournamentDto> list() {
        return tournaments.getActiveTournamentsForHome().stream()
                .map(tournament -> tournamentMapper.toPublicDto(tournament, baseUrl))
                .toList();
    }

    @Override
    public Optional<PublicTournamentDto> details(Long id) {
        return tournaments.getActiveTournamentById(id)
                .map(tournament -> PublicTournamentDto.withParticipants(tournamentMapper.toPublicDto(tournament, baseUrl),
                        participantsMapper.map(tournament, tournaments.getActiveRegistrationsByTournament(id)),
                        !Boolean.FALSE.equals(tournament.getMostrarParticipantes())));
    }
}
