package com.padle.core.web.telegram;

import com.padle.core.application.identity.OwnerAccount;
import com.padle.core.application.telegram.TelegramParticipationSummary;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramModels;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface TelegramCampaignWebMapper {
    @Mapping(target = "clubIds", defaultExpression = "java(java.util.Set.of())")
    OwnerAccount account(Owner source);

    TelegramModels.Summary summary(TelegramParticipationSummary source);

    com.padle.core.application.telegram.TelegramAudienceModels.Selection selection(TelegramAudienceModels.Selection input);

    TelegramAudienceModels.Audience audience(com.padle.core.application.telegram.TelegramAudienceModels.Audience source);

    TelegramAudienceModels.Preview preview(com.padle.core.application.telegram.TelegramAudienceModels.Preview source);

    com.padle.core.application.telegram.CampaignModels.Action action(CampaignModels.Action input);

    com.padle.core.application.telegram.CampaignModels.Prepare prepare(CampaignModels.Prepare input);

    CampaignModels.Prepared prepared(com.padle.core.application.telegram.CampaignModels.Prepared source);

    CampaignModels.Translated translated(com.padle.core.application.telegram.CampaignModels.Translated source);

    CampaignModels.View view(com.padle.core.application.telegram.CampaignModels.View source);

    com.padle.core.application.telegram.TelegramConfirmationModels.Send confirmation(
            com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.Send source);

    com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels.Preview confirmation(
            com.padle.core.application.telegram.TelegramConfirmationModels.Preview source);
}
