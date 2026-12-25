package com.padle.core.integrations.telegram;

import com.padle.core.application.receipts.ReceiptData.File;
import com.padle.core.application.telegram.PlayerTelegramFileDownload;
import com.padle.core.application.receipts.ReceiptFiles;
import org.springframework.web.client.RestClientException;

public class PlayerTelegramFiles {
    private final PlayerTelegramFileDownload files;

    public PlayerTelegramFiles(PlayerTelegramFileDownload files) {
        this.files = files;
    }

    public File download(String fileId) {
        try {
            return ReceiptFiles.validate(files.download(fileId, ReceiptFiles.MAX_BYTES));
        } catch (PlayerTelegramFileDownload.InvalidFile invalid) {
            throw ReceiptFiles.invalid();
        } catch (PlayerTelegramFileDownload.Unavailable unavailable) {
            // HTTP-исключение Telegram могло содержать токен.
            throw new RestClientException("Файл временно недоступен");
        }
    }
}
