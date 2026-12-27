package com.classnote.app.ui.auth;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.CheckBox;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.classnote.app.MainActivity;
import com.classnote.app.R;
import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.AuthData;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class LoginActivity extends AppCompatActivity {

    private static final String AUTH_UI_PREFS = "auth_ui_prefs";
    private static final String KEY_REMEMBER = "remember_v2";
    private static final String KEY_LAST_STUDENT_ID = "last_student_id";

    /** 注册成功后带回登录页的学号与密码（自动填好，方便直接登录）。 */
    public static final String EXTRA_PREFILL_STUDENT_ID = "prefill_student_id";
    public static final String EXTRA_PREFILL_PASSWORD = "prefill_password";
    private static final int REQ_REGISTER = 1001;

    private AppPreferences preferences;
    private SharedPreferences uiPrefs;
    private TextInputEditText etServerUrl;
    private TextInputEditText etStudentId;
    private TextInputEditText etPassword;
    private MaterialButton btnLogin;
    private ProgressBar progressLogin;
    private CheckBox cbRemember;
    private View layoutServerPanel;
    private TextView tvServerToggle;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        preferences = new AppPreferences(this);
        if (preferences.isLoggedIn()) {
            openMain();
            return;
        }
        // 登录页固定浅色，避免之前选了深色导致登录页一片黑
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);

        applyLightStatusBar();
        setContentView(R.layout.activity_login);

        uiPrefs = getSharedPreferences(AUTH_UI_PREFS, MODE_PRIVATE);
        etServerUrl = findViewById(R.id.etServerUrl);
        etStudentId = findViewById(R.id.etStudentId);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        progressLogin = findViewById(R.id.progressLogin);
        View btnGoRegister = findViewById(R.id.btnGoRegister);
        cbRemember = findViewById(R.id.cbRemember);
        layoutServerPanel = findViewById(R.id.layoutServerPanel);
        tvServerToggle = findViewById(R.id.tvServerToggle);

        etServerUrl.setText(preferences.getServerUrl());
        boolean remember = uiPrefs.getBoolean(KEY_REMEMBER, false);
        cbRemember.setChecked(remember);
        if (remember) {
            etStudentId.setText(uiPrefs.getString(KEY_LAST_STUDENT_ID, ""));
        }

        tvServerToggle.setOnClickListener(v -> toggleServerPanel());
        findViewById(R.id.tvLoginAgreement).setOnClickListener(v -> showTermsDialog());
        applyTitleGradient();
        View btnForgot = findViewById(R.id.tvForgotPassword);
        if (btnForgot != null) {
            btnForgot.setOnClickListener(v -> showForgotPasswordDialog());
        }

        btnLogin.setOnClickListener(v -> attemptLogin());
        btnGoRegister.setOnClickListener(v -> {
            preferences.setServerUrl(AppPreferences.normalizeServerUrl(textOf(etServerUrl)));
            rememberAccountIfNeeded();
            startActivityForResult(new Intent(this, RegisterActivity.class), REQ_REGISTER);
        });
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_REGISTER && resultCode == RESULT_OK && data != null) {
            String studentId = data.getStringExtra(EXTRA_PREFILL_STUDENT_ID);
            String password = data.getStringExtra(EXTRA_PREFILL_PASSWORD);
            if (!TextUtils.isEmpty(studentId)) {
                etStudentId.setText(studentId);
            }
            if (!TextUtils.isEmpty(password)) {
                etPassword.setText(password);
            }
        }
    }

    /**
     * 把「聆简」两字填成设计稿那种上浅下深的淡蓝渐变：
     * LinearGradient + 覆盖式着色（文字本身用渐变 drawable 做 shader）。
     */
    private void applyTitleGradient() {
        TextView tvTitle = findViewById(R.id.tvLoginTitle);
        if (tvTitle == null) {
            return;
        }
        final int light = 0xFFDAE7F6;
        final int mid = 0xFFA9C3E2;
        final int deep = 0xFF78A7DA;
        tvTitle.post(() -> {
            int w = tvTitle.getWidth();
            int h = tvTitle.getHeight();
            if (w <= 0 || h <= 0) {
                return;
            }
            android.graphics.LinearGradient shader = new android.graphics.LinearGradient(
                    0, 0, w * 0.35f, h,
                    new int[]{light, mid, deep},
                    new float[]{0f, 0.55f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
            tvTitle.getPaint().setShader(shader);
            tvTitle.invalidate();
        });
    }

    private void applyLightStatusBar() {
        getWindow().setStatusBarColor(getColor(R.color.bg_gradient_start));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    private void toggleServerPanel() {
        boolean show = layoutServerPanel.getVisibility() != View.VISIBLE;
        layoutServerPanel.setVisibility(show ? View.VISIBLE : View.GONE);
        tvServerToggle.setText(show ? "服务器设置 ▴" : "服务器设置 ▾");
    }

    private void showTermsDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.auth_terms_title)
                .setMessage(R.string.auth_terms_content)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------- 忘记密码：第一步 身份核对 → 第二步 设置新密码 ----------

    /** 第一步：真实姓名 + 学号 + 手机号，后端核对通过后返回 resetToken。 */
    private void showForgotPasswordDialog() {
        View content = getLayoutInflater().inflate(R.layout.dialog_forgot_password, null);
        TextInputEditText etRealName = content.findViewById(R.id.etForgotRealName);
        TextInputEditText etStudentIdInput = content.findViewById(R.id.etForgotStudentId);
        TextInputEditText etPhone = content.findViewById(R.id.etForgotPhone);
        TextView tvResult = content.findViewById(R.id.tvForgotResult);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.forgot_password_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.forgot_password_next, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String realName = textOf(etRealName).trim();
                    String studentId = textOf(etStudentIdInput).trim();
                    String phone = textOf(etPhone).trim();
                    if (realName.isEmpty()) {
                        showResult(tvResult, getString(R.string.forgot_password_need_real_name), true);
                        return;
                    }
                    if (studentId.isEmpty()) {
                        showResult(tvResult, getString(R.string.forgot_password_need_student_id), true);
                        return;
                    }
                    if (phone.isEmpty()) {
                        showResult(tvResult, getString(R.string.forgot_password_need_phone), true);
                        return;
                    }
                    if (!phone.matches("^\\d{11}$")) {
                        showResult(tvResult, getString(R.string.forgot_password_phone_rule), true);
                        return;
                    }
                    showResult(tvResult, getString(R.string.forgot_password_submitting), false);
                    ApiClient.getInstance(this).verifyPasswordReset(realName, studentId, phone,
                            new ApiCallback<String>() {
                                @Override
                                public void onSuccess(String resetToken) {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    dialog.dismiss();
                                    showResetPasswordDialog(resetToken);
                                }

                                @Override
                                public void onError(ApiException error) {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    showResult(tvResult,
                                            error == null || TextUtils.isEmpty(error.getMessage())
                                                    ? getString(R.string.forgot_password_failed_default)
                                                    : error.getMessage(), true);
                                }
                            });
                }));
        dialog.show();
    }

    /** 第二步：新密码 + 确认密码（都带小眼睛），一致才可提交。 */
    private void showResetPasswordDialog(String resetToken) {
        View content = getLayoutInflater().inflate(R.layout.dialog_reset_password, null);
        TextInputEditText etNew = content.findViewById(R.id.etResetPassword);
        TextInputEditText etConfirm = content.findViewById(R.id.etResetConfirmPassword);
        TextView tvResult = content.findViewById(R.id.tvResetResult);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.reset_password_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String newPassword = textOf(etNew);
                    String confirmPassword = textOf(etConfirm);
                    if (newPassword.isEmpty()) {
                        showResult(tvResult, getString(R.string.reset_password_need_new), true);
                        return;
                    }
                    if (newPassword.length() < 6 || newPassword.length() > 64) {
                        showResult(tvResult, getString(R.string.reset_password_length_rule), true);
                        return;
                    }
                    if (confirmPassword.isEmpty()) {
                        showResult(tvResult, getString(R.string.reset_password_need_confirm), true);
                        return;
                    }
                    if (!newPassword.equals(confirmPassword)) {
                        showResult(tvResult, getString(R.string.reset_password_mismatch), true);
                        return;
                    }
                    showResult(tvResult, getString(R.string.reset_password_submitting), false);
                    ApiClient.getInstance(this).resetPassword(resetToken, newPassword, confirmPassword,
                            new ApiCallback<com.google.gson.JsonObject>() {
                                @Override
                                public void onSuccess(com.google.gson.JsonObject data) {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    dialog.dismiss();
                                    Toast.makeText(LoginActivity.this,
                                            R.string.reset_password_success, Toast.LENGTH_LONG).show();
                                }

                                @Override
                                public void onError(ApiException error) {
                                    if (isFinishing() || isDestroyed()) {
                                        return;
                                    }
                                    showResult(tvResult,
                                            error == null || TextUtils.isEmpty(error.getMessage())
                                                    ? getString(R.string.forgot_password_failed_default)
                                                    : error.getMessage(), true);
                                }
                            });
                }));
        dialog.show();
    }

    private void showResult(TextView tv, String message, boolean error) {
        if (tv == null) {
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
            return;
        }
        tv.setText(message);
        tv.setTextColor(getColor(error ? R.color.status_failed_text : R.color.text_secondary));
        tv.setVisibility(View.VISIBLE);
    }

    // ---------- 登录：学号 + 密码 ----------

    private void attemptLogin() {
        String serverUrl = AppPreferences.normalizeServerUrl(textOf(etServerUrl));
        String studentId = textOf(etStudentId).trim();
        String password = etPassword.getText() == null ? "" : etPassword.getText().toString();

        if (TextUtils.isEmpty(studentId)) {
            etStudentId.setError(getString(R.string.login_student_id_empty));
            etStudentId.requestFocus();
            return;
        }
        if (password.isEmpty()) {
            etPassword.setError(getString(R.string.login_password_empty));
            etPassword.requestFocus();
            return;
        }

        preferences.setServerUrl(serverUrl);
        setLoading(true);

        ApiClient.getInstance(this).loginByStudentId(studentId, password, new ApiCallback<AuthData>() {
            @Override
            public void onSuccess(AuthData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setLoading(false);
                if (data == null || TextUtils.isEmpty(data.getAccessToken())) {
                    Toast.makeText(LoginActivity.this, "登录返回数据异常", Toast.LENGTH_LONG).show();
                    return;
                }
                rememberAccountIfNeeded(studentId);
                preferences.saveSession(data);
                Toast.makeText(LoginActivity.this, R.string.login_success, Toast.LENGTH_SHORT).show();
                openMain();
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setLoading(false);
                Toast.makeText(LoginActivity.this,
                        error == null ? "" : error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void rememberAccountIfNeeded() {
        rememberAccountIfNeeded(textOf(etStudentId).trim());
    }

    private void rememberAccountIfNeeded(String studentId) {
        boolean remember = cbRemember.isChecked();
        SharedPreferences.Editor editor = uiPrefs.edit().putBoolean(KEY_REMEMBER, remember);
        if (remember) {
            editor.putString(KEY_LAST_STUDENT_ID, studentId);
        } else {
            editor.remove(KEY_LAST_STUDENT_ID);
        }
        editor.apply();
    }

    private void setLoading(boolean loading) {
        btnLogin.setEnabled(!loading);
        btnLogin.setText(loading ? R.string.auth_loading_login : R.string.login_button);
        progressLogin.setVisibility(View.GONE);
    }

    private String textOf(android.widget.EditText editText) {
        if (editText == null) {
            return "";
        }
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    private void openMain() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
