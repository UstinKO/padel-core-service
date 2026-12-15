package com.padle.core.web.admin;

import com.padle.core.application.receipts.ReceiptData.Receipt;
import com.padle.core.application.registration.ManualPaymentCommands.Confirmation;
import com.padle.core.application.registration.PaymentMethod;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/tournaments/{tournament}/receipts")
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
public class PaymentReceiptController {
    private final PaymentReceiptActions receipts;

    public PaymentReceiptController(PaymentReceiptActions receipts) {
        this.receipts = receipts;
    }

    @GetMapping
    public ResponseEntity<List<Receipt>> list(Authentication authentication, @PathVariable long tournament) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipts.list(authentication, tournament));
    }

    @GetMapping("/{id}/file")
    public ResponseEntity<byte[]> file(Authentication authentication, @PathVariable long tournament, @PathVariable UUID id) {
        var file = receipts.file(authentication, tournament, id);
        String extension = switch (file.contentType()) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            default -> ".pdf";
        };
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(file.contentType()))
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename("receipt-" + id + extension).build().toString())
                .body(file.content());
    }

    @PostMapping("/{id}/accept")
    public ResponseEntity<Receipt> accept(Authentication authentication, @PathVariable long tournament,
                                          @PathVariable UUID id, @Valid @RequestBody AcceptRequest decision) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipts.accept(authentication, tournament, id,
                new Confirmation(decision.amount(), decision.currency(), decision.method())));
    }

    @PostMapping("/{id}/reject")
    public ResponseEntity<Receipt> reject(Authentication authentication, @PathVariable long tournament,
                                          @PathVariable UUID id, @Valid @RequestBody RejectRequest decision) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipts.reject(authentication, tournament, id, decision.reason()));
    }

    public record AcceptRequest(@NotNull @DecimalMin("0.01") @Digits(integer = 8, fraction = 2) BigDecimal amount,
                                @NotBlank @Pattern(regexp = "ARS|USD|USDT") String currency,
                                @NotNull PaymentMethod method) {}

    public record RejectRequest(@NotBlank @Size(max = 500) String reason) {}
}
