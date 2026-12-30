package com.padle.core.application.results;

import com.padle.core.application.results.ResultExportSource.Event;
import com.padle.core.application.results.ResultExportSource.Match;
import com.padle.core.application.results.ResultExportSource.Profile;
import com.padle.core.application.results.ResultExportSource.Team;
import com.padle.core.application.tournament.AmericanoFinalOrder;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.padle.core.application.results.ResultReport.*;

public final class ResultReportBuilder {
    public interface Rankings {
        Map<Long, Standing> king(long runId);
        boolean americanoInitialized(long eventId);
        Map<Long, Standing> americano(long eventId, AmericanoFinalOrder order);
        Map<Long, Standing> circleTeams(long eventId);
    }

    private static final Set<String> TERMINAL=Set.of("COMPLETED","FINALIZADO","CANCELLED","CANCELADO","WALKOVER");
    private final Rankings rankings;

    public ResultReportBuilder(Rankings rankings) {
        this.rankings = rankings;
    }

    public ResultReport build(ResultExportSource.Inputs data, boolean contacts) {
        long id = data.event().id();
        var event = data.event();
        var king = Optional.ofNullable(data.king());
        var teams = data.teams();
        var people = data.profiles().stream().map(profile -> person(profile, teams)).toList();
        var names=people.stream().collect(Collectors.toMap(Person::id,p->fullName(p)));
        var games=data.matches().stream().map(game->game(id,game,names)).toList();
        boolean preliminary=!"FINALIZADO".equals(event.status())||games.stream().anyMatch(game->!TERMINAL.contains(game.status()))
                ||("KING_OF_COURT".equals(event.format())&&king.filter(run -> !run.finished()).isPresent());
        var standings=standings(data, games);
        var profiles=people.stream().map(person->participant(person,standings,games,preliminary,contacts));
        var guests=teams.stream().filter(team->team.second()==null&&team.guestName()!=null&&!team.guestName().isBlank())
                .map(team->guest(team,standings,games,preliminary,contacts));
        var participants=Stream.concat(profiles,guests).toList();
        var warnings=warnings(preliminary,people,participants,games,teams,contacts);
        return new ResultReport(event,participants,games,warnings,Instant.now(),contacts,preliminary);
    }

    private Map<Long,Standing> standings(ResultExportSource.Inputs data, List<Game> games) {
        Event event = data.event();
        var teams = data.teams();
        if ("KING_OF_COURT".equals(event.format())) {
            return Optional.ofNullable(data.king()).map(run -> rankings.king(run.id())).orElse(Map.of());
        }
        if ("AMERICANO".equals(event.format()) && "INDIVIDUAL".equals(event.modality()) && rankings.americanoInitialized(event.id())) {
            var order = Optional.ofNullable(event.finalOrder()).map(AmericanoFinalOrder::valueOf)
                    .orElse(AmericanoFinalOrder.SCORE_DESC);
            return rankings.americano(event.id(), order);
        }
        if (data.hasTeamCircleRound()) return playerStandings(teams, rankings.circleTeams(event.id()));
        return playoffStandings(teams, games);
    }

    private Map<Long,Standing> playoffStandings(List<Team> teams, List<Game> games) {
        var finals=games.stream().filter(game->"FINAL".equals(game.stage())&&"COMPLETED".equals(game.status()))
                .filter(game->game.score1()!=null&&game.score2()!=null&&!game.score1().equals(game.score2())).toList();
        var byTeam=finals.stream().flatMap(game->Stream.of(
                Map.entry(Objects.requireNonNullElse(game.team1Id(),-1L),place(game.score1()>game.score2()?1:2)),
                Map.entry(Objects.requireNonNullElse(game.team2Id(),-1L),place(game.score2()>game.score1()?1:2))))
                .collect(Collectors.toMap(Map.Entry::getKey,Map.Entry::getValue,(first,second)->second));
        return playerStandings(teams,byTeam);
    }

    private Standing place(int position) { return new Standing(position,null,null,null,null,null,null,null,null,null,null); }

    private Map<Long,Standing> playerStandings(List<Team> teams, Map<Long,Standing> byTeam) {
        var links=teams.stream().filter(team->byTeam.containsKey(team.id()))
                .flatMap(team->Stream.of(team.first(),team.second()).filter(Objects::nonNull)
                        .map(player->Map.entry(player,byTeam.get(team.id()))))
                .collect(Collectors.groupingBy(Map.Entry::getKey));
        return links.entrySet().stream().filter(entry->entry.getValue().size()==1)
                .collect(Collectors.toMap(Map.Entry::getKey,entry->entry.getValue().get(0).getValue()));
    }

