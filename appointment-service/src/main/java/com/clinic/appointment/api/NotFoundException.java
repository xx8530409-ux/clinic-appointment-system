package com.clinic.appointment.api;

/** Raised when a referenced resource does not exist. Mapped to HTTP 404 with a stable error code. */
public class NotFoundException extends RuntimeException {

    private final String errorCode;

    public NotFoundException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
