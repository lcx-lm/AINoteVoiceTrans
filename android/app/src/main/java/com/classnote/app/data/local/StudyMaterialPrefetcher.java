package com.classnote.app.data.local;

import android.content.Context;
import android.text.TextUtils;

import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.Flashcard;
import com.classnote.app.model.Lecture;
import com.classnote.app.model.StudyMaterialData;
import com.classnote.app.util.AppExecutors;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 后台按顺序预生成剩余笔记的知识卡：跳过已生成且角度一致、最近失败的笔记，
 * 用户主动打开的笔记会通过 tryClaim 抢占优先处理。
 */
public final class StudyMaterialPrefetcher {

    private static final long FAIL_RETRY_INTERVAL_MS = 10 * 60 * 1000L;
    private static final Set<Long> ACTIVE = Collections.synchronizedSet(new HashSet<>());
    private static final Object LOCK = new Object();
    private static boolean running;

    private StudyMaterialPrefetcher() {
    }

    public static boolean tryClaim(long lectureId) {
        return ACTIVE.add(lectureId);
    }

    public static void release(long lectureId) {
        ACTIVE.remove(lectureId);
    }

    public static void start(Context context) {
        synchronized (LOCK) {
            if (running) {
                return;
            }
            running = true;
        }
        enqueue(context.getApplicationContext());
    }

    private static void enqueue(Context app) {
        AppExecutors.get().io(() -> {
            LectureRepository repository = LectureRepository.get(app);
            Lecture chosen = null;
            List<Flashcard> existing = null;
            LectureRepository.FlashcardGeneration meta = null;
            try {
                List<Lecture> lectures = repository.listLectures(false);
                long now = System.currentTimeMillis();
                for (Lecture lecture : lectures) {
                    if (lecture == null || lecture.getId() <= 0) {
                        continue;
                    }
                    if (lecture.getStatus() != null
                            && !"DONE".equalsIgnoreCase(lecture.getStatus())) {
                        continue;
                    }
                    if (TextUtils.isEmpty(StudyMaterialService.studySource(lecture))) {
                        continue;
                    }
                    synchronized (ACTIVE) {
                        if (ACTIVE.contains(lecture.getId())) {
                            continue;
                        }
                    }
                    existing = repository.listFlashcards(lecture.getId());
                    meta = repository.getFlashcardGeneration(lecture.getId());
                    if (meta != null && StudyMaterialService.STATUS_FAILED.equals(meta.status)
                            && now - meta.updatedAt < FAIL_RETRY_INTERVAL_MS) {
                        continue;
                    }
                    if (!StudyMaterialService.needsGeneration(lecture, existing, meta)) {
                        continue;
                    }
                    chosen = lecture;
                    break;
                }
            } catch (RuntimeException ignored) {
                finish();
                return;
            }
            if (chosen == null) {
                finish();
                return;
            }
            if (!tryClaim(chosen.getId())) {
                enqueue(app);
                return;
            }
            final long lectureId = chosen.getId();
            final String apiAngle = StudyMaterialService.normalizeAngle(chosen.getSummaryAngle());
            final String angleKey = StudyMaterialService.generationAngleKey(chosen.getSummaryAngle());
            final String source = StudyMaterialService.studySource(chosen);
            final String summary = chosen.getSummary() == null ? "" : chosen.getSummary();
            AppExecutors.get().io(() -> {
                try {
                    repository.setFlashcardGenerationStatus(
                            lectureId, StudyMaterialService.STATUS_GENERATING, angleKey, "");
                } catch (RuntimeException ignored) {
                    // 状态写入失败不阻塞生成
                }
                AppExecutors.get().main(() -> ApiClient.getInstance(app).generateStudyMaterial(
                        source, summary, apiAngle, new ApiCallback<StudyMaterialData>() {
                            @Override
                            public void onSuccess(StudyMaterialData data) {
                                AppExecutors.get().io(() -> {
                                    try {
                                        List<Flashcard> cards = StudyMaterialService.fromRemote(data);
                                        if (cards.isEmpty()) {
                                            repository.setFlashcardGenerationStatus(lectureId,
                                                    StudyMaterialService.STATUS_FAILED, angleKey,
                                                    "没有合格的卡片");
                                        } else {
                                            repository.replaceFlashcards(lectureId, cards, angleKey);
                                        }
                                    } catch (RuntimeException ignored) {
                                        // 忽略单篇写入失败，继续下一篇
                                    } finally {
                                        release(lectureId);
                                        enqueue(app);
                                    }
                                });
                            }

                            @Override
                            public void onError(ApiException error) {
                                AppExecutors.get().io(() -> {
                                    try {
                                        repository.setFlashcardGenerationStatus(lectureId,
                                                StudyMaterialService.STATUS_FAILED, angleKey,
                                                error == null ? "" : error.getMessage());
                                    } catch (RuntimeException ignored) {
                                        // 忽略单篇状态写入失败
                                    } finally {
                                        release(lectureId);
                                        enqueue(app);
                                    }
                                });
                            }
                        }));
            });
        });
    }

    private static void finish() {
        synchronized (LOCK) {
            running = false;
        }
    }
}
