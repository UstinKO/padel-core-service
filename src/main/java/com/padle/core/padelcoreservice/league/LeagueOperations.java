package com.padle.core.padelcoreservice.league;

import com.padle.core.application.league.LeagueAnnouncements.Destination;
import com.padle.core.application.league.LeagueOperationsStore;
import com.padle.core.application.league.LeagueOperationsStore.Booking;
import com.padle.core.application.league.LeagueOperationsStore.BookingState;
import com.padle.core.application.league.LeagueOperationsStore.Message;
import com.padle.core.application.league.LeagueOperationsStore.Poll;
import com.padle.core.application.league.LeagueReport;
import com.padle.core.application.league.LeagueReportPeriod;
import com.padle.core.application.league.LeagueReportPeriod.Kind;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueStore.Player;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.padelcoreservice.config.LeagueTelegramProperties;
import com.padle.core.padelcoreservice.controller.league.LeagueService;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Actor;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.padle.core.application.league.LeagueReportPeriod.CLUB_TIME;

@Service
public class LeagueOperations {
    private final LeagueOperationsStore store;
    private final LeagueStore leagueStore;
    private final LeagueService league;
    private final LeagueTelegramProperties routes;
    private final PlayerTelegramConnections connections;
    private final LeagueOperationMessages messages;
    private final boolean enabled;
    private final boolean reportsEnabled;

    public LeagueOperations(LeagueOperationsStore store, LeagueStore leagueStore, LeagueService league,
                            LeagueTelegramProperties routes, PlayerTelegramConnections connections,
                            LeagueOperationMessages messages,
                            @Value("${app.league.operations.enabled}") boolean enabled,
                            @Value("${app.league.operations.reports-enabled}") boolean reportsEnabled) {
        this.store=store;
        this.leagueStore=leagueStore;
        this.league=league;
        this.routes=routes;
        this.connections=connections;
        this.messages=messages;
        this.enabled=enabled;
        this.reportsEnabled=reportsEnabled;
    }

    public boolean enabled() { return enabled; }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public Dashboard dashboard(Actor actor, int division) {
        authorize(actor);
        division(division);
        var polls = store.polls(division).stream().map(p -> new PollSummary(p.id(),p.booking().id(),
                p.booking().club(),p.booking().court(),p.plays(),p.closes(),p.finished(),p.version(),
                p.finished()?p.selected():store.votes(p.id(),division).stream().limit(4).toList(),p.reserve(),p.note(),
                status(pollKey(p.id())),status(resultKey(p.id())))).toList();
        return new Dashboard(store.bookings(division), polls, topic(division).isPresent());
    }

    @Transactional(readOnly=true, isolation=Isolation.REPEATABLE_READ)
    public LeagueReport preview(Actor actor, int division, Kind kind, LocalDate date) {
        authorize(actor);
        division(division);
        require(kind!=null && date!=null,"operationsInput");
        var period = kind==Kind.WEEK ? LeagueReportPeriod.week(date) : LeagueReportPeriod.month(YearMonth.from(date));
        return report(period, Instant.now(), division);
    }

    @Transactional
    public Booking save(Actor actor, UUID id, BookingDraft draft) {
        authorize(actor);
        require(id!=null && draft!=null && draft.league()!=null && draft.weekly()!=null,"operationsInput");
        division(draft.league());
        var existing = store.booking(id,true);
        require(existing.isEmpty() || (existing.get().state()==BookingState.DRAFT
                && Objects.equals(existing.get().version(),draft.version())),"version");
        require(existing.isPresent() || draft.version()==null,"version");
        var opens = time(draft.opens());
        var closes = time(draft.closes());
        var plays = time(draft.plays());
        require(opens.isBefore(closes) && closes.isBefore(plays) && plays.isAfter(Instant.now()),"operationsDate");
        require(!draft.weekly() || plays.isBefore(opens.plus(7, ChronoUnit.DAYS)),"operationsDate");
        var b = new Booking(id,draft.league(),content(draft.club(),80,true),content(draft.court(),32,true),
                content(draft.description(),500,false),opens,closes,plays,draft.weekly(),BookingState.DRAFT,
                existing.map(item -> item.version()+1).orElse(1));
        if (existing.isEmpty()) store.insertBooking(b); else store.updateBooking(b);
        return b;
    }

