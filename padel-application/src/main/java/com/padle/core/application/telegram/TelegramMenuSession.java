package com.padle.core.application.telegram;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class TelegramMenuSession {
    private TelegramMenuSession() {}

    public static String id(PlayerTelegramConnections.Generation row) {
        return hash(row.playerId() + ":" + row.userId() + ":" + row.linkedAt()).substring(0, 12);
    }

    public static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 недоступен", exception);
        }
    }
}
