package com.classnote.app.ui.auth;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.CheckBox;
import android.widget.LinearLayout;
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

public class RegisterActivity extends AppCompatActivity {

    /** 学院列表（注册时下拉选择；与「我的资料」修改共用同一份清单）。 */
    static final String[] COLLEGES = RegisterCollegeList.COLLEGES;

    private AppPreferences preferences;
    private TextInputEditText etRegRealName;
    private TextInputEditText etRegUsername;
    private TextInputEditText etRegPassword;
    private TextInputEditText etRegStudentId;
    private TextInputEditText etRegPhone;
    private TextInputEditText etRegConfirmPassword;
    private TextView tvRegCollege;
    private MaterialButton btnRegister;
    private ProgressBar progressRegister;
    private CheckBox cbAgree;
    private String selectedCollege = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        applyLightStatusBar();
        setContentView(R.layout.activity_register);

        preferences = new AppPreferences(this);

        TextView tvRegisterServer = findViewById(R.id.tvRegisterServer);
        etRegRealName = findViewById(R.id.etRegRealName);
        etRegUsername = findViewById(R.id.etRegUsername);
        etRegStudentId = findViewById(R.id.etRegStudentId);
        tvRegCollege = findViewById(R.id.tvRegCollege);
        etRegPhone = findViewById(R.id.etRegPhone);
        etRegPassword = findViewById(R.id.etRegPassword);
        etRegConfirmPassword = findViewById(R.id.etRegConfirmPassword);
        btnRegister = findViewById(R.id.btnRegister);
        progressRegister = findViewById(R.id.progressRegister);
        MaterialButton btnBackToLogin = findViewById(R.id.btnBackToLogin);
        cbAgree = findViewById(R.id.cbAgree);

        tvRegisterServer.setText(getString(R.string.register_server_info, preferences.getServerUrl()));

        findViewById(R.id.rowRegCollege).setOnClickListener(v -> showCollegePicker());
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

    /** 学院下拉：弹出选项列表，选中即回填。 */
    private void showCollegePicker() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_college_picker, null);
        final android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(content);
        LinearLayout options = content.findViewById(R.id.llCollegeOptions);
        for (final String college : COLLEGES) {
            TextView tv = new TextView(this);
            tv.setText(college);
            tv.setTextSize(14f);
            tv.setTextColor(getColor(R.color.text_primary));
            tv.setGravity(Gravity.CENTER_VERTICAL);
            tv.setOnClickListener(v -> {
                selectedCollege = college;
                tvRegCollege.setText(college);
                tvRegCollege.setTextColor(getColor(R.color.text_primary));
                dialog.dismiss();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Math.round(44 * getResources().getDisplayMetrics().density));
            options.addView(tv, lp);
        }
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.78f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void attemptRegister() {
        String realName = textOf(etRegRealName).trim();
        String username = textOf(etRegUsername).trim();
        String studentId = textOf(etRegStudentId).trim();
        String college = selectedCollege.trim();
        String phone = textOf(etRegPhone).trim();
        String password = textOf(etRegPassword);
        String confirmPassword = textOf(etRegConfirmPassword);

        if (realName.isEmpty()) {
            etRegRealName.setError(getString(R.string.register_real_name_empty));
            etRegRealName.requestFocus();
            return;
        }
        // 用户名：3-32 位字母、数字或下划线（规则保留，只是界面上不再显示提示文字）
        if (!username.matches("^[\\p{L}\\p{N}_]{3,32}$")) {
            etRegUsername.setError(getString(R.string.register_username_rule));
            etRegUsername.requestFocus();
            return;
        }
        if (studentId.isEmpty()) {
            etRegStudentId.setError(getString(R.string.login_student_id_empty));
            etRegStudentId.requestFocus();
            return;
        }
        if (college.isEmpty()) {
            Toast.makeText(this, R.string.register_college_empty_tip, Toast.LENGTH_SHORT).show();
            return;
        }
        if (phone.isEmpty()) {
            etRegPhone.setError(getString(R.string.register_phone_empty));
            etRegPhone.requestFocus();
            return;
        }
        if (!phone.matches("^\\d{11}$")) {
            etRegPhone.setError(getString(R.string.register_phone_rule));
            etRegPhone.requestFocus();
            return;
        }
        // 密码：6-64 位（规则保留，界面上不再显示提示文字）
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

        ApiClient.getInstance(this).register(realName, username, studentId, college, phone, password,
                new ApiCallback<AuthData>() {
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
                        // 注册成功不直接进主界面：回到登录页，带上学号和密码让用户自己登录
                        Toast.makeText(RegisterActivity.this, R.string.register_success_go_login,
                                Toast.LENGTH_LONG).show();
                        backToLogin(studentId, password);
                    }

                    @Override
                    public void onError(ApiException error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        setLoading(false);
                        Toast.makeText(RegisterActivity.this,
                                error == null ? "" : error.getMessage(), Toast.LENGTH_LONG).show();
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

    /** 回到登录页，并把刚才注册的学号和密码带过去自动填好。 */
    private void backToLogin(String studentId, String password) {
        Intent data = new Intent();
        data.putExtra(LoginActivity.EXTRA_PREFILL_STUDENT_ID, studentId);
        data.putExtra(LoginActivity.EXTRA_PREFILL_PASSWORD, password);
        setResult(RESULT_OK, data);
        finish();
    }
}
