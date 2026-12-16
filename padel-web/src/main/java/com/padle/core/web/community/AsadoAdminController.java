package com.padle.core.web.community;

import com.padle.core.application.community.AsadoService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin/community/asado")
@PreAuthorize("hasAnyRole('OWNER','SUPER_ADMIN','ORGANIZER','ADMIN','CLUB_ADMIN')")
@RequiredArgsConstructor
public class AsadoAdminController {
    private final AsadoService asado;
    private final CommunityAccess access;
    private final AsadoMapper mapper;

    @ModelAttribute
    public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping
    public AsadoDtos.Register register(@AuthenticationPrincipal Object principal) {
        access.assertCanManageTournament(principal, asado.settings().tournamentId());
        var result = asado.register();
        return new AsadoDtos.Register(result.signups().stream().map(mapper::signup).toList(), result.totals());
    }

    @PutMapping("/{playerId}/payment")
    public AsadoDtos.Signup payment(@AuthenticationPrincipal Object principal, @PathVariable long playerId,
                                   @Valid @RequestBody AsadoDtos.Payment input) {
        long organizerId = access.organizerId(principal, asado.settings().tournamentId());
        return mapper.signup(asado.payment(playerId, input.amount(), input.version(), organizerId));
    }
}
