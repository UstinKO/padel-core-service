package com.padle.core.web.discovery;

import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.List;

/** Публичное анонимное чтение расписания турниров для мобильного клиента. */
@RestController
@RequestMapping("/api/public/tournaments")
public class PublicTournamentController {
    private final TournamentSchedule schedule;

    public PublicTournamentController(TournamentSchedule schedule) {
        this.schedule = schedule;
    }

    @GetMapping
    public ResponseEntity<List<PublicTournamentDto>> list() {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(schedule.list());
    }

    @GetMapping("/{id}")
    public ResponseEntity<PublicTournamentDto> details(@PathVariable Long id) {
        var tournament = schedule.details(id).orElseThrow(TournamentNotFound::new);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tournament);
    }

    @ExceptionHandler(TournamentNotFound.class)
    public ResponseEntity<ApiError> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(new ApiError("TOURNAMENT_NOT_FOUND"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> invalidId() {
        return ResponseEntity.badRequest().body(new ApiError("INVALID_TOURNAMENT_ID"));
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<ApiError> unavailable() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(new ApiError("SCHEDULE_UNAVAILABLE"));
    }

    public record ApiError(String code) {}

    private static final class TournamentNotFound extends RuntimeException {}
}
