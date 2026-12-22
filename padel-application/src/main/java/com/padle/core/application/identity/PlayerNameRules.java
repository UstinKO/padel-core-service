package com.padle.core.application.identity;

import java.text.Normalizer;

public final class PlayerNameRules {
    private PlayerNameRules() {}

    public static String normalize(String value) {
        return value == null ? null : Normalizer.normalize(value, Normalizer.Form.NFC);
    }

    public static boolean latin(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        boolean letter = false;
        boolean latinBase = false;
        for (int code : normalize(value).codePoints().toArray()) {
            if (Character.isLetter(code) && Character.UnicodeScript.of(code) == Character.UnicodeScript.LATIN) {
                letter = true;
                latinBase = true;
            } else if (latinBase && Character.getType(code) == Character.NON_SPACING_MARK
                    && Character.UnicodeScript.of(code) == Character.UnicodeScript.INHERITED) {
                continue;
            } else if (code == ' ' || code == '-' || code == '\'' || code == '\u2019' || code == '.') {
                latinBase = false;
            } else {
                return false;
            }
        }
        return letter;
    }
}
