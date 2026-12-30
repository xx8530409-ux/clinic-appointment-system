package com.clinic.appointment.api;

/** Raised when a patient tries to access another patient's appointment. Mapped to HTTP 403; the resource content is never included. */
public class ForbiddenException extends RuntimeException {

    private final String errorCode;

    public ForbiddenException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
