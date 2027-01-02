package com.padle.core.web.player;

import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.dto.RegistroRequestDto;

public interface PlayerSignup {
    PlayerResponseDto register(RegistroRequestDto request);
}
