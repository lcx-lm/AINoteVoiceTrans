package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.LiveTranscriptResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.LiveTranscriptionService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/live")
public class LiveController {

    private final LiveTranscriptionService liveTranscriptionService;

    public LiveController(LiveTranscriptionService liveTranscriptionService) {
        this.liveTranscriptionService = liveTranscriptionService;
    }

    @PostMapping("/transcribe")
    public ApiResponse<LiveTranscriptResponse> transcribe(
            Authentication authentication,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "translate", defaultValue = "false") boolean translate
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(liveTranscriptionService.transcribe(user.getId(), file, translate));
    }
}
