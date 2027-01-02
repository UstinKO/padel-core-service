package com.padle.core.padelcoreservice.mapper;

import com.padle.core.padelcoreservice.dto.TournamentRegistrationDto;
import com.padle.core.padelcoreservice.dto.LookingForPartnerDto;
import com.padle.core.application.registration.TournamentRegistrations.View;
import com.padle.core.application.tournament.Nivel;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import org.springframework.context.annotation.Primary;

@Primary
@Mapper(componentModel = "spring", imports = Nivel.class, unmappedTargetPolicy = ReportingPolicy.IGNORE)
public interface TournamentRegistrationMapper {
    com.padle.core.web.registration.ReserveActions.Preview toPreview(
            com.padle.core.application.registration.PairTournamentRegistration.Reserve source);


    @Mapping(source = "player.id", target = "playerId")
    @Mapping(source = "player.nombre", target = "playerNombre")
    @Mapping(source = "player.apellido", target = "playerApellido")
    @Mapping(source = "player.email", target = "playerEmail")
    @Mapping(source = "player.telefono", target = "playerPhone")
    @Mapping(source = "player.telegramUsername", target = "playerTelegram")
    @Mapping(target = "playerNivel", expression = "java(Nivel.orNullIfSinEspecificar(registration.player().nivelJugador()))")
    @Mapping(source = "tournamentId", target = "tournamentId")
    @Mapping(source = "tournamentNombre", target = "tournamentNombre")
    @Mapping(source = "partner.id", target = "partnerId")
    @Mapping(target = "partnerNivel", expression = "java(getPartnerNivel(registration))")
    @Mapping(target = "partnerNombre", expression = "java(getPartnerNombre(registration))")
    @Mapping(target = "partnerApellido", expression = "java(getPartnerApellido(registration))")
    @Mapping(target = "partnerEmail", expression = "java(getPartnerEmail(registration))")
    @Mapping(target = "partnerPhone", source = "partnerPhone")
    @Mapping(target = "partnerTelegram", expression = "java(getPartnerTelegram(registration))")
    @Mapping(target = "partnerRegistered", expression = "java(registration.partner() != null)")
    @Mapping(source = "shareContacts", target = "shareContacts")
    @Mapping(source = "pairableSolo", target = "pairableSolo")
    @Mapping(source = "player.playingSide", target = "playerPlayingSide")
    @Mapping(source = "partner.playingSide", target = "partnerPlayingSide")
    TournamentRegistrationDto toDto(View registration);

    @Mapping(target = "registrationId", source = "id")
    @Mapping(target = "playerId", source = "player.id")
    @Mapping(target = "playerName", expression = "java(registration.player().getNombreCompleto())")
    @Mapping(target = "nivel", expression = "java(Boolean.TRUE.equals(registration.mostrarNivel()) ? registration.player().nivelJugador().name() : null)")
    @Mapping(target = "playingSide", expression = "java(Boolean.TRUE.equals(registration.mostrarNivel()) ? registration.player().playingSide() : null)")
    @Mapping(target = "telegramUsername", expression = "java(Boolean.TRUE.equals(registration.shareContacts()) ? registration.player().telegramUsername() : null)")
    @Mapping(target = "telefono", expression = "java(Boolean.TRUE.equals(registration.shareContacts()) ? registration.player().telefono() : null)")
    LookingForPartnerDto toLookingDto(View registration);

    default Nivel getPartnerNivel(View registration) {
        return registration.partner() == null ? null : Nivel.orNullIfSinEspecificar(registration.partner().nivelJugador());
    }

    default String getPartnerNombre(View registration) {
        if (registration.partner() != null) {
            return registration.partner().nombre();
        }
        return registration.partnerFirstName();
    }

    default String getPartnerApellido(View registration) {
        if (registration.partner() != null) {
            return registration.partner().apellido();
        }
        return registration.partnerLastName();
    }

    default String getPartnerEmail(View registration) {
        if (registration.partner() != null) {
            return registration.partner().email();
        }
        return registration.partnerEmail();
    }

    // Тот же порядок приоритета, что у getPartnerNombre/getPartnerEmail — живая связь
    // partner, если она уже проставлена, иначе «сырое» поле (снимок контакта на момент регистрации).
    default String getPartnerTelegram(View registration) {
        if (registration.partner() != null) {
            return registration.partner().telegramUsername();
        }
        return registration.partnerTelegram();
    }
}