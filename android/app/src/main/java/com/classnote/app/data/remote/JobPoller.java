package com.classnote.app.data.remote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.classnote.app.model.JobData;

public class JobPoller {

    public interface Listener {

        void onJobUpdate(JobData job);

        void onPollError(String message, boolean finalFailure);
    }

    private static final long POLL_INTERVAL_MS = 2_000L;
    private static final long RETRY_INTERVAL_MS = 3_000L;
    private static final int MAX_CONSECUTIVE_ERRORS = 5;

    private final Context context;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Listener listener;
    private String jobId;
    private boolean running;
    private int consecutiveErrors;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            poll();
        }
    };

    public JobPoller(Context context) {
        this.context = context.getApplicationContext();
    }

    public void start(String jobId, Listener listener) {
        stop();
        this.jobId = jobId;
        this.listener = listener;
        this.running = true;
        this.consecutiveErrors = 0;
        poll();
    }

    public void stop() {
        running = false;
        handler.removeCallbacks(pollRunnable);
    }

    private void poll() {
        if (!running) {
            return;
        }

        ApiClient.getInstance(context).getJob(jobId, new ApiCallback<JobData>() {
            @Override
            public void onSuccess(JobData data) {
                if (!running) {
                    return;
                }
                consecutiveErrors = 0;
                if (data == null) {
                    scheduleNext(POLL_INTERVAL_MS);
                    return;
                }
                if (listener != null) {
                    listener.onJobUpdate(data);
                }
                if (data.isTerminal()) {
                    stop();
                } else {
                    scheduleNext(POLL_INTERVAL_MS);
                }
            }

            @Override
            public void onError(ApiException error) {
                if (!running) {
                    return;
                }
                consecutiveErrors++;
                if (consecutiveErrors >= MAX_CONSECUTIVE_ERRORS) {
                    stop();
                    if (listener != null) {
                        listener.onPollError(error.getMessage(), true);
                    }
                } else {
                    if (listener != null) {
                        listener.onPollError(error.getMessage(), false);
                    }
                    scheduleNext(RETRY_INTERVAL_MS);
                }
            }
        });
    }

    private void scheduleNext(long delayMs) {
        if (!running) {
            return;
        }
        handler.postDelayed(pollRunnable, delayMs);
    }
}
