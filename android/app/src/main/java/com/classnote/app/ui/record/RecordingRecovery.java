package com.classnote.app.ui.record;

import android.app.Activity;
import android.content.Intent;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.recorder.AudioChunkRecorder;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 未完成录音恢复入口：显示旧版未完成录音弹窗，并处理“继续录音 / 完成录音”。
 */
public final class RecordingRecovery {

    public interface Callback {
        /** 弹窗选择完成或继续后回调，用于让当前空白录音页退出。 */
        void afterHandled();
    }

    private RecordingRecovery() {
    }

    public static boolean showIfAvailable(AppCompatActivity activity, Callback callback) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }
        if (RecordActivity.isRecordingActive()) {
            return false;
        }
        List<AudioChunkRecorder.RecoverableSession> sessions =
                AudioChunkRecorder.findRecoverableSessions(activity);
        if (sessions == null || sessions.isEmpty()) {
            return false;
        }
        List<UnfinishedRecordingDialog.Item> items = new ArrayList<>();
        for (AudioChunkRecorder.RecoverableSession session : sessions) {
            UnfinishedRecordingDialog.Item item = new UnfinishedRecordingDialog.Item();
            item.session = session;
            item.title = session.getLectureUid();
            item.createdAt = session.getUpdatedAtMs();
            item.durationMs = session.getCompletedDurationMs();
            items.add(item);
        }
        UnfinishedRecordingDialog.show(activity, items, new UnfinishedRecordingDialog.Listener() {
            @Override
            public void onContinue(UnfinishedRecordingDialog.Item item) {
                Intent intent = new Intent(activity, RecordActivity.class);
                intent.putExtra(RecordActivity.EXTRA_RESUME_UID, item.session.getLectureUid());
                intent.putExtra(RecordActivity.EXTRA_RESUME_REVISION,
                        item.session.getAudioRevision());
                activity.startActivity(intent);
                if (callback != null) {
                    callback.afterHandled();
                }
            }

            @Override
            public void onFinish(UnfinishedRecordingDialog.Item item) {
                launchResult(activity, item.session);
                if (callback != null) {
                    callback.afterHandled();
                }
            }

            @Override
            public void onDismiss() {
                // 与旧版一致：直接关闭弹窗时把这些遗留录音收尾，避免下次反复弹出
                for (UnfinishedRecordingDialog.Item item : items) {
                    if (item.session != null) {
                        item.session.markIgnored();
                    }
                }
            }
        });
        return true;
    }

    public static void launchResult(Activity activity, AudioChunkRecorder.RecoverableSession session) {
        if (activity == null || session == null) {
            return;
        }
        ArrayList<String> paths = new ArrayList<>();
        List<AudioChunkRecorder.Chunk> chunks = session.getChunks();
        long[] starts = new long[chunks.size()];
        long[] durations = new long[chunks.size()];
        for (int i = 0; i < chunks.size(); i++) {
            AudioChunkRecorder.Chunk chunk = chunks.get(i);
            paths.add(chunk.getFile().getAbsolutePath());
            starts[i] = chunk.getStartMs();
            durations[i] = chunk.getDurationMs();
        }
        String time = new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA)
                .format(new Date(session.getUpdatedAtMs() > 0L
                        ? session.getUpdatedAtMs() : System.currentTimeMillis()));
        String title = activity.getString(R.string.record_title_format, time);
        session.markIgnored();
        Intent intent = new Intent(activity, RecordResultActivity.class);
        intent.putExtra(RecordResultActivity.EXTRA_TITLE, title);
        intent.putExtra(RecordResultActivity.EXTRA_DURATION_MS, session.getCompletedDurationMs());
        intent.putExtra(RecordResultActivity.EXTRA_LECTURE_UID, session.getLectureUid());
        intent.putExtra(RecordResultActivity.EXTRA_AUDIO_REVISION, session.getAudioRevision());
        intent.putStringArrayListExtra(RecordResultActivity.EXTRA_CHUNK_PATHS, paths);
        intent.putExtra(RecordResultActivity.EXTRA_CHUNK_STARTS, starts);
        intent.putExtra(RecordResultActivity.EXTRA_CHUNK_DURATIONS, durations);
        activity.startActivity(intent);
    }
}
