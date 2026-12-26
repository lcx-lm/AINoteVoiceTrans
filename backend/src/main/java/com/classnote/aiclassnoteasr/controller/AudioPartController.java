package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.AudioPartListResponse;
import com.classnote.aiclassnoteasr.dto.AudioPartResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.AudioPartService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/lectures")
public class AudioPartController {

    private final AudioPartService audioPartService;

    public AudioPartController(AudioPartService audioPartService) {
        this.audioPartService = audioPartService;
    }

    @PostMapping(
            value = "/{lectureUid}/audio-parts",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE
    )
    public ResponseEntity<ApiResponse<AudioPartResponse>> upload(
            @PathVariable String lectureUid,
            @RequestParam("audioRevision") int audioRevision,
            @RequestParam("partIndex") int partIndex,
            @RequestParam("expectedPartCount") int expectedPartCount,
            @RequestParam("startMs") long startMs,
            @RequestParam("durationMs") long durationMs,
            @RequestParam("overlapBeforeMs") long overlapBeforeMs,
            @RequestParam("sha256") String sha256,
            @RequestPart("file") MultipartFile file,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();

        AudioPartService.UploadOutcome outcome = audioPartService.upload(
                user.getId(),
                lectureUid,
                audioRevision,
                partIndex,
                expectedPartCount,
                startMs,
                durationMs,
                overlapBeforeMs,
                sha256,
                file
        );

        HttpStatus status = outcome.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(outcome.part()));
    }

    @GetMapping("/{lectureUid}/audio-parts")
    public ApiResponse<AudioPartListResponse> list(
            @PathVariable String lectureUid,
            @RequestParam("audioRevision") int audioRevision,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(audioPartService.list(
                user.getId(), lectureUid, audioRevision));
    }
}