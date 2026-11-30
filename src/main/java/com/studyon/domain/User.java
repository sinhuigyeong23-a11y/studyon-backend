package com.studyon.domain;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// 회원
@Entity
@Table(name = "users")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String email;

    /** BCrypt로 암호화된 비밀번호 */
    @Column(nullable = false)
    private String password;

    @Column(nullable = false, length = 50)
    private String name;

    @CreationTimestamp
    private LocalDateTime createdAt;

    /** 오답노트 꾸미기 설정 (글꼴 · 글자 크기 · 종이 · 펜 색). 비어 있으면 화면 기본값 사용 */
    @Column(length = 40)
    private String noteFont;

    @Column(length = 40)
    private String noteSize;

    @Column(length = 40)
    private String notePaper;

    @Column(length = 40)
    private String noteColor;

    public User(String email, String password, String name) {
        this.email = email;
        this.password = password;
        this.name = name;
    }

    public void updateNoteStyle(String font, String size, String paper, String color) {
        this.noteFont = font;
        this.noteSize = size;
        this.notePaper = paper;
        this.noteColor = color;
    }
}
