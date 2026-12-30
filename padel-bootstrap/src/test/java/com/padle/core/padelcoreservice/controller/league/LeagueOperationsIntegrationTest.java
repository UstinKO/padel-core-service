package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueOperationsStore;
import com.padle.core.application.league.LeagueOperationsStore.BookingState;
import com.padle.core.application.league.LeagueReportPeriod;
import com.padle.core.application.league.LeagueStore;
import com.padle.core.application.league.LeagueStore.Score;
import com.padle.core.application.telegram.PlayerTelegramApi.Callback;
import com.padle.core.application.telegram.PlayerTelegramApi.Chat;
import com.padle.core.application.telegram.PlayerTelegramApi.Message;
import com.padle.core.application.telegram.PlayerTelegramApi.User;
import com.padle.core.application.league.LeagueService;
import com.padle.core.application.league.LeagueService.Actor;
import com.padle.core.application.league.LeagueOperations;
import com.padle.core.application.league.LeagueOperations.BookingDraft;
import com.padle.core.application.league.LeagueOperations.ResultEdit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.padle.core.application.league.LeagueReportPeriod.CLUB_TIME;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(properties = {
        "recaptcha.enabled=false", "app.auth.google-enabled=false",
        "app.league.operations.enabled=true", "app.league.operations.reports-enabled=true",
        "telegram.players.enabled=false", "telegram.players.bot-token=",
        "app.league.roster-owner-id=41001", "app.league.telegram.enabled=true",
        "app.league.telegram.language=ru",
        "app.league.telegram.destinations.1.chat-id=-100999001", "app.league.telegram.destinations.1.thread-id=91",
        "app.league.telegram.destinations.2.chat-id=-100999001", "app.league.telegram.destinations.2.thread-id=92",
        "app.league.telegram.destinations.3.chat-id=-100999001", "app.league.telegram.destinations.3.thread-id=93"
})
@Transactional
class LeagueOperationsIntegrationTest {
    private static final Actor OWNER = new Actor(null,"owner",true,41001L);
    @Autowired LeagueOperations operations;
    @Autowired LeagueOperationsStore store;
    @Autowired LeagueStore games;
    @Autowired JdbcTemplate jdbc;

    @Test
    void recurringSignupOnlyAcceptsMembersInOrderAndEditsTheSameResult() {
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true,now()-interval '20 days','ops-booking-fixture')");
        for(int id=1;id<=7;id++) member(id,id==7?2:1);
        jdbc.update("INSERT INTO community_league_roster_delegate(singleton,account_id,granted_by) VALUES (true,41002,41001)");
        Actor helper=new Actor(41002L,"helper",false);
        var now=Instant.now().truncatedTo(ChronoUnit.SECONDS);
        var opens=now.minusSeconds(10);
        var closes=now.plusSeconds(120);
        var plays=now.plusSeconds(7200);
        var draft=new BookingDraft(1,"Arena","3","Liga del martes",local(opens),local(closes),local(plays),true,null);
        UUID bookingId=UUID.randomUUID();
        assertThatThrownBy(()->operations.save(new Actor(41003L,"member",false),bookingId,draft)).hasMessage("forbidden");
        var saved=operations.save(helper,bookingId,draft);
        assertThat(operations.openNext(now)).isFalse();
        operations.setActive(OWNER,bookingId,true,saved.version());
        assertThat(operations.openNext(now)).isTrue();
        assertThat(operations.openNext(now)).isFalse();
        var next=operations.dashboard(OWNER,1).bookings().get(0);
        assertThat(next.state()).isEqualTo(BookingState.ACTIVE);
        assertThat(local(next.plays())).isEqualTo(local(plays).plusWeeks(1));

        var message=store.claim().orElseThrow();
        store.finishMessage(message.key(),message.version(),"SENT",900L);
        UUID poll=operations.dashboard(helper,1).polls().get(0).id();
        assertThat(message.action()).isEqualTo(poll);
        assertThat(message.destination().threadId()).isEqualTo(91);
        assertThat(operations.vote(18,callback(1,901),poll,true,now)).contains("закрыта");
        assertThat(operations.vote(19,callback(7,900),poll,true,now)).contains("Подключите");
        for (int id=1;id<=6;id++) operations.vote(20+id,callback(id,900),poll,true,now.plusSeconds(id));
        operations.vote(28,callback(1,900),poll,false,now.plusSeconds(8));
        operations.vote(29,callback(1,900),poll,true,now.plusSeconds(9));
        operations.vote(30,callback(2,900),poll,true,now.plusSeconds(10));
        operations.vote(28,callback(1,900),poll,false,now.plusSeconds(8));

