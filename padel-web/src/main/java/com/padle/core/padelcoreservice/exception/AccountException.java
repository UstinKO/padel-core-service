package com.padle.core.padelcoreservice.exception;

import com.padle.core.application.identity.AccountOperationRejected;
import java.util.List;
import org.springframework.http.HttpStatus;

public class AccountException extends AccountOperationRejected {
    private final HttpStatus status;
    private final List<String> fields;

    public AccountException(HttpStatus status, String code, String... fields) {
        super(code);
        this.status = status;
        this.fields = List.of(fields);
    }

    public HttpStatus status() { return status; }
    public List<String> fields() { return fields; }
}
