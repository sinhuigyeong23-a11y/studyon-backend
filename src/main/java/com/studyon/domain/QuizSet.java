package com.studyon.domain;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// 퀴즈 시험지 1장: 만든 조건(유형 · 난이도) + 문제들. '정답 보기'를 누르면 채점(revealed)
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class QuizSet {

    /** NORMAL: 직접 만든 퀴즈 / RETRY: 틀린 문제 다시 풀기 / SIMILAR: 비슷한 유형 문제 */
    public enum Kind { NORMAL, RETRY, SIMILAR }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lecture_id")
    private Lecture lecture;

    @Enumerated(EnumType.STRING)
    @Column(length = 20, nullable = false)
    private Kind kind;

    /** 고른 문제 유형 (예: "multiple,ox") */
    @Column(length = 60)
    private String types;

    /** easy · normal · hard */
    @Column(length = 20)
    private String difficulty;

    /** 정답 보기를 눌러 채점했는지 */
    private boolean revealed;

    @OneToMany(mappedBy = "quizSet")
    @OrderBy("id")
    private List<QuizQuestion> questions = new ArrayList<>();

    @CreationTimestamp
    private LocalDateTime createdAt;

    public QuizSet(Kind kind, String types, String difficulty, boolean revealed) {
        this.kind = kind;
        this.types = types;
        this.difficulty = difficulty;
        this.revealed = revealed;
    }

    void addQuestion(QuizQuestion question) {
        questions.add(question);
        question.setQuizSet(this);
    }

    public void reveal() {
        this.revealed = true;
    }
}