    @Transactional
    public Booking setActive(Actor actor, UUID id, boolean activate, int version) {
        authorize(actor);
        var b = store.booking(id,true).orElseThrow(() -> new Rejected("missing"));
        require(b.version()==version,"version");
        if (!activate) {
            require(b.state()==BookingState.ACTIVE && b.weekly(),"operationsInput");
            var paused = b.schedule(b.opens(),b.closes(),b.plays(),BookingState.PAUSED);
            store.updateBooking(paused);
            return paused;
        }
        require(b.state()==BookingState.DRAFT || b.state()==BookingState.PAUSED,"operationsInput");
        require(topic(b.league()).isPresent(),"operationsDestination");
        var next = b.schedule(b.opens(),b.closes(),b.plays(),BookingState.ACTIVE);
        if (b.weekly()) next=skipExpired(next,Instant.now());
        require(next.closes().isAfter(Instant.now()),"operationsDate");
        store.updateBooking(next);
        return next;
    }

    @Transactional
    public void editResult(Actor actor, UUID id, ResultEdit change) {
        authorize(actor);
        var poll = store.poll(id,true).orElseThrow(() -> new Rejected("missing"));
        require(poll.finished() && poll.version()==change.version(),"version");
        var selected = change.selected();
        require(selected!=null && selected.size()<=4 && new HashSet<>(selected).size()==selected.size(),"operationsInput");
        var candidates = leagueStore.players().stream().filter(p -> !p.archived()
                && Objects.equals(p.league(),poll.booking().league())).map(Player::ref).collect(Collectors.toSet());
        require(candidates.containsAll(selected),"players");
        String note=content(change.note(),600,false);
        if (poll.selected().equals(selected) && poll.note().equals(note)) return;
        var reserve = store.votes(poll.id(),poll.booking().league()).stream()
                .filter(ref -> !selected.contains(ref)).toList();
        finish(poll,selected,reserve,note);
    }

    @Transactional
    public String vote(long updateId, Callback callback, UUID pollId, boolean join, Instant now) {
        if (!enabled) return messages.text("inactive");
        var item = store.poll(pollId,true);
        if (item.isEmpty() || callback.from()==null || callback.message()==null || callback.message().chat()==null) {
            return messages.text("inactive");
        }
        var poll = item.get();
        var m = store.message(pollKey(pollId)).orElse(null);
        if (poll.finished() || !now.isBefore(poll.closes()) || m==null
                || m.destination().chatId()!=callback.message().chat().id()
                || !Objects.equals(m.telegramMessage(),callback.message().messageId())) {
            return messages.text("inactive");
        }
        long userId=callback.from().id();
        var ref=store.voter(poll.booking().league(),userId);
        if (ref.isEmpty()) return messages.text("notEligible");
        store.vote(pollId, ref.get(), userId, join, now, updateId);
        return messages.text(join?"accepted":"withdrawn");
    }

    @Transactional
    public boolean openNext(Instant now) {
        if (!enabled) return false;
        var next=store.dueBooking(now);
        if (next.isEmpty()) return false;
        var b=next.get();
        if (!b.closes().isAfter(now)) {
            store.updateBooking(b.weekly() ? skipExpired(b,now) : b.schedule(b.opens(),b.closes(),b.plays(),BookingState.DONE));
            return true;
        }
        if (topic(b.league()).isEmpty()) return false;
        var poll = new Poll(UUID.randomUUID(),b,b.closes(),b.plays(),false,List.of(),List.of(),"",1);
        store.insertPoll(poll);
        enqueue(pollKey(poll.id()),b.league(),messages.poll(poll,false),poll.id());
        store.updateBooking(b.weekly() ? advance(b,1) : b.schedule(b.opens(),b.closes(),b.plays(),BookingState.DONE));
        return true;
    }

