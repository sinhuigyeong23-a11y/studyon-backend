package com.studyon.domain;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

// 학습 공간 1개: 올린 강의 자료 + AI 요약 + 퀴즈 시험지들 + 오답노트
// (강의 자료 원본은 무거워서 LectureSource에 따로 저장)
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Lecture {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(nullable = false)
    private String title;

    /** 전체 내용 요약 (마크다운) */
    @Column(columnDefinition = "LONGTEXT")
    private String summary;

    /** 세부 요약: 핵심 키워드 · 개념 정리 · 쉽게 풀어쓰기 · 시험 포인트 (JSON) */
    @Column(columnDefinition = "LONGTEXT")
    private String summaryDetail;

    /** 예전 버전에서 만든 복습 노트 (있으면 요약 화면에 같이 보여줌) */
    @Column(columnDefinition = "LONGTEXT")
    private String reviewNote;

    /** 예전 버전의 오답노트 문서 (열 때 오답노트 파일로 옮겨짐) */
    @Column(columnDefinition = "LONGTEXT")
    private String wrongNote;

    /** 모든 시험지의 문제 (오답노트 · 통계용) */
    @OneToMany(mappedBy = "lecture", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<QuizQuestion> questions = new ArrayList<>();

    /** 퀴즈 시험지 (만들 때마다 1장씩) */
    @OneToMany(mappedBy = "lecture", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<QuizSet> quizSets = new ArrayList<>();

    /** 오답노트 파일들 */
    @OneToMany(mappedBy = "lecture", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<WrongNote> wrongNotes = new ArrayList<>();

    @CreationTimestamp
    private LocalDateTime createdAt;

    public Lecture(User user, String title) {
        this.user = user;
        this.title = title;
    }

    public void updateSummary(String summary, String summaryDetail) {
        this.summary = summary;
        this.summaryDetail = summaryDetail;
    }

    public void addWrongNote(WrongNote note) {
        wrongNotes.add(note);
        note.setLecture(this);
    }

    /** 오답노트 파일 삭제 (담긴 문제는 오답노트에서만 빠지고 시험지에는 그대로 남음) */
    public void removeWrongNote(WrongNote note) {
        note.releaseQuestions();
        wrongNotes.remove(note);
    }

    /** 예전 버전의 오답노트 문서는 파일로 옮긴 뒤 비움 */
    public void clearLegacyWrongNote() {
        this.wrongNote = null;
    }

    /** 요약본 삭제 */
    public void clearSummary() {
        this.summary = null;
        this.summaryDetail = null;
        this.reviewNote = null;
    }

    /** 시험지 삭제: 오답노트에 담긴 문제는 오답노트에 남기고, 나머지 문제는 같이 지움 */
    public void removeQuizSet(QuizSet set) {
        for (QuizQuestion q : List.copyOf(set.getQuestions())) {
            if (q.getWrongNote() != null) {
                q.setQuizSet(null);
            } else {
                questions.remove(q);
            }
        }
        quizSets.remove(set);
    }

    public void addQuizSet(QuizSet set) {
        quizSets.add(set);
        set.setLecture(this);
    }

    /** 이미 강의에 있는 문제를 시험지에 넣기 (예전 버전 문제 정리용) */
    public void attachToSet(QuizSet set, QuizQuestion question) {
        set.addQuestion(question);
    }

    /** 시험지에 문제 추가 (강의 전체 문제 목록에도 같이 등록) */
    public void addQuestion(QuizSet set, QuizQuestion question) {
        questions.add(question);
        question.setLecture(this);
        set.addQuestion(question);
    }
}
