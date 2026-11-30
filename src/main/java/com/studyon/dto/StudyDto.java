package com.studyon.dto;

import java.time.LocalDateTime;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import com.studyon.domain.Lecture;
import com.studyon.domain.QuizQuestion;
import com.studyon.domain.QuizSet;
import com.studyon.domain.WrongNote;

// 학습(요약 · 복습 노트 · 퀴즈 · 오답노트) 요청/응답
public final class StudyDto {

    private StudyDto() {
    }

    /** AI 오답 분석 (아직 안 받았으면 응답에서 null) */
    public record WrongAnalysis(String reason, String detail, String concept) {
    }

    /**
     * 정답 · 해설 · 채점 결과는 시험지에서 '정답 보기'를 누른 뒤에만 보냄 (그 전엔 null, answerIndex -1)
     * missed: 오답노트에 있음 / resolved: 다시 풀어서 맞힘 / similar: 비슷한 유형으로 새로 만든 문제
     */
    public record QuizResponse(Long id, Long setId, String type, String question, List<String> choices,
            int answerIndex, String answerText, String explanation, Integer selectedIndex, String selectedText,
            Boolean correct, boolean missed, boolean resolved, boolean similar, WrongAnalysis analysis) {
        public static QuizResponse from(QuizQuestion q) {
            boolean open = q.getQuizSet() == null || q.getQuizSet().isRevealed();
            return new QuizResponse(q.getId(), q.getQuizSet() == null ? null : q.getQuizSet().getId(),
                    q.getType().id(), q.getQuestion(), List.copyOf(q.getChoices()),
                    open ? q.getAnswerIndex() : -1, open ? q.correctAnswerText() : null,
                    open ? q.getExplanation() : null, q.getSelectedIndex(), q.getSelectedText(),
                    open ? q.isCorrect() : null, q.isMissed(), q.isResolved(), q.isSimilar(),
                    q.hasAnalysis() ? new WrongAnalysis(q.getWrongReason(), q.getDetailExplanation(),
                            q.getRelatedConcept()) : null);
        }
    }

    /** 시험지 1장 (kind: normal · retry · similar) */
    public record QuizSetResponse(Long id, String kind, List<String> types, String difficulty, boolean revealed,
            int correctCount, List<QuizResponse> questions, LocalDateTime createdAt) {
        public static QuizSetResponse from(QuizSet set) {
            List<String> types = set.getTypes() == null || set.getTypes().isBlank() ? List.of()
                    : List.of(set.getTypes().split(","));
            int correct = set.isRevealed()
                    ? (int) set.getQuestions().stream().filter(q -> Boolean.TRUE.equals(q.isCorrect())).count()
                    : 0;
            return new QuizSetResponse(set.getId(), set.getKind().name().toLowerCase(), types, set.getDifficulty(),
                    set.isRevealed(), correct, set.getQuestions().stream().map(QuizResponse::from).toList(),
                    set.getCreatedAt());
        }
    }

    /** 오답노트 파일 1개 (content: 직접 꾸민 노트 JSON) */
    public record WrongNoteResponse(Long id, String title, String content, List<QuizResponse> questions,
            LocalDateTime createdAt) {
        public static WrongNoteResponse from(WrongNote note) {
            return new WrongNoteResponse(note.getId(), note.getTitle(), note.getContent(),
                    note.getQuestions().stream().map(QuizResponse::from).toList(), note.getCreatedAt());
        }
    }

    /** summaryDetail: 세부 요약(키워드 · 개념 · 쉽게 풀어쓰기 · 시험 포인트) JSON 문자열 */
    public record LectureResponse(Long id, String title, String summary, String summaryDetail, String reviewNote,
            List<QuizSetResponse> quizSets, List<WrongNoteResponse> wrongNotes, LocalDateTime createdAt) {
        public static LectureResponse from(Lecture lecture) {
            return new LectureResponse(lecture.getId(), lecture.getTitle(), lecture.getSummary(),
                    lecture.getSummaryDetail(), lecture.getReviewNote(),
                    lecture.getQuizSets().stream().map(QuizSetResponse::from).toList(),
                    lecture.getWrongNotes().stream().map(WrongNoteResponse::from).toList(), lecture.getCreatedAt());
        }
    }

