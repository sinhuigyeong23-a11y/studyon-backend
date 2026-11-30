package com.studyon.controller;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.studyon.dto.StudyDto.AnswerRequest;
import com.studyon.dto.StudyDto.ChatRequest;
import com.studyon.dto.StudyDto.ChatResponse;
import com.studyon.dto.StudyDto.LectureListItem;
import com.studyon.dto.StudyDto.LectureResponse;
import com.studyon.dto.StudyDto.QuizResponse;
import com.studyon.dto.StudyDto.QuizSetRequest;
import com.studyon.dto.StudyDto.SimilarRequest;
import com.studyon.dto.StudyDto.SummaryRequest;
import com.studyon.dto.StudyDto.TitleRequest;
import com.studyon.dto.StudyDto.WrongExportRequest;
import com.studyon.dto.StudyDto.WrongNoteRequest;
import com.studyon.service.StudyService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

// 학습 API (모두 로그인 필요)
@RestController
@RequestMapping("/api/lectures")
@RequiredArgsConstructor
public class StudyController {

    private final StudyService studyService;

    /** 강의 자료 올리기 (PDF · TXT 파일 또는 붙여넣은 글) */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public LectureResponse create(@AuthenticationPrincipal Jwt jwt,
            @RequestPart(name = "file", required = false) MultipartFile file,
            @RequestParam(name = "text", required = false) String text) {
        return studyService.create(userId(jwt), file, text);
    }

    /** 내 학습 기록 목록 */
    @GetMapping
    public List<LectureListItem> list(@AuthenticationPrincipal Jwt jwt) {
        return studyService.list(userId(jwt));
    }

    /** 학습 공간 1개 */
    @GetMapping("/{id}")
    public LectureResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return studyService.get(userId(jwt), id);
    }

    /** AI 요약 만들기 (고른 항목만) */
    @PostMapping("/{id}/summary")
    public LectureResponse summarize(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody SummaryRequest request) {
        return studyService.summarize(userId(jwt), id, request.sections(), Boolean.TRUE.equals(request.refresh()));
    }

    /** AI 퀴즈 시험지 만들기 (유형 · 난이도 · 개수) */
    @PostMapping("/{id}/quiz-sets")
    public LectureResponse createQuizSet(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody QuizSetRequest request) {
        return studyService.createQuizSet(userId(jwt), id, request);
    }

    /** 답 저장 (정답 보기 전까지 바꿀 수 있음) */
    @PutMapping("/{id}/quiz/{questionId}")
    public QuizResponse answer(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long questionId, @Valid @RequestBody AnswerRequest request) {
        return studyService.answer(userId(jwt), id, questionId, request.choiceIndex(), request.text());
    }

    /** 정답 보기 (채점 → 틀린 문제는 오답노트로) */
    @PostMapping("/{id}/quiz-sets/{setId}/reveal")
    public LectureResponse reveal(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id, @PathVariable Long setId) {
        return studyService.reveal(userId(jwt), id, setId);
    }

    /** 요약본 삭제 */
    @DeleteMapping("/{id}/summary")
    public LectureResponse deleteSummary(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id) {
        return studyService.deleteSummary(userId(jwt), id);
    }

    /** 시험지 삭제 */
    @DeleteMapping("/{id}/quiz-sets/{setId}")
    public LectureResponse deleteQuizSet(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long setId) {
        return studyService.deleteQuizSet(userId(jwt), id, setId);
    }

    // ---- 오답노트 파일 ----

    /** 오답노트로 내보내기 (noteId가 있으면 그 파일에, 없으면 새 파일) */
    @PostMapping("/{id}/wrong-notes")
    public LectureResponse exportToWrongNote(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody WrongExportRequest request) {
        return studyService.exportToWrongNote(userId(jwt), id, request.noteId(), request.title(), request.questionIds());
    }

    /** 오답노트 파일 이름 바꾸기 */
    @PatchMapping("/{id}/wrong-notes/{noteId}")
    public LectureResponse renameWrongNote(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId, @Valid @RequestBody TitleRequest request) {
        return studyService.renameWrongNote(userId(jwt), id, noteId, request.title());
    }

    /** 오답노트 파일 지우기 */
    @DeleteMapping("/{id}/wrong-notes/{noteId}")
    public LectureResponse deleteWrongNote(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId) {
        return studyService.deleteWrongNote(userId(jwt), id, noteId);
    }

    /** 오답노트 파일: 직접 꾸민 노트 저장 */
    @PutMapping("/{id}/wrong-notes/{noteId}/content")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateWrongNoteContent(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId, @Valid @RequestBody WrongNoteRequest request) {
        studyService.updateWrongNoteContent(userId(jwt), id, noteId, request.content());
    }

    /** 오답노트 파일: 틀린 문제만 다시 풀기 (새 시험지) */
    @PostMapping("/{id}/wrong-notes/{noteId}/retry")
    public LectureResponse retryMissed(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId) {
        return studyService.retryMissed(userId(jwt), id, noteId);
    }

    /** 오답노트 파일: 비슷한 유형 문제 만들기 (새 시험지) */
    @PostMapping("/{id}/wrong-notes/{noteId}/similar")
    public LectureResponse similarQuizSet(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId, @Valid @RequestBody SimilarRequest request) {
        return studyService.similarQuizSet(userId(jwt), id, noteId, request.count());
    }

    /** 오답노트 파일: AI 오답 분석 */
    @PostMapping("/{id}/wrong-notes/{noteId}/analysis")
    public LectureResponse analyzeWrong(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @PathVariable Long noteId) {
        return studyService.analyzeWrong(userId(jwt), id, noteId);
    }

    /** 이 강의에 대해 AI 튜터에게 질문 */
    @PostMapping("/{id}/chat")
    public ChatResponse chat(@AuthenticationPrincipal Jwt jwt, @PathVariable Long id,
            @Valid @RequestBody ChatRequest request) {
        return studyService.chat(userId(jwt), id, request.messages(), request.focus());
    }

    private Long userId(Jwt jwt) {
        return Long.valueOf(jwt.getSubject());
    }
}
