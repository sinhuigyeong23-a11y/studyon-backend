package com.studyon.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 올린 강의 자료 원본 (요약 · 퀴즈를 나중에 다시 만들 때 사용)
// PDF는 크기가 커서 강의 목록을 불러올 때 같이 읽히지 않도록 따로 둡니다.
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LectureSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "lecture_id", unique = true)
    private Lecture lecture;

    /** 붙여넣은 글 또는 TXT 파일 내용 */
    @Column(columnDefinition = "LONGTEXT")
    private String text;

    /** PDF 파일 (15MB 이하) */
    @Column(columnDefinition = "LONGBLOB")
    private byte[] pdf;

    private String fileName;

    public LectureSource(Lecture lecture, String text, byte[] pdf, String fileName) {
        this.lecture = lecture;
        this.text = text;
        this.pdf = pdf;
        this.fileName = fileName;
    }
}
