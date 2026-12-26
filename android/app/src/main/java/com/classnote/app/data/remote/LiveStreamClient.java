package com.classnote.app.data.remote;

import android.content.Context;
import android.net.Uri;
import android.text.TextUtils;

import androidx.annotation.NonNull;

import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.util.AppExecutors;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

public class LiveStreamClient {

    public interface Listener {
        void onReady();

        void onPartial(String text);

        void onFinal(String text, String translation);

        void onError(String message);

        void onDone();
    }

    private final Context appContext;
    private final OkHttpClient httpClient;
    private final Listener listener;
    private final AppPreferences preferences;
    private final ApiClient apiClient;
    private final String serverUrl;
    private volatile WebSocket webSocket;
    private volatile boolean closing;
    private volatile String translateMode;

    public LiveStreamClient(Context context, boolean translate, Listener listener) {
        this(context, translate ? "en_to_zh" : "off", listener);
    }

    public LiveStreamClient(Context context, String translateMode, Listener listener) {
        this.appContext = context.getApplicationContext();
        this.listener = listener;
        this.preferences = new AppPreferences(appContext);
        this.apiClient = ApiClient.getInstance(appContext);
        this.translateMode = TextUtils.isEmpty(translateMode) ? "off" : translateMode;
        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(0, TimeUnit.MILLISECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build();
        String configuredServer = preferences.getServerUrl();
        this.serverUrl = configuredServer.startsWith("https://")
                ? "wss://" + configuredServer.substring("https://".length())
                : "ws://" + (configuredServer.startsWith("http://")
                ? configuredServer.substring("http://".length()) : configuredServer);
        AppExecutors.get().io(() -> {
            if (closing) {
                return;
            }
            if (preferences.isAccessTokenExpired()
                    && !apiClient.refreshAccessTokenBlocking()) {
                post(() -> listener.onError("登录状态已过期，请重新登录"));
                return;
            }
            if (!closing) {
                connect(true);
            }
        });
    }

    private void connect(boolean allowRetry) {
        if (closing) {
            return;
        }
        String mode = TextUtils.isEmpty(translateMode) ? "off" : translateMode;
        boolean translate = !"off".equals(mode);
        String url = serverUrl + "/ws/live-transcribe?token="
                + Uri.encode(preferences.getAccessToken()) + "&translate=" + translate
                + "&translate_mode=" + Uri.encode(mode);
        Request request = new Request.Builder().url(url).build();
        webSocket = httpClient.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(@NonNull WebSocket ws, @NonNull Response response) {
                String currentMode = TextUtils.isEmpty(translateMode) ? "off" : translateMode;
                ws.send("{\"type\":\"set_translate_mode\",\"translateMode\":\"" + currentMode + "\"}");
                post(() -> listener.onReady());
            }

            @Override
            public void onMessage(@NonNull WebSocket ws, @NonNull String text) {
                handleMessage(text);
            }

            @Override
            public void onClosing(@NonNull WebSocket ws, int code, @NonNull String reason) {
                ws.close(1000, null);
            }

            @Override
            public void onFailure(@NonNull WebSocket ws, @NonNull Throwable t, Response response) {
                if (closing) {
                    return;
                }
                if (allowRetry && response != null && response.code() != 101
                        && !TextUtils.isEmpty(preferences.getRefreshToken())) {
                    AppExecutors.get().io(() -> {
                        if (closing) {
                            return;
                        }
                        if (apiClient.refreshAccessTokenBlocking()) {
                            connect(false);
                        } else {
                            post(() -> listener.onError("登录状态已过期，请重新登录"));
                        }
                    });
                    return;
                }
                String detail = t.getMessage() == null ? "连接已断开" : t.getMessage();
                post(() -> listener.onError(detail));
            }
        });
    }

    public void sendPcm(byte[] pcm, int length) {
        WebSocket ws = webSocket;
        if (ws != null && !closing) {
            ws.send(ByteString.of(pcm, 0, length));
        }
    }

    public void setTranslate(boolean translate) {
        setTranslateMode(translate ? "en_to_zh" : "off");
    }

    public void setTranslateMode(String mode) {
        String value = TextUtils.isEmpty(mode) ? "off" : mode;
        translateMode = value;
        WebSocket ws = webSocket;
        if (ws != null && !closing) {
            ws.send("{\"type\":\"set_translate_mode\",\"translateMode\":\"" + value + "\"}");
        }
    }

    public void finish() {
        WebSocket ws = webSocket;
        if (ws == null || closing) {
            return;
        }
        ws.send("{\"type\":\"finish\"}");
    }

    public void close() {
        closing = true;
        WebSocket ws = webSocket;
        if (ws != null) {
            ws.close(1000, "stop");
        }
    }

    private void handleMessage(String raw) {
        if (TextUtils.isEmpty(raw)) {
            return;
        }
        try {
            JsonElement element = JsonParser.parseString(raw);
            if (!element.isJsonObject()) {
                return;
            }
            JsonObject node = element.getAsJsonObject();
            String type = node.has("type") ? node.get("type").getAsString() : "";
            String text = node.has("text") ? node.get("text").getAsString() : "";
            String translation = node.has("translation") && !node.get("translation").isJsonNull()
                    ? node.get("translation").getAsString() : null;
            if ("partial".equals(type)) {
                post(() -> listener.onPartial(text));
            } else if ("final".equals(type)) {
                post(() -> listener.onFinal(text, translation));
            } else if ("error".equals(type)) {
                post(() -> listener.onError(TextUtils.isEmpty(text) ? "实时转写暂不可用" : text));
            } else if ("done".equals(type)) {
                post(listener::onDone);
            }
        } catch (RuntimeException ignored) {
        }
    }

    private void post(Runnable runnable) {
        AppExecutors.get().main(runnable);
    }
}
