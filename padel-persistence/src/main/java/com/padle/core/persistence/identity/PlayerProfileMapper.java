package com.padle.core.persistence.identity;

import com.padle.core.application.identity.PlayerProfiles.NewPlayer;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.identity.PlayerProfiles.ProfileUpdate;
import com.padle.core.application.identity.PlayerSidePreferences.Participant;
import com.padle.core.application.identity.PlayerSidePreferences.State;
import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface PlayerProfileMapper {

    Profile toProfile(PlayerPadel player);

    @Mapping(target = "playerId", source = "id")
    @Mapping(target = "level", source = "nivelJugador")
    Participant toParticipant(PlayerPadel player);

    @Mapping(target = "promptAfter", source = "playingSidePromptAfter")
    State toSideState(PlayerPadel player);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "playingSide", source = "playingSide")
    @Mapping(target = "nivelJugador", source = "nivelJugador")
    @Mapping(target = "playingSidePromptAfter", source = "promptAfter")
    void updateSideState(State state, @MappingTarget PlayerPadel player);

    @Mapping(target = "id", ignore = true)
    @Mapping(target = "fechaRegistro", ignore = true)
    @Mapping(target = "fechaActualizacion", ignore = true)
    @Mapping(target = "emailConfirmado", constant = "true")
    @Mapping(target = "fechaConfirmacionEmail", source = "confirmedAt")
    @Mapping(target = "codigoConfirmacion", ignore = true)
    @Mapping(target = "activo", constant = "true")
    @Mapping(target = "telegramChatId", ignore = true)
    @Mapping(target = "playingSidePromptAfter", ignore = true)
    PlayerPadel toEntity(NewPlayer player);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "nombre", source = "nombre")
    @Mapping(target = "apellido", source = "apellido")
    @Mapping(target = "email", source = "email")
    @Mapping(target = "telefono", source = "telefono")
    @Mapping(target = "telegramUsername", source = "telegramUsername")
    @Mapping(target = "nivelJugador", source = "nivelJugador")
    @Mapping(target = "preferredLocale", source = "preferredLocale")
    void update(ProfileUpdate update, @MappingTarget PlayerPadel player);
}