    private Person person(Profile profile, List<Team> teams) {
        var linked = teams.stream()
                .filter(team -> Objects.equals(team.first(), profile.id()) || Objects.equals(team.second(), profile.id()))
                .toList();
        var partners = linked.stream().flatMap(team -> Stream.of(team.first(), team.second()))
                .filter(Objects::nonNull).filter(id -> id != profile.id()).distinct();
        return new Person(profile.id(), profile.firstName(), profile.lastName(), profile.phone(), profile.status(),
                joined(linked.stream().map(Team::id)), joined(linked.stream().map(Team::number)),
                joined(partners), profile.registrationActive());
    }

    private Participant participant(Person person, Map<Long,Standing> standings, List<Game> games, boolean preliminary, boolean contacts) {
        var standing=standings.getOrDefault(person.id(),Standing.EMPTY);
        var stage=games.stream().filter(game->hasPlayer(game.team1Players(),person.id())||hasPlayer(game.team2Players(),person.id()))
                .max(Comparator.comparingInt(this::stageOrder).thenComparing(game->Objects.requireNonNullElse(game.round(),0)))
                .map(game->game.stage()+Optional.ofNullable(game.round()).map(round->" / "+round).orElse("")).orElse("");
        var safe=new Person(person.id(),person.firstName(),person.lastName(),contacts?validPhone(person.phone()):null,
                person.status(),person.teamIds(),person.teamNumbers(),person.partnerIds(),person.registrationActive());
        return new Participant(safe,standing,preliminary?null:standing.position(),stage);
    }

    private Participant guest(Team team,Map<Long,Standing> standings,List<Game> games,boolean preliminary,boolean contacts) {
        var standing=Optional.ofNullable(team.first()).map(standings::get).orElse(Standing.EMPTY);
        var stage=games.stream().filter(game->Objects.equals(game.team1Id(),team.id())||Objects.equals(game.team2Id(),team.id()))
                .max(Comparator.comparingInt(this::stageOrder).thenComparing(game->Objects.requireNonNullElse(game.round(),0)))
                .map(Game::stage).orElse("");
        var person=new Person(null,team.guestName(),"",contacts?validPhone(team.guestPhone()):null,"UNLINKED_GUEST",
                Long.toString(team.id()),String.valueOf(team.number()),String.valueOf(team.first()),null);
        return new Participant(person,standing,preliminary?null:standing.position(),stage);
    }

    private int stageOrder(Game game) {
        return switch(game.stage()) { case "QUALIFICATION"->1; case "ROUND_OF_16"->2;case "QUARTER_FINAL"->3;
            case "SEMI_FINAL"->4;case "FINAL"->5;default->0;};
    }

    private boolean hasPlayer(String ids,long id) { return List.of(ids.split(";")).contains(Long.toString(id)); }
    private String validPhone(String phone) {
        return Optional.ofNullable(phone).filter(value->value.matches("\\+?[0-9][0-9 ()-]{5,29}" )).orElse("");
    }
    private String fullName(Person person) { return Stream.of(person.firstName(),person.lastName()).filter(Objects::nonNull).collect(Collectors.joining(" ")); }
    private String joined(Stream<?> values) { return values.map(String::valueOf).collect(Collectors.joining(";")); }
    private String names(List<Long> ids, String fallback, Map<Long,String> names) {
        var values=ids.stream().map(id->names.getOrDefault(id,"[missing profile #"+id+"]"));
        return Stream.concat(values,Optional.ofNullable(fallback).filter(value->!value.isBlank()).stream()).distinct().collect(Collectors.joining(" / "));
    }

    private Game game(long id, Match game, Map<Long,String> names) {
        return new Game(game.source(),game.id(),game.resultId(),id,game.round(),game.stage(),game.court(),game.team1(),
                joined(game.first().stream()),names(game.first(),game.firstFallback(),names),game.team2(),joined(game.second().stream()),
                names(game.second(),game.secondFallback(),names),game.score1(),game.score2(),game.unit(),game.sets(),
                joined(game.winner().stream()),game.status(),game.technical());
    }

    private List<String> warnings(boolean preliminary,List<Person> people,List<Participant> participants,List<Game> games,List<Team> teams,boolean contacts) {
        return Stream.of(preliminary?"PROVISIONAL":"",games.isEmpty()?"NO_MATCHES":"",
                participants.stream().noneMatch(p->p.standing().position()!=null)?"NO_STANDINGS":"",
                !preliminary&&participants.stream().anyMatch(p->p.finalPlace()==null)?"MISSING_PLACEMENTS":"",
                teams.stream().anyMatch(t->t.second()==null&&t.guestName()!=null&&!t.guestName().isBlank())?"LEGACY_GUEST_WITHOUT_PROFILE":"",
                games.stream().anyMatch(g->g.team1Names().isBlank()||g.team2Names().isBlank())?"MISSING_LINEUP":"",
                contacts&&people.stream().anyMatch(p->p.phone()!=null&&!p.phone().isBlank()&&validPhone(p.phone()).isBlank())?"INVALID_PHONE_EXCLUDED":"",
                contacts?"CONTACTS_INCLUDED":"").filter(value->!value.isEmpty()).toList();
    }
}
