package com.padle.core.integrations.telegram;

import com.padle.core.application.receipts.ReceiptData.RegistrationRef;
import com.padle.core.application.telegram.PlayerTelegramApi.Button;
import java.util.List;
import java.util.Locale;

public interface TelegramReceiptButtons {
    List<List<Button>> buttons(RegistrationRef registration, long playerId, Locale locale);
    List<List<Button>> confirmationButtons(long tournamentId, long playerId, Locale locale);
    List<List<Button>> confirmationActions(long tournamentId, long playerId, Locale locale);
}
