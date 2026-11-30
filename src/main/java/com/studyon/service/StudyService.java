package com.studyon.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.studyon.domain.Lecture;
import com.studyon.domain.LectureSource;
import com.studyon.domain.QuizQuestion;
import com.studyon.domain.QuizSet;
import com.studyon.domain.QuizType;
import com.studyon.domain.User;
import com.studyon.domain.WrongNote;
import com.studyon.dto.StudyDto.AiAnalysis;
import com.studyon.dto.StudyDto.AiQuiz;
import com.studyon.dto.StudyDto.AiSummary;
import com.studyon.dto.StudyDto.ChatMessage;
import com.studyon.dto.StudyDto.ChatResponse;
import com.studyon.dto.StudyDto.LectureListItem;
import com.studyon.dto.StudyDto.LectureResponse;
import com.studyon.dto.StudyDto.QuizResponse;
import com.studyon.dto.StudyDto.QuizSetRequest;
import com.studyon.exception.ApiException;
import com.studyon.repository.LectureRepository;
import com.studyon.repository.LectureSourceRepository;
import com.studyon.repository.UserRepository;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

// 학습 공간: 자료 올리기 → (사이드바) 요약 만들기 · 퀴즈 시험지 만들기 · 정답 보기 · 오답노트
@Service
@RequiredArgsConstructor
public class StudyService {

    /** 요약 항목 id → AI에게 보낼 이름 (순서 유지) */
    private static final Map<String, String> SUMMARY_SECTIONS = new LinkedHashMap<>();
    static {
        SUMMARY_SECTIONS.put("overview", "전체 내용 요약(overview)");
        SUMMARY_SECTIONS.put("keywords", "핵심 키워드(keywords)");
        SUMMARY_SECTIONS.put("concepts", "중요 개념 및 용어 정리(concepts)");
        SUMMARY_SECTIONS.put("easy", "어려운 문장 쉽게 풀어쓰기(easySentences)");
        SUMMARY_SECTIONS.put("exam", "시험에 나올 만한 내용(examPoints)");
    }

    private static final Map<String, String> DIFFICULTY = Map.of(
            "easy", "쉬움 (기본 개념 확인)",
            "normal", "보통 (개념 이해와 적용)",
            "hard", "어려움 (응용 · 비교 · 헷갈리는 함정 포함)");

    /** 강의 자료 글은 AI 대화 문맥에 이만큼만 넣음 */
    private static final int CONTEXT_TEXT_LIMIT = 20_000;

    private final GeminiService geminiService;
    private final UserRepository userRepository;
    private final LectureRepository lectureRepository;
    private final LectureSourceRepository sourceRepository;
    private final JsonMapper jsonMapper;

