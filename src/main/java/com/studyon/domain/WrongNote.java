package com.studyon.domain;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.CreationTimestamp;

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
import lombok.Setter;

// 오답노트 파일 1개: 제목 + 담은 문제들 + 직접 꾸민 노트(편집기 JSON)
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class WrongNote {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Setter(AccessLevel.PACKAGE)
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lecture_id")
    private Lecture lecture;

    @Column(nullable = false, length = 100)
    private String title;

    /** 직접 꾸민 노트 문서 (편집기 JSON). 아직 안 꾸몄으면 null */
    @Column(columnDefinition = "LONGTEXT")
    private String content;

    @OneToMany(mappedBy = "wrongNote")
    @OrderBy("id")
    private List<QuizQuestion> questions = new ArrayList<>();

    @CreationTimestamp
    private LocalDateTime createdAt;

    public WrongNote(String title, String content) {
        this.title = title;
        this.content = content;
    }

    public void rename(String title) {
        this.title = title;
    }

    public void updateContent(String content) {
        this.content = content;
    }

    /** 문제 담기 (이미 다른 오답노트에 있던 문제면 이쪽으로 옮김) */
    public void add(QuizQuestion question) {
        if (question.getWrongNote() != null) {
            question.getWrongNote().questions.remove(question);
        }
        questions.add(question);
        question.putInWrongNote(this);
    }

    /** 파일 삭제 전에 담긴 문제들을 오답노트에서 빼기 */
    public void releaseQuestions() {
        questions.forEach(QuizQuestion::takeOutOfWrongNote);
        questions.clear();
    }
}
