package com.padle.core.web.admin;

import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.telegram.TelegramModels.ConnectionStatistics;
import com.padle.core.padelcoreservice.telegram.TelegramModels.Summary;
import com.padle.core.padelcoreservice.telegram.TelegramConfirmationModels;

public interface AdminTelegramActions {
    ConnectionStatistics connections();

    Summary overview(long id, Owner owner);

    Summary request(long id, Owner owner);

    TelegramConfirmationModels.Preview preview(long id, Owner owner);

    Summary send(long id, Owner owner, TelegramConfirmationModels.Send command);

    void summary(Owner owner);
}
