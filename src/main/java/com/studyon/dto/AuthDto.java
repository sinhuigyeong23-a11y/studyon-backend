package com.studyon.dto;

import com.studyon.domain.User;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

// 회원가입 · 로그인 요청/응답
public final class AuthDto {

    private AuthDto() {
    }

    public record SignupRequest(
            @NotBlank(message = "이름을 입력해주세요.") @Size(max = 50) String name,
            @NotBlank(message = "이메일을 입력해주세요.") @Email(message = "이메일 형식이 올바르지 않아요.") String email,
            @NotBlank(message = "비밀번호를 입력해주세요.") @Size(min = 8, message = "비밀번호는 8자 이상이어야 해요.") String password) {
    }

    public record LoginRequest(
            @NotBlank(message = "이메일을 입력해주세요.") String email,
            @NotBlank(message = "비밀번호를 입력해주세요.") String password) {
    }

    public record UserResponse(Long id, String name, String email, NoteStyle noteStyle) {
        public static UserResponse from(User user) {
            return new UserResponse(user.getId(), user.getName(), user.getEmail(), new NoteStyle(
                    user.getNoteFont(), user.getNoteSize(), user.getNotePaper(), user.getNoteColor()));
        }
    }

    /** 오답노트 꾸미기: 화면에 있는 선택지 id만 저장 (영문 소문자 · 숫자 · 하이픈) */
    public record NoteStyle(
            @Size(max = 40) @Pattern(regexp = "[a-z0-9-]*") String font,
            @Size(max = 40) @Pattern(regexp = "[a-z0-9-]*") String size,
            @Size(max = 40) @Pattern(regexp = "[a-z0-9-]*") String paper,
            @Size(max = 40) @Pattern(regexp = "[a-z0-9-]*") String color) {
    }

    public record AuthResponse(String token, UserResponse user) {
    }
}
