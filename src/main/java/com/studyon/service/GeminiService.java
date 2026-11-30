package com.studyon.service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.studyon.config.GeminiProperties;
import com.studyon.dto.StudyDto.AiAnalysisList;
import com.studyon.dto.StudyDto.AiQuizList;
import com.studyon.dto.StudyDto.AiSummary;
import com.studyon.dto.StudyDto.ChatMessage;
import com.studyon.exception.ApiException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

// Gemini API 호출: 요약 · 퀴즈 생성 / 오답 분석 / 비슷한 문제 / 튜터 챗봇
@Service
public class GeminiService {

    private static final Logger log = LoggerFactory.getLogger(GeminiService.class);

    private static final String ROLE = "너는 대학생의 시험공부를 돕는 학습 도우미야. 모든 내용은 한국어로 작성해.\n";

    /** 퀴즈 한 문제 JSON 모양 (생성 · 비슷한 문제에서 같이 사용) */
    private static final String QUIZ_SHAPE = """
            {"type": "multiple | short | ox", "question": "문제",
             "choices": ["보기1", "보기2", "보기3", "보기4"], "answerIndex": 0,
             "answers": ["주관식 정답", "같이 인정할 다른 표현"], "explanation": "왜 이게 정답인지 해설"}
            - multiple(객관식): choices 4개, answerIndex는 0부터 시작하는 정답 번호, answers는 빈 배열
            - ox: choices는 ["O", "X"], answerIndex는 O면 0 · X면 1, answers는 빈 배열
            - short(주관식 단답형): 한두 단어로 답할 수 있게 내고, choices는 빈 배열, answerIndex는 -1,
              answers에 정답과 같은 뜻으로 인정할 표현(영어 · 약어 포함)을 모두 넣어
            """;

    private static final String CHAT_PROMPT = """
            너는 대학생의 시험공부를 돕는 친절한 AI 튜터야.
            아래 강의 정리 내용을 바탕으로 학생의 질문에 한국어로 답해.
            쉽고 짧게 설명하고, 필요하면 예시를 들어줘. 강의와 관련 없는 질문이면 일반 지식으로 답하되 그렇다고 알려줘.

            [강의 정리 내용]
            """;

    /** 기본 모델이 실패하면 이 시간 동안은 건너뜀 */
    private static final long PRIMARY_SKIP_MILLIS = 5 * 60 * 1000L;

    /** 기본 모델의 사용량 한도(429)에 걸리면 이 시간 동안 건너뜀 */
    private static final long QUOTA_SKIP_MILLIS = 60 * 60 * 1000L;

    /** 이 시각 전까지는 기본 모델을 건너뛰고 예비 모델부터 씀 */
    private volatile long primarySkipUntil = 0;

    private final GeminiProperties properties;
    private final JsonMapper jsonMapper;
    private final RestClient restClient;

    public GeminiService(GeminiProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
        // 응답이 너무 오래 걸리면 기다리지 않고 예비 모델로 넘어가도록 시간 제한
        SimpleClientHttpRequestFactory timeouts = new SimpleClientHttpRequestFactory();
        timeouts.setConnectTimeout(Duration.ofSeconds(10));
        timeouts.setReadTimeout(Duration.ofSeconds(properties.timeoutSeconds() > 0 ? properties.timeoutSeconds() : 45));
        this.restClient = RestClient.builder().baseUrl(properties.baseUrl()).requestFactory(timeouts).build();
    }

    /**
     * 강의 자료 요약. 고른 항목만 채우고 나머지는 null
     *
     * @param sections 만들 항목 설명 (예: "전체 요약, 핵심 키워드")
     */
    public AiSummary summarize(String text, byte[] pdf, String sections) {
        String prompt = ROLE + """
                첨부한 강의 자료를 요약해. 만들 항목: %s
                요청하지 않은 항목은 null로 둬. 반드시 아래 JSON 형식으로만 답해.
                {
                  "overview": "전체 내용 요약 (마크다운, 소제목과 글머리표 사용)",
                  "keywords": ["핵심 키워드 5~10개"],
                  "concepts": [{"term": "중요 개념/용어", "meaning": "뜻을 한두 문장으로"}],
                  "easySentences": [{"original": "자료 속 어려운 문장 그대로", "easy": "쉽게 풀어쓴 문장"}],
                  "examPoints": ["시험에 나올 만한 내용 (왜 중요한지 짧게 포함)"]
                }
                """.formatted(sections);
        return callJson(withSource(prompt, text, pdf), AiSummary.class);
    }

