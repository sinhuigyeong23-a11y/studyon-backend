package com.studyon.domain;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

// 퀴즈 문제 (객관식 · 주관식 · OX)
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class QuizQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lecture_id")
    private Lecture lecture;

    /** 이 문제가 들어 있는 시험지 */
    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "quiz_set_id")
    private QuizSet quizSet;

    /** 이 문제가 담긴 오답노트 파일 (안 담겼으면 null) */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "wrong_note_id")
    private WrongNote wrongNote;

    /** '틀린 문제 다시 풀기'로 복사한 문제면 원래 문제 id */
    private Long originId;

    /** 틀렸던 문제를 다시 풀어서 맞힘 → 오답노트에서 '해결'로 표시 */
    private boolean resolved;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private QuizType type = QuizType.MULTIPLE;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String question;

    /** 객관식 보기 (OX는 ["O", "X"], 주관식은 비어 있음) */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "quiz_choice", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "choice_order")
    @Column(name = "choice", columnDefinition = "TEXT")
    private List<String> choices = new ArrayList<>();

    /** 정답 보기 번호 (0부터). 주관식은 -1 */
    private int answerIndex;

    /** 주관식 정답. 인정하는 답이 여러 개면 | 로 구분 (예: "광합성|photosynthesis") */
    @Column(columnDefinition = "TEXT")
    private String answerText;

    @Column(columnDefinition = "TEXT")
    private String explanation;

    /** 사용자가 고른 보기 번호 / 쓴 답 (아직 안 풀었으면 null) */
    private Integer selectedIndex;

    @Column(columnDefinition = "TEXT")
    private String selectedText;

    /** 한 번이라도 틀린 적 있으면 true → 오답노트에 남음 (다시 풀어도 기록 유지) */
    private boolean missed;

    /** 오답노트용 '비슷한 문제'로 새로 만든 문제인지 */
    private boolean similar;

    /** AI 오답 분석: 틀린 이유 · 상세 해설 · 관련 개념 */
    @Column(columnDefinition = "TEXT")
    private String wrongReason;

    @Column(columnDefinition = "TEXT")
    private String detailExplanation;

    @Column(columnDefinition = "TEXT")
    private String relatedConcept;

    public QuizQuestion(QuizType type, String question, List<String> choices, int answerIndex, String answerText,
            String explanation, boolean similar) {
        this.type = type;
        this.question = question;
        this.choices = new ArrayList<>(choices == null ? List.of() : choices);
        this.answerIndex = answerIndex;
        this.answerText = answerText;
        this.explanation = explanation;
        this.similar = similar;
    }

    /** 틀린 문제 다시 풀기용 복사본 (답 · 기록은 비우고 원래 문제를 가리킴) */
    public QuizQuestion copyForRetry() {
        QuizQuestion copy = new QuizQuestion(getType(), question, choices, answerIndex, answerText, explanation, false);
        copy.originId = originId != null ? originId : id;
        return copy;
    }

    /** 유형 기능 추가 전에 만든 문제는 객관식 */
    public QuizType getType() {
        return type == null ? QuizType.MULTIPLE : type;
    }

    /** 답 저장 (채점은 '정답 보기' 때) */
    public void answer(Integer choiceIndex, String text) {
        if (getType() == QuizType.SHORT) {
            this.selectedText = text == null ? "" : text.strip();
            this.selectedIndex = null;
        } else {
            this.selectedIndex = choiceIndex;
            this.selectedText = null;
        }
    }

    /** 오답노트 파일에 담김 (WrongNote.add에서 호출) */
    void putInWrongNote(WrongNote note) {
        this.wrongNote = note;
        this.missed = true;
    }

    /** 오답노트 파일이 지워져서 빠짐 */
    void takeOutOfWrongNote() {
        this.wrongNote = null;
        this.missed = false;
        this.resolved = false;
    }

    public void resolve() {
        this.resolved = true;
    }

    public boolean isAnswered() {
        return getType() == QuizType.SHORT ? selectedText != null : selectedIndex != null;
    }

    /** 채점 결과 (안 풀었으면 null). 주관식은 띄어쓰기 · 대소문자 · 문장부호를 무시하고 비교 */
    public Boolean isCorrect() {
        if (!isAnswered()) {
            return null;
        }
        if (getType() != QuizType.SHORT) {
            return selectedIndex == answerIndex;
        }
        String mine = normalize(selectedText);
        return !mine.isEmpty() && acceptedAnswers().stream().map(QuizQuestion::normalize).anyMatch(mine::equals);
    }

    public List<String> acceptedAnswers() {
        return answerText == null ? List.of()
                : Arrays.stream(answerText.split("\\|")).map(String::strip).filter(s -> !s.isEmpty()).toList();
    }

    public void saveAnalysis(String wrongReason, String detailExplanation, String relatedConcept) {
        this.wrongReason = wrongReason;
        this.detailExplanation = detailExplanation;
        this.relatedConcept = relatedConcept;
    }

    public boolean hasAnalysis() {
        return wrongReason != null;
    }

    /** 사용자가 쓴/고른 답을 글자로 (AI 분석 요청용) */
    public String myAnswerText() {
        if (getType() == QuizType.SHORT) {
            return selectedText;
        }
        return selectedIndex == null || selectedIndex >= choices.size() ? "" : choices.get(selectedIndex);
    }

    public String correctAnswerText() {
        if (getType() == QuizType.SHORT) {
            return acceptedAnswers().isEmpty() ? "" : acceptedAnswers().get(0);
        }
        return answerIndex >= 0 && answerIndex < choices.size() ? choices.get(answerIndex) : "";
    }

    private static String normalize(String s) {
        if (s == null) {
            return "";
        }
        return Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase().replaceAll("[\\s.,·'\"()\\-_!?]", "");
    }
}
