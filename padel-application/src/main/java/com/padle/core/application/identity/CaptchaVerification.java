package com.padle.core.application.identity;

public interface CaptchaVerification {
    boolean verify(String token);
}
