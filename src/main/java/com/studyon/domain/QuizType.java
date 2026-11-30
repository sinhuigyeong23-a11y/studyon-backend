package com.studyon.domain;

import java.util.Arrays;
import java.util.Optional;

// 퀴즈 유형: 화면/AI와 주고받는 id는 소문자 (multiple · short · ox)
public enum QuizType {
    MULTIPLE("multiple", "객관식(보기 4개)"),
    SHORT("short", "주관식(단답형)"),
    OX("ox", "OX");

    private final String id;
    private final String label;

    QuizType(String id, String label) {
        this.id = id;
        this.label = label;
    }

    public String id() {
        return id;
    }

    public String label() {
        return label;
    }

    public static Optional<QuizType> fromId(String id) {
        return Arrays.stream(values()).filter(t -> t.id.equalsIgnoreCase(id == null ? "" : id.strip())).findFirst();
    }
}
