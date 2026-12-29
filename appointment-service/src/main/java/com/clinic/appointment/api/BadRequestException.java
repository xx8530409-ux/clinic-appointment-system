package com.clinic.appointment.api;

/** Raised for invalid query parameters. Mapped to HTTP 400 with a stable error code. */
public class BadRequestException extends RuntimeException {

    private final String errorCode;

    public BadRequestException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
