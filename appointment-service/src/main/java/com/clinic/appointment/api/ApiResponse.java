package com.clinic.appointment.api;

/**
 * Unified response envelope for all APIs in this service.
 * {@code page} is only set for paged list responses.
 */
public record ApiResponse<T>(boolean success, String code, String message, T data, PageMetadata page) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, "OK", "成功", data, null);
    }

    public static <T> ApiResponse<T> ok(T data, PageMetadata page) {
        return new ApiResponse<>(true, "OK", "成功", data, page);
    }

    public static <T> ApiResponse<T> error(String code, String message) {
        return new ApiResponse<>(false, code, message, null, null);
    }
}
