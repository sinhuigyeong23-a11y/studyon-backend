package com.studyon.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * application.properties 의 gemini.* 값
 *
 * @param fallbackModel  기본 모델이 붐비거나 느릴 때 대신 쓸 모델
 * @param timeoutSeconds 응답을 기다리는 최대 시간(초)
 */
@ConfigurationProperties(prefix = "gemini")
public record GeminiProperties(String apiKey, String model, String fallbackModel, int timeoutSeconds, String baseUrl) {
}