    /** 강의 자료 올리기 (AI 호출 없이 바로 저장 → 사이드바에서 요약 · 퀴즈를 만듦) */
    @Transactional
    public LectureResponse create(Long userId, MultipartFile file, String text) {
        boolean hasFile = file != null && !file.isEmpty();
        if (!hasFile && (text == null || text.isBlank())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "강의 자료를 올리거나 내용을 붙여넣어 주세요.");
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "다시 로그인해주세요."));

        byte[] pdf = null;
        String content = text;
        String fileName = null;
        if (hasFile) {
            fileName = file.getOriginalFilename();
            String name = fileName == null ? "" : fileName.toLowerCase();
            if (name.endsWith(".pdf")) {
                pdf = readBytes(file);
            } else if (name.endsWith(".txt")) {
                content = new String(readBytes(file), StandardCharsets.UTF_8) + (text == null ? "" : "\n" + text);
            } else {
                throw new ApiException(HttpStatus.BAD_REQUEST, "PDF 또는 TXT 파일만 올릴 수 있어요.");
            }
        }

        Lecture lecture = lectureRepository.save(new Lecture(user, makeTitle(fileName, text)));
        sourceRepository.save(new LectureSource(lecture, content, pdf, fileName));
        return LectureResponse.from(lecture);
    }

    @Transactional(readOnly = true)
    public List<LectureListItem> list(Long userId) {
        return lectureRepository.findByUserIdOrderByCreatedAtDesc(userId).stream()
                .map(LectureListItem::from)
                .toList();
    }

    /** 학습 공간 열기 (예전 버전 데이터는 시험지 1장 · 오답노트 파일 1개로 정리해서 보여줌) */
    @Transactional
    public LectureResponse get(Long userId, Long lectureId) {
        Lecture lecture = findLecture(userId, lectureId);
        boolean changed = false;

        // 시험지 없는 예전 문제 (시험지를 지워서 오답노트에만 남은 문제는 제외)
        List<QuizQuestion> loose = lecture.getQuestions().stream()
                .filter(q -> q.getQuizSet() == null && q.getWrongNote() == null).toList();
        if (!loose.isEmpty()) {
            QuizSet legacy = new QuizSet(QuizSet.Kind.NORMAL, "multiple", "normal", true);
            lecture.addQuizSet(legacy);
            loose.forEach(q -> lecture.attachToSet(legacy, q));
            changed = true;
        }

        List<QuizQuestion> unfiled = lecture.getQuestions().stream()
                .filter(q -> q.isMissed() && q.getWrongNote() == null).toList();
        if (!unfiled.isEmpty() || lecture.getWrongNote() != null) {
            WrongNote note = new WrongNote("오답노트", lecture.getWrongNote());
            lecture.addWrongNote(note);
            unfiled.forEach(note::add);
            lecture.clearLegacyWrongNote();
            changed = true;
        }
        return changed ? respond(lecture) : LectureResponse.from(lecture);
    }

    /** 요약 만들기: 고른 항목만 (다시 만들면 덮어씀) */
    @Transactional
    public LectureResponse summarize(Long userId, Long lectureId, List<String> sections, boolean refresh) {
        List<String> wanted = sections.stream().filter(SUMMARY_SECTIONS::containsKey).distinct().toList();
        if (wanted.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "만들 항목을 하나 이상 골라주세요.");
        }
        Lecture lecture = findLecture(userId, lectureId);
        AiSummary old = savedSummary(lecture);
        // 이미 만든 항목은 다시 AI를 부르지 않음 (무료 사용량 절약). refresh면 전부 새로
        List<String> todo = refresh ? wanted : wanted.stream().filter(s -> !hasSection(old, s)).toList();
        if (todo.isEmpty()) {
            return respond(lecture);
        }
        String request = todo.stream().map(SUMMARY_SECTIONS::get).collect(Collectors.joining(", "));
        LectureSource source = findSource(lecture);
        AiSummary fresh = geminiService.summarize(source.getText(), source.getPdf(), request);
        AiSummary merged = new AiSummary(
                pick(todo, "overview", fresh.overview(), old.overview()),
                pick(todo, "keywords", fresh.keywords(), old.keywords()),
                pick(todo, "concepts", fresh.concepts(), old.concepts()),
                pick(todo, "easy", fresh.easySentences(), old.easySentences()),
                pick(todo, "exam", fresh.examPoints(), old.examPoints()));
        lecture.updateSummary(merged.overview(), jsonMapper.writeValueAsString(merged));
        return respond(lecture);
    }

    /** 저장된 요약 (없거나 읽을 수 없으면 빈 요약) */
    private AiSummary savedSummary(Lecture lecture) {
        AiSummary empty = new AiSummary(lecture.getSummary(), null, null, null, null);
        if (lecture.getSummaryDetail() == null) {
            return empty;
        }
        try {
            return jsonMapper.readValue(lecture.getSummaryDetail(), AiSummary.class);
        } catch (tools.jackson.core.JacksonException e) {
            return empty;
        }
    }

    private static boolean hasSection(AiSummary s, String section) {
        return switch (section) {
            case "overview" -> s.overview() != null && !s.overview().isBlank();
            case "keywords" -> s.keywords() != null && !s.keywords().isEmpty();
            case "concepts" -> s.concepts() != null && !s.concepts().isEmpty();
            case "easy" -> s.easySentences() != null && !s.easySentences().isEmpty();
            case "exam" -> s.examPoints() != null && !s.examPoints().isEmpty();
            default -> false;
        };
    }

    /** 이번에 만든 항목이면 새 값, 아니면 예전 값 유지 */
    private static <T> T pick(List<String> todo, String section, T fresh, T old) {
        return todo.contains(section) && fresh != null ? fresh : old;
    }

    /** 퀴즈 시험지 만들기: 유형(여러 개) · 난이도 · 개수 */
    @Transactional
    public LectureResponse createQuizSet(Long userId, Long lectureId, QuizSetRequest request) {
        List<QuizType> types = request.types().stream().map(QuizType::fromId)
                .flatMap(java.util.Optional::stream).distinct().toList();
        if (types.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "문제 유형을 하나 이상 골라주세요.");
        }
        String difficulty = DIFFICULTY.containsKey(request.difficulty()) ? request.difficulty() : "normal";
        String condition = "총 %d문제, 유형은 %s 중에서 골고루 섞어서, 난이도는 %s.".formatted(request.count(),
                types.stream().map(t -> t.id() + "=" + t.label()).collect(Collectors.joining(", ")),
                DIFFICULTY.get(difficulty));
        // 요약에서 고른 개념만 골라 퀴즈 만들기
        List<String> concepts = request.concepts() == null ? List.of()
                : request.concepts().stream().filter(c -> c != null && !c.isBlank()).map(String::strip).toList();
        if (!concepts.isEmpty()) {
            condition += " 모든 문제는 다음 개념들만 다뤄: " + String.join(", ", concepts) + ".";
        }

        Lecture lecture = findLecture(userId, lectureId);
        LectureSource source = findSource(lecture);
        List<AiQuiz> quiz = geminiService.quiz(source.getText(), source.getPdf(), condition).quiz();

        QuizSet set = new QuizSet(QuizSet.Kind.NORMAL,
                types.stream().map(QuizType::id).collect(Collectors.joining(",")), difficulty, false);
        lecture.addQuizSet(set);
        addQuestions(lecture, set, quiz, false);
        return respond(lecture);
    }

    /** 답 저장 (정답 보기 전까지는 언제든 바꿀 수 있음) */
    @Transactional
    public QuizResponse answer(Long userId, Long lectureId, Long questionId, Integer choiceIndex, String text) {
        QuizQuestion question = findLecture(userId, lectureId).getQuestions().stream()
                .filter(q -> q.getId().equals(questionId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "문제를 찾을 수 없어요."));
        if (question.getQuizSet() == null || question.getQuizSet().isRevealed()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이미 채점한 시험지예요.");
        }
        if (question.getType() == QuizType.SHORT) {
            if (text == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "답을 입력해주세요.");
            }
        } else if (choiceIndex == null || choiceIndex >= question.getChoices().size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "보기 번호가 올바르지 않아요.");
        }
        question.answer(choiceIndex, text);
        return QuizResponse.from(question);
    }

    /** 정답 보기: 채점만 함 (오답노트에는 사용자가 골라서 내보냄). 다시 풀어서 맞힌 문제는 원래 문제를 '해결'로 */
    @Transactional
    public LectureResponse reveal(Long userId, Long lectureId, Long setId) {
        Lecture lecture = findLecture(userId, lectureId);
        QuizSet set = lecture.getQuizSets().stream().filter(s -> s.getId().equals(setId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "시험지를 찾을 수 없어요."));
        if (!set.isRevealed()) {
            set.reveal();
            Map<Long, QuizQuestion> byId = lecture.getQuestions().stream()
                    .collect(Collectors.toMap(QuizQuestion::getId, Function.identity()));
            for (QuizQuestion q : set.getQuestions()) {
                if (q.getOriginId() != null && Boolean.TRUE.equals(q.isCorrect()) && byId.containsKey(q.getOriginId())) {
                    byId.get(q.getOriginId()).resolve();
                }
            }
        }
        return LectureResponse.from(lecture);
    }

    /** 오답노트로 내보내기: 고른 문제를 기존 파일에 추가하거나 새 파일을 만들어 담음 */
    @Transactional
    public LectureResponse exportToWrongNote(Long userId, Long lectureId, Long noteId, String title,
            List<Long> questionIds) {
        Lecture lecture = findLecture(userId, lectureId);
        List<QuizQuestion> picked = lecture.getQuestions().stream()
                .filter(q -> questionIds.contains(q.getId()))
                .filter(q -> q.getQuizSet() != null && q.getQuizSet().isRevealed())
                .filter(q -> q.getOriginId() == null) // 다시 풀기 문제는 원래 문제가 이미 오답노트에 있음
                .toList();
        if (picked.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "오답노트에 담을 문제를 골라주세요. (채점한 시험지만 가능)");
        }
        WrongNote note;
        if (noteId != null) {
            note = findNote(lecture, noteId);
        } else {
            note = new WrongNote(title == null || title.isBlank() ? "오답노트 " + (lecture.getWrongNotes().size() + 1)
                    : title.strip(), null);
            lecture.addWrongNote(note);
        }
        picked.forEach(note::add);
        return respond(lecture);
    }

    /** 요약본 삭제 */
    @Transactional
    public LectureResponse deleteSummary(Long userId, Long lectureId) {
        Lecture lecture = findLecture(userId, lectureId);
        lecture.clearSummary();
        return LectureResponse.from(lecture);
    }

    /** 시험지 삭제 (오답노트에 담긴 문제는 오답노트에 남음) */
    @Transactional
    public LectureResponse deleteQuizSet(Long userId, Long lectureId, Long setId) {
        Lecture lecture = findLecture(userId, lectureId);
        QuizSet set = lecture.getQuizSets().stream().filter(s -> s.getId().equals(setId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "시험지를 찾을 수 없어요."));
        lecture.removeQuizSet(set);
        return respond(lecture);
    }

    /** 오답노트 파일 이름 바꾸기 */
    @Transactional
    public LectureResponse renameWrongNote(Long userId, Long lectureId, Long noteId, String title) {
        Lecture lecture = findLecture(userId, lectureId);
        findNote(lecture, noteId).rename(title.strip());
        return LectureResponse.from(lecture);
    }

    /** 오답노트 파일 지우기 (담긴 문제는 시험지에 그대로 남음) */
    @Transactional
    public LectureResponse deleteWrongNote(Long userId, Long lectureId, Long noteId) {
        Lecture lecture = findLecture(userId, lectureId);
        lecture.removeWrongNote(findNote(lecture, noteId));
        return respond(lecture);
    }

    /** 오답노트 파일: 직접 꾸민 노트 저장 */
    @Transactional
    public void updateWrongNoteContent(Long userId, Long lectureId, Long noteId, String content) {
        findNote(findLecture(userId, lectureId), noteId).updateContent(content.isBlank() ? null : content);
    }

    /** 오답노트 파일: 아직 해결 못 한 문제만 모아 새 시험지로 */
    @Transactional
    public LectureResponse retryMissed(Long userId, Long lectureId, Long noteId) {
        Lecture lecture = findLecture(userId, lectureId);
        List<QuizQuestion> open = openMissed(findNote(lecture, noteId));
        if (open.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "다시 풀 틀린 문제가 없어요.");
        }
        QuizSet set = new QuizSet(QuizSet.Kind.RETRY, typesOf(open), null, false);
        lecture.addQuizSet(set);
        open.forEach(q -> lecture.addQuestion(set, q.copyForRetry()));
        return respond(lecture);
    }

    /** 오답노트 파일: 틀린 문제와 비슷한 유형의 새 시험지 */
    @Transactional
    public LectureResponse similarQuizSet(Long userId, Long lectureId, Long noteId, int count) {
        Lecture lecture = findLecture(userId, lectureId);
        List<QuizQuestion> open = openMissed(findNote(lecture, noteId));
        if (open.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "틀린 문제가 있어야 비슷한 문제를 만들 수 있어요.");
        }
        var result = geminiService.similarQuestions(lectureContext(lecture), describe(open, false), count);
        QuizSet set = new QuizSet(QuizSet.Kind.SIMILAR, typesOf(open), null, false);
        lecture.addQuizSet(set);
        addQuestions(lecture, set, result.quiz(), true);
        return respond(lecture);
    }

    /** 오답노트 파일: 아직 분석 안 받은 문제를 AI가 분석 (틀린 이유 · 상세 해설 · 관련 개념) */
    @Transactional
    public LectureResponse analyzeWrong(Long userId, Long lectureId, Long noteId) {
        Lecture lecture = findLecture(userId, lectureId);
        List<QuizQuestion> targets = openMissed(findNote(lecture, noteId)).stream().filter(q -> !q.hasAnalysis()).toList();
        if (!targets.isEmpty()) {
            Map<Long, QuizQuestion> byId = targets.stream()
                    .collect(Collectors.toMap(QuizQuestion::getId, Function.identity()));
            var result = geminiService.analyzeWrong(lectureContext(lecture), describe(targets, true));
            if (result.analyses() != null) {
                for (AiAnalysis a : result.analyses()) {
                    QuizQuestion q = a.id() == null ? null : byId.get(a.id());
                    if (q != null) {
                        q.saveAnalysis(a.reason(), a.detail(), a.concept());
                    }
                }
            }
        }
        return LectureResponse.from(lecture);
    }

    /** 이 강의 내용을 바탕으로 챗봇 답변 */
    @Transactional(readOnly = true)
    public ChatResponse chat(Long userId, Long lectureId, List<ChatMessage> messages, String focus) {
        String context = lectureContext(findLecture(userId, lectureId));
        if (focus != null && !focus.isBlank()) {
            context += "\n[학생이 지금 골라서 물어보는 내용 - 이것을 중심으로 답해]\n" + focus;
        }
        return new ChatResponse(geminiService.chat(context, messages));
    }

    // ---- 내부 도우미 ----

    /** 새로 만든 시험지 · 문제의 id가 응답에 들어가도록 DB에 먼저 반영 */
    private LectureResponse respond(Lecture lecture) {
        lectureRepository.flush();
        return LectureResponse.from(lecture);
    }

    /** 오답노트 파일 안에서 아직 해결 못 한 문제 */
    private List<QuizQuestion> openMissed(WrongNote note) {
        return note.getQuestions().stream().filter(q -> !q.isResolved()).toList();
    }

    private WrongNote findNote(Lecture lecture, Long noteId) {
        return lecture.getWrongNotes().stream().filter(n -> n.getId().equals(noteId)).findFirst()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "오답노트를 찾을 수 없어요."));
    }

    private String typesOf(List<QuizQuestion> questions) {
        return questions.stream().map(q -> q.getType().id()).distinct().collect(Collectors.joining(","));
    }

    /** AI가 만든 문제를 검사해서 시험지에 저장 (모양이 잘못된 문제는 건너뜀) */
    private void addQuestions(Lecture lecture, QuizSet set, List<AiQuiz> quiz, boolean similar) {
        if (quiz == null) {
            return;
        }
        for (AiQuiz q : quiz) {
            if (q == null || q.question() == null || q.question().isBlank()) {
                continue;
            }
            QuizType type = QuizType.fromId(q.type()).orElse(QuizType.MULTIPLE);
            int answer = q.answerIndex() == null ? -1 : q.answerIndex();
            List<String> choices = type == QuizType.OX ? List.of("O", "X") : q.choices() == null ? List.of() : q.choices();
            if (type == QuizType.SHORT) {
                if (q.answers() != null && !q.answers().isEmpty()) {
                    lecture.addQuestion(set, new QuizQuestion(type, q.question(), List.of(), -1,
                            String.join("|", q.answers()), q.explanation(), similar));
                }
            } else if (answer >= 0 && answer < choices.size()) {
                lecture.addQuestion(set, new QuizQuestion(type, q.question(), choices, answer, null, q.explanation(), similar));
            }
        }
        if (set.getQuestions().isEmpty()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "AI가 문제를 만들지 못했어요. 다시 시도해주세요.");
        }
    }

    /** 문제 목록을 AI에게 보낼 글로 */
    private String describe(List<QuizQuestion> questions, boolean withMyAnswer) {
        StringBuilder sb = new StringBuilder();
        for (QuizQuestion q : questions) {
            sb.append("- id: ").append(q.getId()).append(" / 유형: ").append(q.getType().id())
                    .append("\n  문제: ").append(q.getQuestion());
            if (!q.getChoices().isEmpty()) {
                sb.append("\n  보기: ").append(String.join(" / ", q.getChoices()));
            }
            sb.append("\n  정답: ").append(q.correctAnswerText());
            if (withMyAnswer) {
                String mine = q.myAnswerText();
                sb.append("\n  학생 답: ").append(mine == null || mine.isBlank() ? "(답을 안 씀)" : mine);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private Lecture findLecture(Long userId, Long lectureId) {
        return lectureRepository.findByIdAndUserId(lectureId, userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "학습 기록을 찾을 수 없어요."));
    }

    private LectureSource findSource(Lecture lecture) {
        return sourceRepository.findByLectureId(lecture.getId())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                        "이 학습 기록에는 원본 자료가 없어요. 자료를 다시 올려주세요."));
    }

    /** AI 대화용 문맥: 자료 글(앞부분) + 요약 */
    private String lectureContext(Lecture lecture) {
        StringBuilder sb = new StringBuilder("제목: ").append(lecture.getTitle()).append('\n');
        sourceRepository.findByLectureId(lecture.getId()).map(LectureSource::getText)
                .filter(t -> t != null && !t.isBlank())
                .ifPresent(t -> sb.append("\n[강의 자료]\n")
                        .append(t.length() > CONTEXT_TEXT_LIMIT ? t.substring(0, CONTEXT_TEXT_LIMIT) : t).append('\n'));
        if (lecture.getSummary() != null) sb.append("\n[요약]\n").append(lecture.getSummary()).append('\n');
        if (lecture.getSummaryDetail() != null) sb.append("\n[세부 요약]\n").append(lecture.getSummaryDetail()).append('\n');
        if (lecture.getReviewNote() != null) sb.append("\n[복습 노트]\n").append(lecture.getReviewNote()).append('\n');
        return sb.toString();
    }

    private byte[] readBytes(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "파일을 읽지 못했어요.");
        }
    }

    private String makeTitle(String fileName, String text) {
        if (fileName != null && !fileName.isBlank()) {
            return fileName;
        }
        String firstLine = text.strip().lines().findFirst().orElse("강의 메모");
        return firstLine.length() > 40 ? firstLine.substring(0, 40) + "…" : firstLine;
    }
}
