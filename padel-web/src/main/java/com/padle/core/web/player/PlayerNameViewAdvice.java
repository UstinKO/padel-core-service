package com.padle.core.web.player;

import lombok.RequiredArgsConstructor;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

/** Флаг формы передаётся обычным значением, без bean-вызовов в script-атрибутах. */
@ControllerAdvice
@RequiredArgsConstructor
public class PlayerNameViewAdvice {
    private final Environment environment;

    @ModelAttribute("latinPlayerNamesEnabled")
    public boolean latinPlayerNamesEnabled() {
        return environment.getProperty("app.players.latin-names.enabled", Boolean.class, false);
    }
}
