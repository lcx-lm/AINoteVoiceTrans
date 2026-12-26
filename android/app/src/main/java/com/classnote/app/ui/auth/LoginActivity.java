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
    private static final String KEY_LAST_USERNAME = "last_username";

    private AppPreferences preferences;
    private SharedPreferences uiPrefs;
    private TextInputEditText etServerUrl;
    private TextInputEditText etUsername;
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

        applyLightStatusBar();
        setContentView(R.layout.activity_login);

        uiPrefs = getSharedPreferences(AUTH_UI_PREFS, MODE_PRIVATE);
        etServerUrl = findViewById(R.id.etServerUrl);
        etUsername = findViewById(R.id.etUsername);
        etPassword = findViewById(R.id.etPassword);
        btnLogin = findViewById(R.id.btnLogin);
        progressLogin = findViewById(R.id.progressLogin);
        MaterialButton btnGoRegister = findViewById(R.id.btnGoRegister);
        cbRemember = findViewById(R.id.cbRemember);
        layoutServerPanel = findViewById(R.id.layoutServerPanel);
        tvServerToggle = findViewById(R.id.tvServerToggle);

        etServerUrl.setText(preferences.getServerUrl());
        boolean remember = uiPrefs.getBoolean(KEY_REMEMBER, false);
        cbRemember.setChecked(remember);
        if (remember) {
            etUsername.setText(uiPrefs.getString(KEY_LAST_USERNAME, ""));
        }

        tvServerToggle.setOnClickListener(v -> toggleServerPanel());
        findViewById(R.id.tvLoginAgreement).setOnClickListener(v -> showTermsDialog());

        btnLogin.setOnClickListener(v -> attemptLogin());
        btnGoRegister.setOnClickListener(v -> {
            preferences.setServerUrl(AppPreferences.normalizeServerUrl(textOf(etServerUrl)));
            rememberAccountIfNeeded();
            startActivity(new Intent(this, RegisterActivity.class));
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

    private void attemptLogin() {
        String serverUrl = AppPreferences.normalizeServerUrl(textOf(etServerUrl));
        String username = textOf(etUsername).trim();
        String password = etPassword.getText() == null ? "" : etPassword.getText().toString();

        if (TextUtils.isEmpty(username)) {
            etUsername.setError(getString(R.string.login_username_empty));
            etUsername.requestFocus();
            return;
        }
        if (password.isEmpty()) {
            etPassword.setError(getString(R.string.login_password_empty));
            etPassword.requestFocus();
            return;
        }

        preferences.setServerUrl(serverUrl);
        setLoading(true);

        ApiClient.getInstance(this).login(username, password, new ApiCallback<AuthData>() {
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
                rememberAccountIfNeeded();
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
                Toast.makeText(LoginActivity.this, error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void rememberAccountIfNeeded() {
        boolean remember = cbRemember.isChecked();
        SharedPreferences.Editor editor = uiPrefs.edit().putBoolean(KEY_REMEMBER, remember);
        if (remember) {
            editor.putString(KEY_LAST_USERNAME, textOf(etUsername).trim());
        } else {
            editor.remove(KEY_LAST_USERNAME);
        }
        editor.apply();
    }

    private void setLoading(boolean loading) {
        btnLogin.setEnabled(!loading);
        btnLogin.setText(loading ? R.string.auth_loading_login : R.string.login_button);
        progressLogin.setVisibility(View.GONE);
    }

    private String textOf(android.widget.EditText editText) {
        return editText.getText() == null ? "" : editText.getText().toString();
    }

    private void openMain() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
