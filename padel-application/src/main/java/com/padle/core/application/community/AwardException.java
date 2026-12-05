package com.padle.core.application.community;

public class AwardException extends RuntimeException {
    public enum Code { CLOSED, INELIGIBLE, INVALID_CANDIDATE, SELF_VOTE, VERSION_CONFLICT, INVALID_PROPOSAL }
    private final Code code;
    public AwardException(Code code) { super(code.name()); this.code = code; }
    public Code code() { return code; }
}
