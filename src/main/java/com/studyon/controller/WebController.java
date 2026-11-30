package com.studyon.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

// 배포용: 프론트엔드(React) 화면 경로를 index.html 로 넘겨주고, 서버 상태 확인 주소를 제공
@Controller
public class WebController {

    // 새로고침하거나 주소를 직접 입력해도 React 화면이 뜨도록 index.html 로 전달
    @GetMapping({"/study", "/mypage", "/login", "/signup", "/lectures/{id}"})
    public String forwardToApp() {
        return "forward:/index.html";
    }

    // UptimeRobot 등에서 서버 깨우기용
    @GetMapping("/api/health")
    @ResponseBody
    public String health() {
        return "ok";
    }
}
