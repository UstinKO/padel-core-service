package com.padle.core.web.player;

import com.padle.core.application.identity.PlayingSide;
import com.padle.core.application.tournament.Nivel;

public record PlayerProfileResponse(Long id, String nombre, String apellido, String email, String telefono,
                                    String telegramUsername, Nivel nivelJugador, String preferredLocale,
                                    boolean guestAccount, boolean oauth2User, PlayingSide playingSide) {}
