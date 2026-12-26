package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.AiConfigRequest;
import com.classnote.aiclassnoteasr.dto.AiConfigResponse;
import com.classnote.aiclassnoteasr.dto.AiConfigTestResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.ai.UserAiConfigService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users/me/ai-config")
public class UserAiConfigController {

    private final UserAiConfigService userAiConfigService;

    public UserAiConfigController(UserAiConfigService userAiConfigService) {
        this.userAiConfigService = userAiConfigService;
    }

    @GetMapping
    public ApiResponse<AiConfigResponse> get(Authentication authentication) {
        return ApiResponse.ok(userAiConfigService.getConfig(currentUserId(authentication)));
    }

    @PutMapping
    public ApiResponse<AiConfigResponse> save(Authentication authentication,
                                              @RequestBody AiConfigRequest request) {
        return ApiResponse.ok(userAiConfigService.saveConfig(currentUserId(authentication), request));
    }

    @DeleteMapping
    public ApiResponse<AiConfigResponse> reset(Authentication authentication) {
        return ApiResponse.ok(userAiConfigService.resetConfig(currentUserId(authentication)));
    }

    @PostMapping("/test")
    public ApiResponse<AiConfigTestResponse> test(Authentication authentication,
                                                  @RequestBody AiConfigRequest request) {
        return ApiResponse.ok(userAiConfigService.testConfig(currentUserId(authentication), request));
    }

    private String currentUserId(Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return user.getId();
    }
}
