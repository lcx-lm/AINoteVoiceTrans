package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.StudyMaterialRequest;
import com.classnote.aiclassnoteasr.dto.StudyMaterialResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.StudyMaterialService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/study-material")
public class StudyMaterialController {

    private final StudyMaterialService studyMaterialService;

    public StudyMaterialController(StudyMaterialService studyMaterialService) {
        this.studyMaterialService = studyMaterialService;
    }

    @PostMapping
    public ApiResponse<StudyMaterialResponse> generate(Authentication authentication,
                                                       @RequestBody StudyMaterialRequest request) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(studyMaterialService.generate(user.getId(), request));
    }
}
