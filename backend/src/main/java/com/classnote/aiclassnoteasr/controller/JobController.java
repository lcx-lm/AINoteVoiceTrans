package com.classnote.aiclassnoteasr.controller;

import com.classnote.aiclassnoteasr.common.ApiResponse;
import com.classnote.aiclassnoteasr.dto.AckRequest;
import com.classnote.aiclassnoteasr.dto.CreateJobRequest;
import com.classnote.aiclassnoteasr.dto.JobListResponse;
import com.classnote.aiclassnoteasr.dto.JobResponse;
import com.classnote.aiclassnoteasr.dto.JobResultResponse;
import com.classnote.aiclassnoteasr.entity.User;
import com.classnote.aiclassnoteasr.service.JobResultService;
import com.classnote.aiclassnoteasr.service.JobService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/jobs")
public class JobController {

    private final JobService jobService;
    private final JobResultService jobResultService;

    public JobController(JobService jobService, JobResultService jobResultService) {
        this.jobService = jobService;
        this.jobResultService = jobResultService;
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JobResponse>> create(
            @Valid @RequestBody CreateJobRequest request,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        JobService.CreateOutcome outcome = jobService.create(user.getId(), request);

        HttpStatus status = outcome.created() ? HttpStatus.CREATED : HttpStatus.OK;
        return ResponseEntity.status(status).body(ApiResponse.ok(outcome.job()));
    }

    @GetMapping
    public ApiResponse<JobListResponse> list(
            @RequestParam(required = false) String lectureUid,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long before,
            @RequestParam(defaultValue = "20") int limit,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobService.list(
                user.getId(), lectureUid, status, before, limit));
    }

    @GetMapping("/{jobId}")
    public ApiResponse<JobResponse> get(
            @PathVariable String jobId,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobService.get(user.getId(), jobId));
    }

    @PostMapping("/{jobId}/cancel")
    public ApiResponse<JobResponse> cancel(
            @PathVariable String jobId,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobService.cancel(user.getId(), jobId));
    }

    @PostMapping("/{jobId}/retry")
    public ApiResponse<JobResponse> retry(
            @PathVariable String jobId,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobService.retry(user.getId(), jobId));
    }

    @GetMapping("/{jobId}/result")
    public ApiResponse<JobResultResponse> result(
            @PathVariable String jobId,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobResultService.getResult(user.getId(), jobId));
    }

    @PostMapping("/{jobId}/ack")
    public ApiResponse<JobResponse> ack(
            @PathVariable String jobId,
            @RequestBody(required = false) AckRequest request,
            Authentication authentication
    ) {
        User user = (User) authentication.getPrincipal();
        return ApiResponse.ok(jobResultService.ack(user.getId(), jobId, request));
    }
}
