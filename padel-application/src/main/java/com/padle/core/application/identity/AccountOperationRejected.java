package com.padle.core.application.identity;

/** Ожидаемый отказ при выполнении операции со счётом игрока. */
public class AccountOperationRejected extends RuntimeException {
    public AccountOperationRejected(String code) { super(code); }
}
