package com.clinic.appointment.api;

/** Raised for business-rule conflicts (full slot, duplicate booking, illegal status transition). Mapped to HTTP 409. */
public class ConflictException extends RuntimeException {

    private final String errorCode;

    public ConflictException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