    /**
     * 강의 자료로 퀴즈 만들기
     *
     * @param condition 유형 · 난이도 · 개수를 설명한 문장
     */
    public AiQuizList quiz(String text, byte[] pdf, String condition) {
        String prompt = ROLE + """
                첨부한 강의 자료로 시험 대비 퀴즈를 만들어. %s
                모든 문제에 해설을 꼭 넣어. 반드시 {"quiz": [%s]} 형식의 JSON으로만 답해.
                """.formatted(condition, QUIZ_SHAPE);
        return callJson(withSource(prompt, text, pdf), AiQuizList.class);
    }

    /** 요청 문장 + 강의 자료(PDF · 글) */
    private List<Map<String, Object>> withSource(String prompt, String text, byte[] pdf) {
        List<Map<String, Object>> parts = new ArrayList<>();
        parts.add(Map.of("text", prompt));
        if (pdf != null) {
            parts.add(Map.of("inlineData", Map.of(
                    "mimeType", "application/pdf",
                    "data", Base64.getEncoder().encodeToString(pdf))));
        }
        if (text != null && !text.isBlank()) {
            parts.add(Map.of("text", "강의 자료:\n" + text));
        }
        return parts;
    }

    /** 틀린 문제와 비슷한 유형의 새 문제 만들기 */
    public AiQuizList similarQuestions(String lectureContext, String wrongQuestions, int count) {
        String prompt = ROLE + """
                학생이 아래 문제들을 틀렸어. 같은 개념을 다른 각도에서 묻는, 비슷한 유형의 새 문제를 %d개 만들어.
                원래 문제와 똑같은 문장은 쓰지 말고, 원래 문제의 유형(multiple · short · ox)을 따라가.

                [틀린 문제]
                %s

                [강의 정리 내용]
                %s

                반드시 {"quiz": [%s]} 형식의 JSON으로만 답해.
                """.formatted(count, wrongQuestions, lectureContext, QUIZ_SHAPE);
        return callJson(List.of(Map.of("text", prompt)), AiQuizList.class);
    }

    /** 틀린 문제마다 틀린 이유 · 상세 해설 · 관련 개념 분석 */
    public AiAnalysisList analyzeWrong(String lectureContext, String wrongQuestions) {
        String prompt = ROLE + """
                학생이 틀린 문제들이야. 각 문제마다 분석해줘.
                - reason: 학생이 고른/쓴 답을 보고 왜 틀렸을지 (어떤 개념을 헷갈렸는지) 2~3문장
                - detail: 정답이 왜 맞는지 단계별 상세 해설
                - concept: 이 문제와 관련된 개념을 다시 짧게 요약 (마크다운 글머리표 가능)

                [틀린 문제]
                %s

                [강의 정리 내용]
                %s

                반드시 {"analyses": [{"id": 문제id숫자, "reason": "...", "detail": "...", "concept": "..."}]} 형식의 JSON으로만 답해.
                """.formatted(wrongQuestions, lectureContext);
        return callJson(List.of(Map.of("text", prompt)), AiAnalysisList.class, true);
    }

