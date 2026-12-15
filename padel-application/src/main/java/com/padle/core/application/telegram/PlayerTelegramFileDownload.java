package com.padle.core.application.telegram;

public interface PlayerTelegramFileDownload {
    byte[] download(String fileId, int maxBytes);

    final class InvalidFile extends RuntimeException {}

    final class Unavailable extends RuntimeException {}
}
