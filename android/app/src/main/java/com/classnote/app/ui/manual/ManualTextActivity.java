package com.classnote.app.ui.manual;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.data.remote.JobPoller;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.ui.note.NoteActivity;
import com.classnote.app.util.AppExecutors;
import com.google.gson.JsonElement;

import java.util.UUID;

public class ManualTextActivity extends AppCompatActivity {

    private static final int MAX_TEXT_LENGTH = 200000;

    private EditText etText;
    private RadioGroup rgAngle;
    private TextView btnGenerate;
    private ProgressBar progress;
    private TextView tvStatus;

    private JobPoller jobPoller;
    private LectureRepository repository;
    private String lectureUid;
    private boolean savingResult;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_manual_summary);

        jobPoller = new JobPoller(this);
        repository = LectureRepository.get(this);

        etText = findViewById(R.id.etManualText);
        rgAngle = findViewById(R.id.rgAngle);
        btnGenerate = findViewById(R.id.btnGenerateNote);
        progress = findViewById(R.id.progressManual);
        tvStatus = findViewById(R.id.tvManualStatus);

        findViewById(R.id.btnManualCancelTop).setOnClickListener(v -> finish());
        findViewById(R.id.btnManualCancel).setOnClickListener(v -> finish());
        btnGenerate.setOnClickListener(v -> submit());
    }

    private void submit() {
        String text = etText.getText().toString().trim();
        if (TextUtils.isEmpty(text)) {
            Toast.makeText(this, R.string.manual_text_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            Toast.makeText(this, R.string.manual_text_too_long, Toast.LENGTH_LONG).show();
            return;
        }
        String angle = resolveAngle();
        setBusy(true);
        tvStatus.setText(R.string.manual_text_submitted);
        jobPoller.stop();
        savingResult = false;

        String random = UUID.randomUUID().toString().replace("-", "");
        lectureUid = "txt_" + random.substring(0, 24);
        CreateJobRequest request = CreateJobRequest.forText(
                "txtreq-" + random.substring(0, 24), lectureUid, text, angle);
        ApiClient.getInstance(this).createJob(request, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData job) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                startPolling(job.getId());
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                fail(getString(R.string.manual_text_submit_failed, error.getMessage()));
            }
        });
    }

    private String resolveAngle() {
        int checked = rgAngle.getCheckedRadioButtonId();
        if (checked == R.id.rbAngleExam) {
            return "课堂笔记：按课堂节奏梳理知识点、例题与板书逻辑，保留老师强调的考点";
        }
        if (checked == R.id.rbAngleConcise) {
            return "费曼五步学习法：用通俗语言讲清楚概念、找出理解漏洞、类比举例、简化表达并复盘";
        }
        if (checked == R.id.rbAngleTop) {
            return "学霸笔记：提炼高分答题框架、易错点、记忆口诀与考前速记清单";
        }
        return "智能总结：全面结构化总结课堂内容，突出核心知识与复习建议";
    }

    private void startPolling(String jobId) {
        jobPoller.start(jobId, new JobPoller.Listener() {
            @Override
            public void onJobUpdate(JobData job) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                String status = job.getStatus();
                if ("RUNNING".equals(status)) {
                    tvStatus.setText(R.string.manual_text_running);
                } else if ("DONE".equals(status)) {
                    if (job.isResultAvailable()) {
                        fetchAndSaveResult(jobId);
                    } else {
                        fail(getString(R.string.manual_text_failed, "任务完成但没有结果"));
                    }
                } else if ("FAILED".equals(status)) {
                    fail(getString(R.string.manual_text_failed, safeError(job.getFailMessage())));
                } else if ("CANCELED".equals(status)) {
                    fail(getString(R.string.manual_text_failed, "任务已取消"));
                }
            }

            @Override
            public void onPollError(String message, boolean finalFailure) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                if (finalFailure) {
                    fail(getString(R.string.manual_text_failed, message));
                }
            }
        });
    }

    private void fetchAndSaveResult(String jobId) {
        if (savingResult) {
            return;
        }
        savingResult = true;
        tvStatus.setText(R.string.manual_text_saving);
        ApiClient.getInstance(this).getJobResult(jobId, new ApiCallback<JobResultData>() {
            @Override
            public void onSuccess(JobResultData data) {
                if (data == null || data.getResult() == null) {
                    fail(getString(R.string.manual_text_failed, "服务端没有返回有效结果"));
                    return;
                }
                AppExecutors.get().io(() -> {
                    try {
                        long lectureId = repository.saveJobResult(data, lectureUid, 0L);
                        AppExecutors.get().main(() -> {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            ApiClient.getInstance(ManualTextActivity.this).ackJob(
                                    jobId,
                                    System.currentTimeMillis(),
                                    new ApiCallback<JsonElement>() {
                                        @Override
                                        public void onSuccess(JsonElement result) {
                                        }

                                        @Override
                                        public void onError(ApiException error) {
                                        }
                                    }
                            );
                            Intent intent = new Intent(ManualTextActivity.this, NoteActivity.class);
                            intent.putExtra(NoteActivity.EXTRA_LECTURE_ID, lectureId);
                            startActivity(intent);
                            finish();
                        });
                    } catch (RuntimeException e) {
                        AppExecutors.get().main(() -> fail(getString(
                                R.string.manual_text_failed,
                                e.getMessage() == null ? "写入本地数据库失败" : e.getMessage())));
                    }
                });
            }

            @Override
            public void onError(ApiException error) {
                fail(getString(R.string.manual_text_failed, error.getMessage()));
            }
        });
    }

    private void fail(String message) {
        if (isFinishing() || isDestroyed()) {
            return;
        }
        savingResult = false;
        setBusy(false);
        tvStatus.setText(message);
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }

    private void setBusy(boolean busy) {
        btnGenerate.setEnabled(!busy);
        btnGenerate.setAlpha(busy ? 0.6f : 1f);
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        etText.setEnabled(!busy);
        rgAngle.setEnabled(!busy);
    }

    private String safeError(String message) {
        return TextUtils.isEmpty(message) ? "未知错误" : message;
    }

    @Override
    protected void onDestroy() {
        jobPoller.stop();
        super.onDestroy();
    }
}
