package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.UsageSummaryResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.UsageService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/usage")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    @GetMapping("/summary")
    public ApiResponse<UsageSummaryResponse> summary(Authentication authentication) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(usageService.getSummary(user.getId()));
    }
}