    /** 목록 · 마이페이지용 (내용 대신 무엇이 있는지와 퀴즈 진행 상황) */
    public record LectureListItem(Long id, String title, LocalDateTime createdAt, boolean hasSummary,
            int quizSetCount, int quizCount, int answeredCount, int correctCount, int missedCount) {
        public static LectureListItem from(Lecture lecture) {
            List<QuizQuestion> graded = lecture.getQuestions().stream()
                    .filter(q -> q.getQuizSet() == null || q.getQuizSet().isRevealed()).toList();
            return new LectureListItem(lecture.getId(), lecture.getTitle(), lecture.getCreatedAt(),
                    lecture.getSummary() != null || lecture.getSummaryDetail() != null, lecture.getQuizSets().size(), lecture.getQuestions().size(),
                    (int) graded.stream().filter(QuizQuestion::isAnswered).count(),
                    (int) graded.stream().filter(q -> Boolean.TRUE.equals(q.isCorrect())).count(),
                    (int) lecture.getQuestions().stream().filter(q -> q.isMissed() && !q.isResolved()).count());
        }
    }

    /** 요약 만들기: 고른 항목 (overview · keywords · concepts · easy · exam) */
    /** refresh=true면 이미 만든 항목도 AI로 새로 만듦 (기본은 없는 항목만 만들어 AI 사용량 절약) */
    public record SummaryRequest(@NotEmpty(message = "만들 항목을 하나 이상 골라주세요.") List<String> sections,
            Boolean refresh) {
    }

    /** 퀴즈 만들기: 유형(multiple · short · ox, 여러 개) · 난이도(easy · normal · hard) · 개수 */
    public record QuizSetRequest(@NotEmpty(message = "문제 유형을 하나 이상 골라주세요.") List<String> types,
            @NotBlank String difficulty, @NotNull @Min(3) @Max(20) Integer count,
            @Size(max = 20) List<@Size(max = 200) String> concepts) {
    }

    /** 객관식 · OX는 choiceIndex, 주관식은 text */
    public record AnswerRequest(@Min(0) @Max(9) Integer choiceIndex, @Size(max = 500) String text) {
    }

    /** 오답노트로 내보내기: noteId가 있으면 그 파일에 추가, 없으면 title로 새 파일 */
    public record WrongExportRequest(Long noteId, @Size(max = 100) String title,
            @NotEmpty(message = "오답노트에 담을 문제를 골라주세요.") @Size(max = 50) List<Long> questionIds) {
    }

    public record TitleRequest(@NotBlank(message = "제목을 입력해주세요.") @Size(max = 100) String title) {
    }

    public record SimilarRequest(@NotNull @Min(1) @Max(10) Integer count) {
    }

    /** 오답노트 문서 (편집기 JSON 문자열) */
    public record WrongNoteRequest(
            @NotNull @Size(max = 500_000, message = "오답노트가 너무 길어요.") String content) {
    }

    // ---- Gemini가 돌려주는 JSON 모양 ----

    public record AiSummary(String overview, List<String> keywords, List<AiConcept> concepts,
            List<AiEasy> easySentences, List<String> examPoints) {
    }

    public record AiConcept(String term, String meaning) {
    }

    public record AiEasy(String original, String easy) {
    }

    /** type: multiple · short · ox / 주관식은 answers(인정하는 답 목록) 사용 */
    public record AiQuiz(String type, String question, List<String> choices, Integer answerIndex,
            List<String> answers, String explanation) {
    }

    public record AiQuizList(List<AiQuiz> quiz) {
    }

    public record AiAnalysis(Long id, String reason, String detail, String concept) {
    }

    public record AiAnalysisList(List<AiAnalysis> analyses) {
    }

    // ---- 챗봇 ----

    /** role은 "user" 또는 "assistant" */
    public record ChatMessage(@NotBlank String role, @NotBlank @Size(max = 2000) String content) {
    }

    /** focus: 학생이 골라서 물어보는 대상 (시험지 · 틀린 문제 등을 글로 정리한 것, 없으면 강의 전체) */
    public record ChatRequest(@NotEmpty @Size(max = 40) List<@Valid ChatMessage> messages,
            @Size(max = 10_000) String focus) {
    }

    public record ChatResponse(String reply) {
    }
}
