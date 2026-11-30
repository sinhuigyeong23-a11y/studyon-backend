package com.studyon.controller;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.studyon.dto.AuthDto.AuthResponse;
import com.studyon.dto.AuthDto.LoginRequest;
import com.studyon.dto.AuthDto.NoteStyle;
import com.studyon.dto.AuthDto.SignupRequest;
import com.studyon.dto.AuthDto.UserResponse;
import com.studyon.service.AuthService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;

    /** 회원가입 → 바로 로그인된 상태로 토큰 발급 */
    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse signup(@Valid @RequestBody SignupRequest request) {
        return authService.signup(request);
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** 내 정보 (토큰 필요) */
    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal Jwt jwt) {
        return authService.me(Long.valueOf(jwt.getSubject()));
    }

    /** 오답노트 꾸미기 설정 저장 */
    @PutMapping("/me/note-style")
    public UserResponse updateNoteStyle(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody NoteStyle style) {
        return authService.updateNoteStyle(Long.valueOf(jwt.getSubject()), style);
    }
}
