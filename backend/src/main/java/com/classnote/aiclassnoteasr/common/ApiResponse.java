package com.classnote.aiclassnoteasr.common;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record ApiResponse<T>(
        boolean success,
        T data,
        ApiError error,
        String requestId
) {

    public static <T> ApiResponse<T> ok(T data) {
        return new ApiResponse<>(true, data, null, RequestIdFilter.currentRequestId());
    }

    public static <T> ApiResponse<T> error(
            ErrorCode errorCode,
            String message,
            Map<String, Object> details
    ) {
        String finalMessage = (message == null || message.isBlank())
                ? errorCode.getDefaultMessage()
                : message;
        Map<String, Object> finalDetails =
                (details == null || details.isEmpty()) ? null : details;

        return new ApiResponse<>(
                false,
                null,
                new ApiError(errorCode.getCode(), finalMessage, finalDetails),
                RequestIdFilter.currentRequestId()
        );
    }
}