    /**
     * 강의 내용을 바탕으로 질문에 답하는 튜터 챗봇
     *
     * @param lectureContext 저장된 요약 · 복습 노트 · 퀴즈
     * @param messages       지금까지의 대화 (마지막이 사용자 질문)
     */
    public String chat(String lectureContext, List<ChatMessage> messages) {
        List<Map<String, Object>> contents = messages.stream()
                .map(m -> Map.<String, Object>of(
                        "role", "assistant".equals(m.role()) ? "model" : "user",
                        "parts", List.of(Map.of("text", m.content()))))
                .toList();

        Map<String, Object> body = Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", CHAT_PROMPT + lectureContext))),
                "contents", contents);
        return call(body).strip();
    }

    /** 요약 · 퀴즈처럼 자료를 정리하는 일은 AI의 '생각 단계'를 꺼서 빠르게 (측정: 약 11초 → 7초) */
    private <T> T callJson(List<Map<String, Object>> parts, Class<T> type) {
        return callJson(parts, type, false);
    }

    /**
     * JSON 응답 모드로 호출하고 원하는 모양으로 변환
     *
     * @param think true면 AI가 충분히 생각하고 답함 (오답 분석처럼 이유를 따져야 할 때)
     */
    private <T> T callJson(List<Map<String, Object>> parts, Class<T> type, boolean think) {
        Map<String, Object> config = think
                ? Map.of("responseMimeType", "application/json")
                : Map.of("responseMimeType", "application/json", "thinkingConfig", Map.of("thinkingBudget", 0));
        Map<String, Object> body = Map.of(
                "contents", List.of(Map.of("role", "user", "parts", parts)),
                "generationConfig", config);
        try {
            return jsonMapper.readValue(call(body), type);
        } catch (JacksonException e) {
            log.warn("Gemini 응답 JSON 파싱 실패: {}", e.getMessage());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 받지 못했어요. 잠시 후 다시 시도해주세요.");
        }
    }

    /**
     * Gemini 호출 후 답변 텍스트 반환.
     * 기본 모델이 붐비거나(5xx) 너무 오래 걸리면(시간 초과) 예비 모델들로 차례로 바꿔서 다시 시도합니다.
     * 기본 모델이 방금 실패했으면 잠시 동안은 건너뛰고 바로 예비 모델을 씁니다 (매번 오래 기다리지 않게).
     */
    private String call(Map<String, Object> body) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Gemini API 키가 설정되지 않았어요.");
        }
        List<String> attempts = new ArrayList<>();
        if (System.currentTimeMillis() >= primarySkipUntil) {
            attempts.add(properties.model());
        }
        if (properties.fallbackModel() != null) {
            Arrays.stream(properties.fallbackModel().split(",")).map(String::strip).filter(s -> !s.isEmpty())
                    .forEach(attempts::add);
        }
        if (attempts.isEmpty()) {
            attempts.add(properties.model());
        }
        for (int i = 0; i < attempts.size(); i++) {
            String model = attempts.get(i);
            boolean fallback = !model.equals(properties.model());
            try {
                GeminiResponse response = restClient.post()
                        .uri("/models/{model}:generateContent", model)
                        .header("x-goog-api-key", properties.apiKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(fallback ? withoutThinkingConfig(body) : body)
                        .retrieve()
                        .body(GeminiResponse.class);
                return extractText(response);
            } catch (HttpClientErrorException e) {
                log.warn("Gemini {} 요청 오류: {}", model, e.getStatusCode());
                // 429: 이 모델의 사용량(무료 하루 한도 등)을 다 씀 → 모델마다 한도가 따로라 다음 모델로
                if (e.getStatusCode().value() == 429 && i < attempts.size() - 1) {
                    if (!fallback) {
                        primarySkipUntil = System.currentTimeMillis() + QUOTA_SKIP_MILLIS;
                    }
                    continue;
                }
                // 그 밖의 4xx: 요청 자체가 잘못됨 (키 오류 등) → 다른 모델도 같으니 바로 실패
                // 사용량 초과(429)와 요청 오류를 화면에서 구분할 수 있게 상태 코드를 다르게 보냄
                if (e.getStatusCode().value() == 429) {
                    throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                            "오늘 쓸 수 있는 무료 AI 사용량을 다 썼어요. 내일 다시 시도하거나, 이미 만든 요약 · 퀴즈를 먼저 확인해주세요.");
                }
                throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 받지 못했어요. 잠시 후 다시 시도해주세요.");
            } catch (RestClientException e) {
                // 5xx(붐빔) · 응답 시간 초과 · 연결 끊김 → 예비 모델로 다시 시도
                log.warn("Gemini {} 실패 ({}번째 시도): {}", model, i + 1, e.getMessage());
                if (!fallback) {
                    primarySkipUntil = System.currentTimeMillis() + PRIMARY_SKIP_MILLIS;
                }
                if (i == attempts.size() - 1) {
                    throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                            "AI 서버가 지금 붐벼요 (사용량 초과는 아니에요). 1~2분 뒤 다시 시도해주세요.");
                }
            }
        }
        throw new ApiException(HttpStatus.BAD_GATEWAY, "AI 응답을 받지 못했어요. 잠시 후 다시 시도해주세요.");
    }

    /** 예비(lite) 모델은 thinkingConfig 설정을 받지 않아서 빼고 보냄 */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> withoutThinkingConfig(Map<String, Object> body) {
        Object config = body.get("generationConfig");
        if (!(config instanceof Map<?, ?> map) || !map.containsKey("thinkingConfig")) {
            return body;
        }
        Map<String, Object> copy = new java.util.HashMap<>(body);
        Map<String, Object> newConfig = new java.util.HashMap<>((Map<String, Object>) map);
        newConfig.remove("thinkingConfig");
        copy.put("generationConfig", newConfig);
        return copy;
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String extractText(GeminiResponse response) {
        if (response == null || response.candidates() == null || response.candidates().isEmpty()
                || response.candidates().get(0).content() == null) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI가 답변을 만들지 못했어요.");
        }
        return response.candidates().get(0).content().parts().stream()
                .map(Part::text)
                .filter(t -> t != null)
                .reduce("", String::concat);
    }

    // Gemini 응답 중 필요한 부분만
    @JsonIgnoreProperties(ignoreUnknown = true)
    record GeminiResponse(List<Candidate> candidates) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Candidate(Content content) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Content(List<Part> parts) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Part(String text) {
    }
}
