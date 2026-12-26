package com.classnote.app.ui.auth;

import android.content.Intent;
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

public class RegisterActivity extends AppCompatActivity {

    private AppPreferences preferences;
    private TextInputEditText etRegUsername;
    private TextInputEditText etRegPassword;
    private TextInputEditText etRegConfirmPassword;
    private MaterialButton btnRegister;
    private ProgressBar progressRegister;
    private CheckBox cbAgree;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        applyLightStatusBar();
        setContentView(R.layout.activity_register);

        preferences = new AppPreferences(this);

        TextView tvRegisterServer = findViewById(R.id.tvRegisterServer);
        etRegUsername = findViewById(R.id.etRegUsername);
        etRegPassword = findViewById(R.id.etRegPassword);
        etRegConfirmPassword = findViewById(R.id.etRegConfirmPassword);
        btnRegister = findViewById(R.id.btnRegister);
        progressRegister = findViewById(R.id.progressRegister);
        MaterialButton btnBackToLogin = findViewById(R.id.btnBackToLogin);
        cbAgree = findViewById(R.id.cbAgree);

        tvRegisterServer.setText(getString(R.string.register_server_info, preferences.getServerUrl()));

        btnRegister.setOnClickListener(v -> attemptRegister());
        btnBackToLogin.setOnClickListener(v -> finish());
        findViewById(R.id.btnAuthBack).setOnClickListener(v -> finish());
        cbAgree.setOnClickListener(v -> {
            if (cbAgree.isChecked()) {
                new AlertDialog.Builder(this)
                        .setTitle(R.string.auth_terms_title)
                        .setMessage(R.string.auth_terms_content)
                        .setNegativeButton("不同意", (dialog, which) -> cbAgree.setChecked(false))
                        .setPositiveButton("同意", null)
                        .show();
            }
        });
    }

    private void applyLightStatusBar() {
        getWindow().setStatusBarColor(getColor(R.color.bg_gradient_start));
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
    }

    private void attemptRegister() {
        String username = textOf(etRegUsername).trim();
        String password = textOf(etRegPassword);
        String confirmPassword = textOf(etRegConfirmPassword);

        if (!username.matches("^[\\p{L}\\p{N}_]{3,32}$")) {
            etRegUsername.setError(getString(R.string.register_username_rule));
            etRegUsername.requestFocus();
            return;
        }
        if (password.length() < 6 || password.length() > 64) {
            etRegPassword.setError(getString(R.string.register_password_rule));
            etRegPassword.requestFocus();
            return;
        }
        if (!password.equals(confirmPassword)) {
            etRegConfirmPassword.setError(getString(R.string.register_password_not_match));
            etRegConfirmPassword.requestFocus();
            return;
        }
        if (!cbAgree.isChecked()) {
            Toast.makeText(this, R.string.auth_agree_required, Toast.LENGTH_SHORT).show();
            return;
        }

        setLoading(true);

        ApiClient.getInstance(this).register(username, password, new ApiCallback<AuthData>() {
            @Override
            public void onSuccess(AuthData data) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setLoading(false);
                if (data == null || TextUtils.isEmpty(data.getAccessToken())) {
                    Toast.makeText(RegisterActivity.this, "注册返回数据异常", Toast.LENGTH_LONG).show();
                    return;
                }
                preferences.saveSession(data);
                Toast.makeText(RegisterActivity.this, R.string.register_success, Toast.LENGTH_SHORT).show();
                openMain();
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                setLoading(false);
                Toast.makeText(RegisterActivity.this, error.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void setLoading(boolean loading) {
        btnRegister.setEnabled(!loading);
        btnRegister.setText(loading ? R.string.auth_loading_register : R.string.register_button);
        progressRegister.setVisibility(View.GONE);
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
