package com.padle.core.web.admin;

import com.padle.core.application.vouchers.VoucherService;
import com.padle.core.application.vouchers.VoucherDispatch;
import com.padle.core.application.vouchers.VoucherService.Context;
import com.padle.core.application.vouchers.VoucherService.Register;
import com.padle.core.application.vouchers.VoucherService.Review;
import com.padle.core.padelcoreservice.model.Owner;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

import static com.padle.core.application.vouchers.VoucherAwards.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/admin/tournaments/{id}/vouchers")
@PreAuthorize("hasAnyRole('OWNER', 'SUPER_ADMIN', 'ORGANIZER', 'ADMIN', 'CLUB_ADMIN')")
public class PrizeVoucherController {
    private final AdminTournamentAccess access;
    private final VoucherService service;
    private final VoucherDispatch delivery;

    @GetMapping
    public ResponseEntity<Context> context(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, id);
        return response(service.context(id));
    }

    @GetMapping("/register")
    public ResponseEntity<Register> register(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, id);
        return response(service.register(id));
    }

    @PostMapping("/preview")
    public ResponseEntity<Review> preview(@PathVariable long id, @AuthenticationPrincipal Owner owner,
                                          @RequestBody Draft draft) {
        access.assertCanManageTournament(owner, id);
        return response(service.review(id, draft));
    }

    @PostMapping("/issue")
    public ResponseEntity<Register> issue(@PathVariable long id, @AuthenticationPrincipal Owner owner,
                                          @RequestBody Confirmation confirmation) {
        access.assertCanManageTournament(owner, id);
        return response(service.issue(id, owner.getId(), confirmation));
    }

    @PostMapping("/{code}/replacement/preview")
    public ResponseEntity<Review> replacement(@PathVariable long id, @PathVariable UUID code,
                                               @AuthenticationPrincipal Owner owner, @RequestBody Draft draft) {
        access.assertCanManageTournament(owner, id);
        return response(service.reviewReplacement(id, code, draft));
    }

    @PostMapping("/{code}/replacement")
    public ResponseEntity<Register> replace(@PathVariable long id, @PathVariable UUID code,
                                             @AuthenticationPrincipal Owner owner, @RequestBody Confirmation command) {
        access.assertCanManageTournament(owner, id);
        return response(service.replace(id, owner.getId(), code, command));
    }

    @GetMapping("/deliveries")
    public ResponseEntity<VoucherDispatch.Report> deliveries(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, id);
        return response(delivery.report(id));
    }

    @PostMapping("/{code}/telegram")
    public ResponseEntity<VoucherDispatch.Report> telegram(@PathVariable long id, @PathVariable UUID code,
            @AuthenticationPrincipal Owner owner, @RequestBody VoucherDispatch.Command command) {
        access.assertCanManageTournament(owner, id);
        return response(delivery.send(id, owner.getId(), code, command));
    }

    @PostMapping("/{code}/whatsapp")
    public ResponseEntity<VoucherDispatch.Chat> whatsapp(@PathVariable long id, @PathVariable UUID code,
            @AuthenticationPrincipal Owner owner, @RequestBody VoucherDispatch.Command command) {
        access.assertCanManageTournament(owner, id);
        return response(delivery.whatsapp(id, owner.getId(), code, command));
    }

    @PostMapping("/{code}/history")
    public ResponseEntity<Register> change(@PathVariable long id, @PathVariable UUID code,
                                          @AuthenticationPrincipal Owner owner, @RequestBody Change change) {
        access.assertCanManageTournament(owner, id);
        return response(service.change(id, owner.getId(), code, change));
    }

    @GetMapping("/{code}/png")
    public ResponseEntity<byte[]> png(@PathVariable long id, @PathVariable UUID code,
                                      @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, id);
        return file(service.png(id, code), MediaType.IMAGE_PNG, code + ".png");
    }

    @GetMapping("/zip")
    public ResponseEntity<byte[]> zip(@PathVariable long id, @AuthenticationPrincipal Owner owner) {
        access.assertCanManageTournament(owner, id);
        return file(service.zip(id), MediaType.parseMediaType("application/zip"), "1-Padel-" + id + ".zip");
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<byte[]> file(byte[] bytes, MediaType type, String name) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(bytes);
    }

    public record ErrorCode(Failure code) {}

    @ExceptionHandler(Rejected.class)
    public ResponseEntity<ErrorCode> rejected(Rejected error) {
        var status = switch (error.reason) {
            case NOT_FOUND -> HttpStatus.NOT_FOUND;
            case TEMPLATE_DENIED -> HttpStatus.FORBIDDEN;
            case INVALID -> HttpStatus.BAD_REQUEST;
            default -> HttpStatus.CONFLICT;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(new ErrorCode(error.reason));
    }
}
