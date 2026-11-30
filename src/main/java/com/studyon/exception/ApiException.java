package com.studyon.exception;

import org.springframework.http.HttpStatus;

import lombok.Getter;

// 화면에 그대로 보여줄 메시지를 담은 예외
@Getter
public class ApiException extends RuntimeException {

    private final HttpStatus status;

    public ApiException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }
}