        assertThat(operations.closeNext(closes)).isTrue();
        assertThat(operations.closeNext(closes)).isFalse();
        var result=operations.dashboard(helper,1).polls().get(0);
        assertThat(result.selected()).containsExactly("D2","D3","D4","D5");
        assertThat(result.reserve()).containsExactly("D6","D1");
        var resultMessage=store.message("result:"+poll).orElseThrow();
        var closing=store.claim().orElseThrow();
        store.finishMessage(closing.key(),closing.version(),"SENT",900L);
        var resultClaim=store.claim().orElseThrow();
        assertThat(resultClaim.key()).isEqualTo(resultMessage.key());
        store.finishMessage(resultClaim.key(), resultClaim.version(),"SENT",901L);

        operations.editResult(helper,poll,new ResultEdit(result.version(),List.of("D2","D3","D4","D6"),"Замена в составе"));
        var edited=store.message(resultMessage.key()).orElseThrow();
        assertThat(edited.telegramMessage()).isEqualTo(901L);
        assertThat(edited.html()).contains("Замена в составе","tg://user?id=90006");
        operations.setActive(helper,bookingId,false,next.version());
        assertThat(operations.openNext(next.opens())).isFalse();
    }

    @Test
    void reportUpdatesSundayPublicationAndAssignsBoundaryWeekToMonth() {
        jdbc.update("INSERT INTO community_league_snapshot VALUES (true,'2026-11-01T00:00:00Z','ops-report-fixture')");
        for(int id=1;id<=4;id++) member(id,1);
        var week=LeagueReportPeriod.week(LocalDate.of(2027,1,3));
        var month=LeagueReportPeriod.month(YearMonth.of(2026,12));
        assertThat(month.first()).isEqualTo(LocalDate.of(2026,11,30));
        assertThat(month.after()).isEqualTo(LocalDate.of(2027,1,4));
        assertThat(LeagueReportPeriod.month(YearMonth.of(2026,10)).first()).isEqualTo(LocalDate.of(2026,10,5));
        var opens=week.firstPublication().minusSeconds(3000);
        addGame(opens,List.of(500,500,500,500),List.of(515,515,485,485));
        var missedWeek=LeagueReportPeriod.week(week.first().minusDays(1));
        operations.queueReports(missedWeek.end().plusSeconds(300));
        assertThat(store.message(missedWeek.key()+":1:0")).isEmpty();
        operationMessage(week, week.firstPublication(),"Игроки недели");
        var previous=store.message(week.key()+":1:0").orElseThrow();
        var delivered=store.claim().orElseThrow();
        store.finishMessage(delivered.key(),delivered.version(),"SENT",990L);
        addGame(week.firstPublication().plusSeconds(1500),List.of(515,515,485,485),List.of(527,527,473,473));
        operations.queueReports(week.firstPublication().plusSeconds(1600));
        assertThat(store.message(previous.key()).orElseThrow().version()).isEqualTo(previous.version());
        operations.queueReports(week.end().plusSeconds(300));
        var finalWeekly=store.message(previous.key()).orElseThrow();
        assertThat(finalWeekly.telegramMessage()).isEqualTo(990L);
        assertThat(finalWeekly.text()).contains("527","+27").doesNotContain("на 3 янв.");
        assertThat(store.message(month.key()+":1:0").orElseThrow().text()).contains("+27");
    }

    private void operationMessage(LeagueReportPeriod week, Instant time, String heading) {
        operations.queueReports(time);
        var message=store.message(week.key()+":1:0").orElseThrow();
        assertThat(message.text()).contains(heading,"+15");
    }

    private void member(int id,int division) {
        long account=41000L+id;
        jdbc.update("""
                INSERT INTO player_padel_db (id,nombre,apellido,email,password_hash,fecha_registro,fecha_actualizacion,
                    email_confirmado,activo,nivel_jugador,preferred_locale)
                VALUES (?,'Fixture','Player',?,'fixture',now(),now(),true,true,'C7','ru')
                """,account,"operations"+id+"@example.test");
        jdbc.update("INSERT INTO player_telegram_connections(player_id,user_id,chat_id) VALUES (?,?,?)",
                account,90000L+id,90000L+id);
        jdbc.update("INSERT INTO community_league_player(ref,label,league,baseline,archived,account_id) VALUES (?,?,?,?,false,?)",
                "D"+id,"Player "+id,division,500,account);
    }

    private void addGame(Instant time,List<Integer> before,List<Integer> after) {
        var day=UUID.randomUUID();
        games.insertDay(day,null,"fixture",time);
        var id=day+"-1";
        games.insertGame(id,day,1,time,new Score(List.of("D1","D2","D3","D4"),6,2));
        games.saveRating(id,before,after);
    }

    private static Callback callback(int id,long messageId) {
        return new Callback("test",new User(90000L+id),new Message(messageId,null,new Chat(-100999001,"supergroup"),""),"lo");
    }

    private static LocalDateTime local(Instant value) { return LocalDateTime.ofInstant(value,CLUB_TIME); }
}
