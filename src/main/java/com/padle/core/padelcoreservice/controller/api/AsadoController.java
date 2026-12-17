package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.community.AsadoModels.Input;
import com.padle.core.application.community.AsadoService;
import com.padle.core.padelcoreservice.dto.AsadoDtos;
import com.padle.core.padelcoreservice.mapper.AsadoMapper;
import com.padle.core.padelcoreservice.service.AccountService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/players/me/asado")
@PreAuthorize("hasRole('PLAYER')")
@RequiredArgsConstructor
public class AsadoController {
    private final AsadoService asado;
    private final AccountService accounts;
    private final AsadoMapper mapper;

    @ModelAttribute
    public void noStore(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping
    public AsadoDtos.Overview overview(Authentication authentication) {
        var result = asado.overview(accounts.player(authentication).id());
        return new AsadoDtos.Overview(result.settings(), result.signup().map(mapper::signup));
    }

    @PutMapping
    public AsadoDtos.Signup save(Authentication authentication, @Valid @RequestBody AsadoDtos.Save input) {
        return mapper.signup(asado.save(accounts.player(authentication).id(),
                new Input(input.telegram(), input.people(), input.paymentMethod(), input.version(),
                        input.smallPortions(), input.standardPortions())));
    }

    @PostMapping("/cancel")
    public AsadoDtos.Signup cancel(Authentication authentication, @Valid @RequestBody AsadoDtos.Cancel input) {
        return mapper.signup(asado.cancel(accounts.player(authentication).id(), input.version()));
    }
}
