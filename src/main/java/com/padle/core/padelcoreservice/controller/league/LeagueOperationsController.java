package com.padle.core.padelcoreservice.controller.league;

import com.padle.core.application.league.LeagueOperationsStore.Booking;
import com.padle.core.application.league.LeagueReport;
import com.padle.core.application.league.LeagueReportPeriod.Kind;
import com.padle.core.padelcoreservice.controller.league.LeagueService.Rejected;
import com.padle.core.padelcoreservice.league.LeagueOperations;
import com.padle.core.padelcoreservice.league.LeagueOperations.BookingDraft;
import com.padle.core.padelcoreservice.league.LeagueOperations.Dashboard;
import com.padle.core.padelcoreservice.league.LeagueOperations.ResultEdit;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/league/operations")
public class LeagueOperationsController {
    private final LeagueOperations operations;

    public LeagueOperationsController(LeagueOperations operations) { this.operations=operations; }

    @GetMapping
    public ResponseEntity<Dashboard> dashboard(Authentication user,@RequestParam int league) {
        return view(operations.dashboard(LeagueController.actor(user),league));
    }

    @GetMapping("/report")
    public ResponseEntity<LeagueReport> report(Authentication user,@RequestParam int league,
                                               @RequestParam Kind kind,@RequestParam LocalDate date) {
        return view(operations.preview(LeagueController.actor(user),league,kind,date));
    }

    @PostMapping("/bookings/{id}")
    public ResponseEntity<Booking> save(Authentication user,@PathVariable UUID id,@RequestBody BookingDraft draft) {
        return view(operations.save(LeagueController.actor(user),id,draft));
    }

    @PostMapping("/bookings/{id}/activation")
    public ResponseEntity<Booking> launch(Authentication user,@PathVariable UUID id,@RequestBody Activation request) {
        if (request.active()==null) throw new Rejected("operationsInput");
        return view(operations.setActive(LeagueController.actor(user),id,request.active(),request.version()));
    }

    @PostMapping("/polls/{id}/result")
    public ResponseEntity<Void> result(Authentication user,@PathVariable UUID id,@RequestBody ResultEdit request) {
        operations.editResult(LeagueController.actor(user),id,request);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(Rejected.class)
    public ResponseEntity<Map<String,String>> reject(Rejected exception) { return LeagueController.rejection(exception); }

    private static <T> ResponseEntity<T> view(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record Activation(Boolean active,int version) {}
}