    @Transactional
    public boolean closeNext(Instant now) {
        if (!enabled) return false;
        var next=store.duePoll(now);
        if (next.isEmpty()) return false;
        var poll=next.get();
        var votes=store.votes(poll.id(),poll.booking().league());
        int count=Math.min(4,votes.size());
        enqueue(pollKey(poll.id()),poll.booking().league(),messages.poll(poll,true),null);
        finish(poll,votes.subList(0,count),votes.subList(count,votes.size()),"");
        return true;
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public void queueReports(Instant now) {
        if (!enabled || !reportsEnabled) return;
        var today=LocalDate.ofInstant(now,CLUB_TIME);
        var week=LeagueReportPeriod.week(today);
        if (now.isBefore(week.firstPublication())) week=LeagueReportPeriod.week(today.minusWeeks(1));
        for (int division=1; division<=3; division++) {
            var monthly=LeagueReportPeriod.month(YearMonth.from(today));
            if (now.isBefore(monthly.end())) monthly=LeagueReportPeriod.month(monthly.month().minusMonths(1));
            queueIfDue(week,now,division);
            queueIfDue(monthly,now,division);
        }
    }

    private void queueIfDue(LeagueReportPeriod period, Instant now, int division) {
        String key=period.key()+":"+division+":";
        var firstLocal=LocalDate.ofInstant(period.firstPublication(),CLUB_TIME);
        var today=LocalDate.ofInstant(now,CLUB_TIME);
        boolean firstDay = !today.isAfter(firstLocal.plusDays(period.kind()==Kind.WEEK ? 1 : 0));
        if (now.isBefore(period.firstPublication()) || (!firstDay && !store.messageExists(key+0))
                || today.isAfter(period.after().plusDays(6)) || topic(division).isEmpty()) return;
        var through = now.isBefore(period.end()) ? period.firstPublication() : period.end();
        if (leagueStore.cutoff(false).filter(cutoff -> cutoff.isBefore(through)).isEmpty()) return;
        var result=report(period,through,division);
        var parts=messages.reports(division,result);
        for (int index=0; index<parts.size(); index++) enqueue(key+index,division,parts.get(index),null);
        for (int index=parts.size(); store.messageExists(key+index); index++) {
            String replacement=messages.text("superseded");
            enqueue(key+index,division,new LeagueOperationMessages.Content(replacement,null),null);
        }
    }

    private LeagueReport report(LeagueReportPeriod period, Instant now, int division) {
        Instant asOf=min(now,period.end());
        require(asOf.isAfter(period.start()) && leagueStore.cutoff(false).filter(c -> !c.isAfter(asOf)).isPresent(),
                "operationsDate");
        return LeagueReport.calculate(period,asOf,division,store.rosterAt(asOf),leagueStore.archiveGames(),
                leagueStore.liveGames(),leagueStore.ratingAdjustments());
    }

    private void finish(Poll poll, List<String> selected, List<String> reserve, String note) {
        var result=new Poll(poll.id(),poll.booking(),poll.closes(),poll.plays(),true,
                List.copyOf(selected),List.copyOf(reserve),note,poll.version()+1);
        var roster=leagueStore.players().stream().collect(Collectors.toMap(Player::ref,Function.identity()));
        var linked=connections.connections(roster.values().stream().map(Player::accountId).filter(Objects::nonNull).distinct().toList());
        store.finishPoll(result);
        enqueue(resultKey(result.id()),result.booking().league(),messages.result(result,roster,linked),null);
    }

    private void enqueue(String key,int division,LeagueOperationMessages.Content content,UUID poll) {
        var destination=store.message(key).map(Message::destination).or(() -> topic(division));
        destination.ifPresent(to -> store.enqueue(key,to,content.text(),content.html(),poll));
    }

    private Optional<Destination> topic(int division) {
        return routes.destinations().containsKey(division) ? routes.destination(division) : Optional.empty();
    }

    private String status(String key) { return store.message(key).map(Message::status).orElse(null); }

    private static Booking skipExpired(Booking b, Instant now) {
        if (b.closes().isAfter(now)) return b;
        long weeks=ChronoUnit.WEEKS.between(LocalDate.ofInstant(b.closes(),CLUB_TIME),LocalDate.ofInstant(now,CLUB_TIME));
        var next=advance(b,weeks);
        return next.closes().isAfter(now) ? next : advance(next,1);
    }

    private static Booking advance(Booking b,long weeks) {
        return b.schedule(plusWeeks(b.opens(),weeks),plusWeeks(b.closes(),weeks),plusWeeks(b.plays(),weeks),BookingState.ACTIVE);
    }

    private static Instant plusWeeks(Instant time,long weeks) { return time.atZone(CLUB_TIME).plusWeeks(weeks).toInstant(); }
    private static Instant min(Instant a,Instant b) { return a.isBefore(b) ? a : b; }
    private static Instant time(LocalDateTime value) {
        require(value!=null,"operationsDate");
        return value.atZone(CLUB_TIME).toInstant();
    }
    private static void division(int value) { require(value>=1 && value<=3,"operationsInput"); }
    private static String content(String text,int length,boolean required) {
        String value=text==null?"":text.strip();
        require(value.length()<=length && (!required || !value.isEmpty()),"operationsInput");
        return value;
    }
    private void authorize(Actor actor) { require(enabled && league.canManageRoster(actor),"forbidden"); }
    private static void require(boolean allowed,String key) { if (!allowed) throw new Rejected(key); }
    private static String pollKey(UUID poll) { return "poll:"+poll; }
    private static String resultKey(UUID poll) { return "result:"+poll; }

    public record Dashboard(List<Booking> bookings,List<PollSummary> polls,boolean telegramReady) {}
    public record PollSummary(UUID id,UUID bookingId,String club,String court,Instant plays,Instant closes,
                              boolean finished,int version,List<String> selected,List<String> reserve,String note,
                              String pollStatus,String resultStatus) {}
    public record BookingDraft(Integer league,String club,String court,String description,LocalDateTime opens,
                               LocalDateTime closes,LocalDateTime plays,Boolean weekly,Integer version) {}
    public record ResultEdit(int version,List<String> selected,String note) {}
}
