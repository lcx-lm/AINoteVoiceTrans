package com.classnote.app.data.remote;

import android.content.Context;
import android.text.TextUtils;

import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.model.AckRequest;
import com.classnote.app.model.AudioPartData;
import com.classnote.app.model.AuthData;
import com.classnote.app.model.CreateJobRequest;
import com.classnote.app.model.JobData;
import com.classnote.app.model.JobResultData;
import com.classnote.app.model.User;
import com.classnote.app.util.AppExecutors;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Type;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class ApiClient {

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private static volatile ApiClient instance;

    private final AppPreferences preferences;
    private final OkHttpClient httpClient;
    private final Gson gson;

    private ApiClient(Context context) {
        preferences = new AppPreferences(context);
        gson = new Gson();
        httpClient = new OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(180, TimeUnit.SECONDS)
                .writeTimeout(300, TimeUnit.SECONDS)
                .build();
    }

    public static ApiClient getInstance(Context context) {
        if (instance == null) {
            synchronized (ApiClient.class) {
                if (instance == null) {
                    instance = new ApiClient(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    public void login(String username, String password, ApiCallback<AuthData> callback) {
        login(username, password, null, null, callback);
    }

    /** 登录：学号 + 密码（兼容传 username）。 */
    public void login(String username, String password, String studentId, String college,
                      ApiCallback<AuthData> callback) {
        JsonObject body = new JsonObject();
        if (username != null && !username.isEmpty()) {
            body.addProperty("username", username);
        }
        if (studentId != null && !studentId.isEmpty()) {
            body.addProperty("studentId", studentId);
        }
        body.addProperty("password", password);
        postJson("/api/v1/auth/login", body, AuthData.class, false, callback);
    }

    /** 学号 + 密码登录（登录页使用）。 */
    public void loginByStudentId(String studentId, String password, ApiCallback<AuthData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("studentId", studentId);
        body.addProperty("password", password);
        postJson("/api/v1/auth/login", body, AuthData.class, false, callback);
    }

    public void register(String username, String password, ApiCallback<AuthData> callback) {
        register(username, password, null, null, callback);
    }

    public void register(String username, String password, String studentId, String college,
                         ApiCallback<AuthData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("username", username);
        body.addProperty("password", password);
        if (studentId != null && !studentId.isEmpty()) {
            body.addProperty("studentId", studentId);
        }
        if (college != null && !college.isEmpty()) {
            body.addProperty("college", college);
        }
        postJson("/api/v1/auth/register", body, AuthData.class, false, callback);
    }

    /** 注册：真实姓名 / 用户名 / 学号 / 学院 / 手机号 / 密码。 */
    public void register(String realName, String username, String studentId, String college,
                         String phone, String password, ApiCallback<AuthData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("realName", realName);
        body.addProperty("username", username);
        body.addProperty("studentId", studentId);
        body.addProperty("college", college);
        body.addProperty("phone", phone);
        body.addProperty("password", password);
        postJson("/api/v1/auth/register", body, AuthData.class, false, callback);
    }

    /** 忘记密码第一步：真实姓名 + 学号 + 手机号核对，回调 resetToken。 */
    public void verifyPasswordReset(String realName, String studentId, String phone,
                                    ApiCallback<String> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("account", studentId);
        body.addProperty("college", realName);
        body.addProperty("phone", phone);
        postJson("/api/v1/auth/forgot-password/verify", body, JsonObject.class, false,
                new ApiCallback<JsonObject>() {
                    @Override
                    public void onSuccess(JsonObject data) {
                        String token = data == null ? null : data.get("resetToken").getAsString();
                        callback.onSuccess(token);
                    }

                    @Override
                    public void onError(ApiException error) {
                        callback.onError(error);
                    }
                });
    }

    /** 忘记密码第二步：resetToken + 新密码 + 确认密码。 */
    public void resetPassword(String resetToken, String newPassword, String confirmPassword,
                              ApiCallback<JsonObject> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("resetToken", resetToken);
        body.addProperty("newPassword", newPassword);
        body.addProperty("confirmPassword", confirmPassword);
        postJson("/api/v1/auth/forgot-password/reset", body, JsonObject.class, false, callback);
    }

    /** 获取当前用户资料。 */
    public void getProfile(ApiCallback<User> callback) {
        request("GET", "/api/v1/users/me", null, User.class, true, callback);
    }

    /** 修改资料：昵称(用户名)/真实姓名/学号/学院/手机号/性别。 */
    public void updateProfile(String username, String realName, String studentId, String college,
                              String phone, String gender, ApiCallback<User> callback) {
        com.google.gson.JsonObject body = new com.google.gson.JsonObject();
        body.addProperty("username", username);
        body.addProperty("realName", realName);
        body.addProperty("studentId", studentId);
        body.addProperty("college", college);
        body.addProperty("phone", phone);
        body.addProperty("gender", gender);
        RequestBody requestBody = RequestBody.create(gson.toJson(body), JSON);
        request("PUT", "/api/v1/users/me/profile", requestBody, User.class, true, callback);
    }

    public void sendSmsCode(String phone,
                            ApiCallback<com.classnote.app.model.SmsCodeResponse> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("phone", phone);
        postJson("/api/v1/auth/sms/send", body,
                com.classnote.app.model.SmsCodeResponse.class, false, callback);
    }

    public void smsLogin(String phone, String code, ApiCallback<AuthData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("phone", phone);
        body.addProperty("code", code);
        postJson("/api/v1/auth/sms/login", body, AuthData.class, false, callback);
    }

    /** 使用 refresh token 同步刷新会话，供 WebSocket 建连前及普通请求过期时调用。 */
    public synchronized boolean refreshAccessTokenBlocking() {
        String refreshToken = preferences.getRefreshToken();
        if (TextUtils.isEmpty(refreshToken)) {
            return false;
        }
        JsonObject body = new JsonObject();
        body.addProperty("refreshToken", refreshToken);
        Request request = new Request.Builder()
                .url(preferences.getServerUrl() + "/api/v1/auth/refresh")
                .header("Accept", "application/json")
                .post(RequestBody.create(gson.toJson(body), JSON))
                .build();
        try (Response response = httpClient.newCall(request).execute()) {
            String raw = response.body() == null ? "" : response.body().string();
            if (!response.isSuccessful() || raw.trim().isEmpty()) {
                return false;
            }
            JsonElement root = JsonParser.parseString(raw);
            if (!root.isJsonObject()) {
                return false;
            }
            JsonObject obj = root.getAsJsonObject();
            JsonElement success = obj.get("success");
            if (success == null || !success.isJsonPrimitive() || !success.getAsBoolean()) {
                return false;
            }
            JsonElement data = obj.get("data");
            if (data == null || !data.isJsonObject()) {
                return false;
            }
            AuthData authData = gson.fromJson(data, AuthData.class);
            if (authData == null || TextUtils.isEmpty(authData.getAccessToken())) {
                return false;
            }
            if (TextUtils.isEmpty(authData.getRefreshToken())) {
                authData.setRefreshToken(refreshToken);
            }
            preferences.saveSession(authData);
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public void logout(ApiCallback<Void> callback) {
        String refreshToken = preferences.getRefreshToken();
        if (TextUtils.isEmpty(refreshToken)) {
            AppExecutors.get().main(() -> {
                if (callback != null) {
                    callback.onSuccess(null);
                }
            });
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("refreshToken", refreshToken);
        postJson("/api/v1/auth/logout", body, null, true, callback);
    }

    public void uploadAudioPart(String lectureUid, int audioRevision, int partIndex,
                                int expectedPartCount, long startMs, long durationMs,
                                long overlapBeforeMs, String sha256, File file,
                                ApiCallback<AudioPartData> callback) {
        MediaType mediaType = MediaType.get(file.getName().endsWith(".wav") ? "audio/wav" : "audio/mp4");
        RequestBody fileBody = RequestBody.create(file, mediaType);
        MultipartBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("audioRevision", String.valueOf(audioRevision))
                .addFormDataPart("partIndex", String.valueOf(partIndex))
                .addFormDataPart("expectedPartCount", String.valueOf(expectedPartCount))
                .addFormDataPart("startMs", String.valueOf(startMs))
                .addFormDataPart("durationMs", String.valueOf(durationMs))
                .addFormDataPart("overlapBeforeMs", String.valueOf(overlapBeforeMs))
                .addFormDataPart("sha256", sha256)
                .addFormDataPart("file", file.getName(), fileBody)
                .build();
        String path = "/api/v1/lectures/" + lectureUid + "/audio-parts";
        request("POST", path, body, AudioPartData.class, true, callback);
    }

    public void liveTranscribe(File file, boolean translate,
                               ApiCallback<com.classnote.app.model.LiveTranscriptData> callback) {
        RequestBody fileBody = RequestBody.create(file, MediaType.get("audio/mp4"));
        MultipartBody body = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("translate", String.valueOf(translate))
                .addFormDataPart("file", file.getName(), fileBody)
                .build();
        request("POST", "/api/v1/live/transcribe", body,
                com.classnote.app.model.LiveTranscriptData.class, true, callback);
    }

    public void createJob(CreateJobRequest body, ApiCallback<JobData> callback) {
        postJson("/api/v1/jobs", body, JobData.class, true, callback);
    }

    public void getJob(String jobId, ApiCallback<JobData> callback) {
        getJson("/api/v1/jobs/" + jobId, JobData.class, true, callback);
    }

    public void getJobResult(String jobId, ApiCallback<JobResultData> callback) {
        getJson("/api/v1/jobs/" + jobId + "/result", JobResultData.class, true, callback);
    }

    public void chat(String question, java.util.List<String[]> references,
                     ApiCallback<com.classnote.app.model.ChatResponse> callback) {
        chat(question, references, null, callback);
    }

    public void chat(String question, java.util.List<String[]> references,
                     java.util.List<String[]> history,
                     ApiCallback<com.classnote.app.model.ChatResponse> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("question", question);
        if (references != null && !references.isEmpty()) {
            com.google.gson.JsonArray array = new com.google.gson.JsonArray();
            for (String[] ref : references) {
                if (ref == null || ref.length < 2) {
                    continue;
                }
                JsonObject item = new JsonObject();
                item.addProperty("title", ref[0]);
                item.addProperty("content", ref[1]);
                array.add(item);
            }
            body.add("references", array);
        }
        if (history != null && !history.isEmpty()) {
            com.google.gson.JsonArray array = new com.google.gson.JsonArray();
            for (String[] turn : history) {
                if (turn == null || turn.length < 2 || TextUtils.isEmpty(turn[1])) {
                    continue;
                }
                JsonObject item = new JsonObject();
                item.addProperty("role", turn[0]);
                item.addProperty("content", turn[1]);
                array.add(item);
            }
            body.add("history", array);
        }
        postJson("/api/v1/chat", body,
                com.classnote.app.model.ChatResponse.class, true, callback);
    }

    public void generateStudyMaterial(String transcript, String summary, String summaryAngle,
                                      ApiCallback<com.classnote.app.model.StudyMaterialData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("transcript", transcript == null ? "" : transcript);
        body.addProperty("summary", summary == null ? "" : summary);
        body.addProperty("summaryAngle", summaryAngle == null ? "" : summaryAngle);
        postJson("/api/v1/study-material", body,
                com.classnote.app.model.StudyMaterialData.class, true, callback);
    }

    public void ackJob(String jobId, long clientTime, ApiCallback<JsonElement> callback) {
        postJson("/api/v1/jobs/" + jobId + "/ack", new AckRequest(clientTime),
                JsonElement.class, true, callback);
    }

    public void getAiConfig(ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        getJson("/api/v1/users/me/ai-config",
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    public void saveAiConfig(String mode, String provider, String baseUrl, String model,
                             String apiKey, Integer temperatureMilli, Integer maxOutputTokens,
                             ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        saveAiConfig(mode, provider, baseUrl, model, apiKey, temperatureMilli, maxOutputTokens,
                null, callback);
    }

    public void saveAiConfig(String mode, String provider, String baseUrl, String model,
                             String apiKey, Integer temperatureMilli, Integer maxOutputTokens,
                             String providerId,
                             ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        JsonObject body = buildAiConfigBody(mode, provider, baseUrl, model, apiKey,
                temperatureMilli, maxOutputTokens);
        if (providerId != null && !providerId.isEmpty()) {
            body.addProperty("providerId", providerId);
        }
        RequestBody requestBody = RequestBody.create(gson.toJson(body), JSON);
        request("PUT", "/api/v1/users/me/ai-config", requestBody,
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    // ---------------- 自定义服务商管理 ----------------

    public void createAiProvider(String name, String provider, String baseUrl, String model,
                                 String apiKey, Integer temperatureMilli, Integer maxOutputTokens,
                                 ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name == null ? "" : name);
        if (provider != null) {
            body.addProperty("provider", provider);
        }
        if (baseUrl != null) {
            body.addProperty("baseUrl", baseUrl);
        }
        if (model != null) {
            body.addProperty("model", model);
        }
        if (apiKey != null) {
            body.addProperty("apiKey", apiKey);
        }
        if (temperatureMilli != null) {
            body.addProperty("temperatureMilli", temperatureMilli);
        }
        if (maxOutputTokens != null) {
            body.addProperty("maxOutputTokens", maxOutputTokens);
        }
        postJson("/api/v1/users/me/ai-config/providers", body,
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    public void updateAiProvider(String providerId, String name, String provider, String baseUrl,
                                 String model, String apiKey, Integer temperatureMilli,
                                 Integer maxOutputTokens,
                                 ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        JsonObject body = new JsonObject();
        body.addProperty("name", name == null ? "" : name);
        if (provider != null) {
            body.addProperty("provider", provider);
        }
        if (baseUrl != null) {
            body.addProperty("baseUrl", baseUrl);
        }
        if (model != null) {
            body.addProperty("model", model);
        }
        if (apiKey != null && !apiKey.isEmpty()) {
            body.addProperty("apiKey", apiKey);
        }
        if (temperatureMilli != null) {
            body.addProperty("temperatureMilli", temperatureMilli);
        }
        if (maxOutputTokens != null) {
            body.addProperty("maxOutputTokens", maxOutputTokens);
        }
        RequestBody requestBody = RequestBody.create(gson.toJson(body), JSON);
        request("PUT", "/api/v1/users/me/ai-config/providers/" + providerId, requestBody,
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    public void deleteAiProvider(String providerId,
                                 ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        request("DELETE", "/api/v1/users/me/ai-config/providers/" + providerId, null,
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    public void resetAiConfig(ApiCallback<com.classnote.app.model.AiConfigData> callback) {
        request("DELETE", "/api/v1/users/me/ai-config", null,
                com.classnote.app.model.AiConfigData.class, true, callback);
    }

    public void testAiConfig(String mode, String provider, String baseUrl, String model,
                             String apiKey, Integer temperatureMilli, Integer maxOutputTokens,
                             ApiCallback<com.classnote.app.model.AiConfigTestData> callback) {
        JsonObject body = buildAiConfigBody(mode, provider, baseUrl, model, apiKey,
                temperatureMilli, maxOutputTokens);
        postJson("/api/v1/users/me/ai-config/test", body,
                com.classnote.app.model.AiConfigTestData.class, true, callback);
    }

    private JsonObject buildAiConfigBody(String mode, String provider, String baseUrl,
                                         String model, String apiKey,
                                         Integer temperatureMilli, Integer maxOutputTokens) {
        JsonObject body = new JsonObject();
        body.addProperty("mode", mode == null ? "" : mode);
        if (provider != null) {
            body.addProperty("provider", provider);
        }
        if (baseUrl != null) {
            body.addProperty("baseUrl", baseUrl);
        }
        if (model != null) {
            body.addProperty("model", model);
        }
        if (apiKey != null) {
            body.addProperty("apiKey", apiKey);
        }
        if (temperatureMilli != null) {
            body.addProperty("temperatureMilli", temperatureMilli);
        }
        if (maxOutputTokens != null) {
            body.addProperty("maxOutputTokens", maxOutputTokens);
        }
        return body;
    }

    public <T> void getJson(String path, Type dataType, boolean auth, ApiCallback<T> callback) {
        request("GET", path, null, dataType, auth, callback);
    }

    public <T> void postJson(String path, Object body, Type dataType, boolean auth, ApiCallback<T> callback) {
        String json = body == null ? "{}" : gson.toJson(body);
        RequestBody requestBody = RequestBody.create(json, JSON);
        request("POST", path, requestBody, dataType, auth, callback);
    }

    private <T> void request(String method, String path, RequestBody requestBody, Type dataType,
                             boolean auth, ApiCallback<T> callback) {
        AppExecutors.get().io(() -> {
            try {
                String url = preferences.getServerUrl() + normalizePath(path);
                Request.Builder builder = new Request.Builder()
                        .url(url)
                        .header("Accept", "application/json");

                if (auth && preferences.isAccessTokenExpired()) {
                    refreshAccessTokenBlocking();
                }

                if (auth) {
                    String token = preferences.getAccessToken();
                    if (!TextUtils.isEmpty(token)) {
                        builder.header("Authorization", "Bearer " + token);
                    }
                }

                if (requestBody != null) {
                    builder.method(method, requestBody);
                } else if ("GET".equals(method)) {
                    builder.get();
                } else if ("DELETE".equals(method)) {
                    builder.delete();
                } else {
                    builder.method(method, RequestBody.create("", JSON));
                }

                try (Response response = httpClient.newCall(builder.build()).execute()) {
                    int httpCode = response.code();
                    String raw = response.body() == null ? "" : response.body().string();

                    if (!response.isSuccessful()) {
                        deliverError(callback, parseError(httpCode, raw));
                        return;
                    }

                    if (raw.trim().isEmpty()) {
                        deliverSuccess(callback, null);
                        return;
                    }

                    JsonElement parsedElement;
                    try {
                        parsedElement = JsonParser.parseString(raw);
                    } catch (JsonParseException e) {
                        deliverError(callback, new ApiException("BAD_RESPONSE", "服务器返回的数据格式异常"));
                        return;
                    }

                    if (!parsedElement.isJsonObject()) {
                        deliverError(callback, new ApiException("BAD_RESPONSE", "服务器返回的数据格式异常"));
                        return;
                    }

                    JsonObject root = parsedElement.getAsJsonObject();
                    JsonElement successElement = root.get("success");
                    boolean success = successElement != null
                            && successElement.isJsonPrimitive()
                            && successElement.getAsBoolean();

                    if (!success) {
                        deliverError(callback, parseError(httpCode, raw));
                        return;
                    }

                    T data = null;
                    if (dataType != null) {
                        JsonElement dataElement = root.get("data");
                        if (dataElement != null && !dataElement.isJsonNull()) {
                            try {
                                data = gson.fromJson(dataElement, dataType);
                            } catch (JsonParseException e) {
                                deliverError(callback, new ApiException("BAD_RESPONSE", "服务器返回的数据解析失败"));
                                return;
                            }
                        }
                    }

                    deliverSuccess(callback, data);
                }
            } catch (IOException e) {
                String detail = e.getMessage() == null ? "" : "：" + e.getMessage();
                deliverError(callback, new ApiException("NETWORK_ERROR", "无法连接服务器，请检查服务器地址和网络" + detail));
            } catch (IllegalArgumentException e) {
                deliverError(callback, new ApiException("INVALID_URL", "服务器地址格式不正确"));
            }
        });
    }

    private String normalizePath(String path) {
        if (TextUtils.isEmpty(path)) {
            return "/";
        }
        return path.startsWith("/") ? path : "/" + path;
    }

    private ApiException parseError(int httpCode, String raw) {
        String code = "HTTP_" + httpCode;
        String message = "请求失败（HTTP " + httpCode + "）";

        if (!TextUtils.isEmpty(raw)) {
            try {
                JsonElement element = JsonParser.parseString(raw);
                if (element.isJsonObject()) {
                    JsonObject root = element.getAsJsonObject();
                    JsonElement errorElement = root.get("error");
                    if (errorElement != null && errorElement.isJsonObject()) {
                        JsonObject errorObject = errorElement.getAsJsonObject();
                        code = getString(errorObject, "code", code);
                        message = getString(errorObject, "message", message);
                    }
                }
            } catch (JsonParseException ignored) {
                // 非 JSON 错误响应使用默认错误信息
            }
        }

        return new ApiException(code, message);
    }

    private String getString(JsonObject object, String key, String fallback) {
        JsonElement element = object.get(key);
        if (element == null || element.isJsonNull() || !element.isJsonPrimitive()) {
            return fallback;
        }
        String value = element.getAsString();
        return TextUtils.isEmpty(value) ? fallback : value;
    }

    private <T> void deliverSuccess(ApiCallback<T> callback, T data) {
        if (callback == null) {
            return;
        }
        AppExecutors.get().main(() -> callback.onSuccess(data));
    }

    private <T> void deliverError(ApiCallback<T> callback, ApiException error) {
        if (callback == null) {
            return;
        }
        AppExecutors.get().main(() -> callback.onError(error));
    }
}
