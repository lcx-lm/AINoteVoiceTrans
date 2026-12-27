package com.classnote.app.ui.settings;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.content.FileProvider;

import com.classnote.app.R;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.classnote.app.capability.BackupManager;
import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.data.local.LectureRepository;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.AiConfigData;
import com.classnote.app.model.Lecture;
import com.classnote.app.ui.auth.LoginActivity;
import com.classnote.app.util.AppExecutors;

import java.io.File;
import java.util.List;

public class SettingsActivity extends AppCompatActivity {

    private AppPreferences preferences;
    private LectureRepository repository;
    private TextView tvStatNotes;
    private TextView tvStatFav;
    private TextView tvStatCollections;
    private TextView tvSettingsDuration;
    private TextView tvSettingsServerBadge;
    private View viewSettingsAiDot;
    private TextView tvThemeModeTitle;
    /** 从备份恢复：选一个 zip 文件。 */
    private final ActivityResultLauncher<String[]> backupRestoreLauncher =
            registerForActivityResult(new ActivityResultContracts.OpenDocument(), this::onBackupPicked);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        preferences = new AppPreferences(this);
        repository = LectureRepository.get(this);

        ImageButton btnBack = findViewById(R.id.btnSettingsBack);
        TextView tvUsername = findViewById(R.id.tvSettingsUsername);
        TextView tvServer = findViewById(R.id.tvSettingsServer);
        tvStatNotes = findViewById(R.id.tvStatNotes);
        tvStatFav = findViewById(R.id.tvStatFav);
        tvStatCollections = findViewById(R.id.tvStatCollections);
        tvSettingsDuration = findViewById(R.id.tvSettingsDuration);
        tvSettingsServerBadge = findViewById(R.id.tvSettingsServerBadge);
        viewSettingsAiDot = findViewById(R.id.viewSettingsAiDot);
        tvThemeModeTitle = findViewById(R.id.tvThemeModeTitle);

        btnBack.setOnClickListener(v -> finish());
        findViewById(R.id.rowAiConfig).setOnClickListener(v ->
                startActivity(new Intent(this, AiConfigActivity.class)));
        View rowServer = findViewById(R.id.rowSettingsServer);
        if (rowServer != null) {
            rowServer.setOnClickListener(v -> showServerInfo());
        }
        //外观：深色模式与退出登录（原在右上角齿轮弹层里，移到 AI 服务下方）
        View rowDarkMode = findViewById(R.id.rowDarkMode);
        if (rowDarkMode != null) {
            rowDarkMode.setOnClickListener(v -> showThemeModeDialog());
        }
        View rowLogout = findViewById(R.id.rowLogout);
        if (rowLogout != null) {
            rowLogout.setOnClickListener(v -> confirmLogout());
        }
        //数据备份与恢复
        View rowBackup = findViewById(R.id.rowBackup);
        if (rowBackup != null) {
            rowBackup.setOnClickListener(v -> showBackupDialog());
        }
        String username = preferences.getUsername();
        tvUsername.setText(TextUtils.isEmpty(username) ? getString(R.string.unknown_user) : username);
        //昵称下方显示学院名（老账号没填学院时隐藏）
        TextView tvCollege = findViewById(R.id.tvSettingsCollege);
        if (tvCollege != null) {
            String college = preferences.getCollege();
            if (TextUtils.isEmpty(college)) {
                tvCollege.setVisibility(View.GONE);
            } else {
                tvCollege.setText(college);
                tvCollege.setVisibility(View.VISIBLE);
            }
        }
        View rowProfile = findViewById(R.id.rowSettingsProfile);
        if (rowProfile != null) {
            rowProfile.setOnClickListener(v ->
                    startActivity(new Intent(this, ProfileActivity.class)));
        }
        //点顶部头像或用户名也能进入「我的资料」修改头像和昵称
        View.OnClickListener openProfile = v ->
                startActivity(new Intent(this, ProfileActivity.class));
        ImageView ivSettingsAvatar = findViewById(R.id.ivSettingsAvatar);
        if (ivSettingsAvatar != null) {
            // 点头像直接弹出「相册 / 拍照」选择，不跳资料页
            ivSettingsAvatar.setOnClickListener(v -> showAvatarSourceDialog());
        }
        if (tvUsername != null) {
            tvUsername.setOnClickListener(openProfile);
        }
        tvServer.setText(preferences.getServerUrl());
        if (tvSettingsServerBadge != null) {
            tvSettingsServerBadge.setText(R.string.settings_state_connected);
        }

        bindThemeSummary();
        loadStats();
    }

    /** 顶部头像：有自定义头像就显示圆形图片，否则恢复默认小人图标。 */
    private void loadSettingsAvatar() {
        ImageView avatar = findViewById(R.id.ivSettingsAvatar);
        if (avatar == null) {
            return;
        }
        java.io.File file = new java.io.File(getFilesDir(), "profile_avatar.jpg");
        if (file.exists()) {
            android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(file.getAbsolutePath());
            if (bmp != null) {
                avatar.setImageTintList(null);
                avatar.setPadding(0, 0, 0, 0);
                avatar.setImageBitmap(circleCropBitmap(bmp));
                avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
                return;
            }
        }
        avatar.setImageTintList(android.content.res.ColorStateList.valueOf(getColor(R.color.primary_dark)));
        int pad = Math.round(getResources().getDisplayMetrics().density * 10);
        avatar.setPadding(pad, pad, pad, pad);
        avatar.setImageResource(R.drawable.ic_person);
        avatar.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    }

    private static final int REQ_AVATAR_GALLERY = 3001;
    private static final int REQ_AVATAR_CAMERA = 3002;

    /** 点头像：选择从相册选图或直接拍照。 */
    private void showAvatarSourceDialog() {
        String[] items = {getString(R.string.profile_avatar_from_gallery), getString(R.string.profile_avatar_take_photo)};
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.profile_avatar_change)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        pickAvatarFromGallery();
                    } else {
                        takeAvatarPhoto();
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void pickAvatarFromGallery() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.profile_avatar_pick)),
                    REQ_AVATAR_GALLERY);
        } catch (Exception e) {
            Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private void takeAvatarPhoto() {
        try {
            java.io.File dir = new java.io.File(getFilesDir(), "avatar_camera");
            if (!dir.exists()) {
                dir.mkdirs();
            }
            java.io.File photo = new java.io.File(dir, "avatar_shot.jpg");
            cameraAvatarUri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", photo);
            cameraAvatarFile = photo;
            Intent intent = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
            intent.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraAvatarUri);
            intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, REQ_AVATAR_CAMERA);
        } catch (Exception e) {
            Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
        }
    }

    private Uri cameraAvatarUri;
    private java.io.File cameraAvatarFile;

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_AVATAR_GALLERY && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            if (saveAvatarFromUri(data.getData())) {
                loadSettingsAvatar();
                Toast.makeText(this, R.string.profile_avatar_saved, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQ_AVATAR_CAMERA && resultCode == RESULT_OK) {
            if (cameraAvatarFile != null && cameraAvatarFile.exists()
                    && saveAvatarFromUri(Uri.fromFile(cameraAvatarFile))) {
                loadSettingsAvatar();
                Toast.makeText(this, R.string.profile_avatar_saved, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
            }
            cameraAvatarFile = null;
            cameraAvatarUri = null;
        }
    }

    /** 把选中的图片压到 512 内并保存为 profile_avatar.jpg。 */
    private boolean saveAvatarFromUri(Uri uri) {
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return false;
            }
            android.graphics.Bitmap source = android.graphics.BitmapFactory.decodeStream(in);
            if (source == null) {
                return false;
            }
            int max = 512;
            int w = source.getWidth();
            int h = source.getHeight();
            if (w > max || h > max) {
                float scale = Math.min((float) max / w, (float) max / h);
                source = android.graphics.Bitmap.createScaledBitmap(source,
                        Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
            }
            try (java.io.FileOutputStream out = new java.io.FileOutputStream(
                    new java.io.File(getFilesDir(), "profile_avatar.jpg"), false)) {
                source.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, out);
                out.flush();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** 圆形裁剪头像位图。 */
    private android.graphics.Bitmap circleCropBitmap(android.graphics.Bitmap source) {
        int size = Math.min(source.getWidth(), source.getHeight());
        android.graphics.Bitmap output = android.graphics.Bitmap.createBitmap(
                size, size, android.graphics.Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(output);
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setAntiAlias(true);
        float radius = size / 2f;
        paint.setShader(new android.graphics.BitmapShader(
                source, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
        canvas.drawCircle(radius, radius, radius, paint);
        return output;
    }

    /** 主题行标题直接显示当前所选模式：跟随系统 / 浅色模式 / 深色模式。 */
    private void bindThemeSummary() {
        if (tvThemeModeTitle != null) {
            tvThemeModeTitle.setText(themeModeLabel(preferences.getThemeMode()));
        }
    }

    private int themeModeLabel(int mode) {
        if (mode == AppPreferences.THEME_DARK) {
            return R.string.settings_theme_dark;
        }
        if (mode == AppPreferences.THEME_LIGHT) {
            return R.string.settings_theme_light;
        }
        return R.string.settings_theme_follow_system;
    }

    private boolean isNightMode() {
        int mode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private void showThemeModeDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_theme_mode, null);
        dialog.setContentView(content);

        ((TextView) content.findViewById(R.id.tvThemeDialogTitle)).setText(
                themeModeLabel(preferences.getThemeMode()));
        RadioGroup group = content.findViewById(R.id.rgThemeMode);
        int mode = preferences.getThemeMode();
        int checkedId = mode == AppPreferences.THEME_DARK
                ? R.id.rbThemeDark
                : mode == AppPreferences.THEME_LIGHT ? R.id.rbThemeLight : R.id.rbThemeFollowSystem;
        group.check(checkedId);
        group.setOnCheckedChangeListener((radioGroup, id) -> {
            dialog.dismiss();
            int newMode = id == R.id.rbThemeDark
                    ? AppPreferences.THEME_DARK
                    : id == R.id.rbThemeLight ? AppPreferences.THEME_LIGHT : AppPreferences.THEME_FOLLOW_SYSTEM;
            if (newMode == preferences.getThemeMode()) {
                return;
            }
            preferences.setThemeMode(newMode);
            applyThemeMode(newMode);
        });
        content.findViewById(R.id.btnThemeCancel).setOnClickListener(v -> dialog.dismiss());

        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.84f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);
            window.setGravity(Gravity.CENTER);
        }
    }

    private void applyThemeMode(int mode) {
        int nightMode;
        if (mode == AppPreferences.THEME_DARK) {
            nightMode = AppCompatDelegate.MODE_NIGHT_YES;
        } else if (mode == AppPreferences.THEME_LIGHT) {
            nightMode = AppCompatDelegate.MODE_NIGHT_NO;
        } else {
            nightMode = AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        }
        AppCompatDelegate.setDefaultNightMode(nightMode);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (repository != null) {
            loadStats();
        }
        bindThemeSummary();
        bindProfileHeader();
        loadAiConfigSummary();
    }

    /** 同步顶部卡片的头像、昵称与学院（从「我的资料」修改后返回时刷新）。 */
    private void bindProfileHeader() {
        loadSettingsAvatar();
        TextView tvUsername = findViewById(R.id.tvSettingsUsername);
        if (tvUsername != null) {
            String username = preferences.getUsername();
            tvUsername.setText(TextUtils.isEmpty(username)
                    ? getString(R.string.unknown_user) : username);
        }
        TextView tvCollege = findViewById(R.id.tvSettingsCollege);
        if (tvCollege != null) {
            String college = preferences.getCollege();
            if (TextUtils.isEmpty(college)) {
                tvCollege.setVisibility(View.GONE);
            } else {
                tvCollege.setText(college);
                tvCollege.setVisibility(View.VISIBLE);
            }
        }
    }

    /** 只刷新 AI 模型设置标题旁的小绿点，不再显示服务商/模型那一行文字。 */
    private void loadAiConfigSummary() {
        if (viewSettingsAiDot == null) {
            return;
        }
        ApiClient.getInstance(this).getAiConfig(new ApiCallback<AiConfigData>() {
            @Override
            public void onSuccess(AiConfigData data) {
                if (isFinishing() || isDestroyed() || data == null) {
                    return;
                }
                viewSettingsAiDot.setVisibility(View.VISIBLE);
            }

            @Override
            public void onError(ApiException error) {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                viewSettingsAiDot.setVisibility(View.GONE);
            }
        });
    }

    /** 我的资料：昵称 / 学号 / 学院。 */
    private void showProfileInfo() {
        String username = preferences.getUsername();
        String studentId = preferences.getStudentId();
        String college = preferences.getCollege();
        String notSet = getString(R.string.ai_config_not_set);
        String message = getString(R.string.settings_profile_nickname,
                TextUtils.isEmpty(username) ? notSet : username)
                + "\n" + getString(R.string.settings_profile_student_id,
                TextUtils.isEmpty(studentId) ? notSet : studentId)
                + "\n" + getString(R.string.settings_profile_college,
                TextUtils.isEmpty(college) ? notSet : college);
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.settings_profile_title)
                .setMessage(message)
                .setPositiveButton(R.string.action_confirm, null)
                .show();
    }

    private void showServerInfo() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.ui_settings_account_title)
                .setMessage(getString(R.string.settings_server, preferences.getServerUrl())
                        + "\n" + getString(R.string.settings_account,
                        TextUtils.isEmpty(preferences.getUsername())
                                ? getString(R.string.unknown_user) : preferences.getUsername())
                        + "\n\n" + getString(R.string.settings_server_info))
                .setPositiveButton(R.string.action_confirm, null)
                .show();
    }

    static String providerDisplayName(String provider) {
        String value = provider == null ? "" : provider.trim().toLowerCase(java.util.Locale.ROOT);
        switch (value) {
            case "deepseek":
                return "DeepSeek";
            case "openai":
                return "OpenAI";
            case "siliconflow":
                return "硅基流动";
            case "openrouter":
                return "OpenRouter";
            case "dashscope":
                return "通义千问";
            case "custom":
                return "自定义";
            default:
                return value.isEmpty() ? "系统默认" : value;
        }
    }

    private void loadStats() {
        AppExecutors.get().io(() -> {
            List<Lecture> lectures = repository.listLectures(false);
            int favorites = 0;
            long totalDurationMs = 0L;
            for (Lecture lecture : lectures) {
                if (lecture.isFavorite()) {
                    favorites++;
                }
                totalDurationMs += Math.max(0L, lecture.getDurationMs());
            }
            int collections = repository.listCollections().size();
            int notes = lectures.size();
            final int favCount = favorites;
            final String durationText = formatTotalDuration(totalDurationMs);
            AppExecutors.get().main(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                tvStatNotes.setText(String.valueOf(notes));
                tvStatFav.setText(String.valueOf(favCount));
                tvStatCollections.setText(String.valueOf(collections));
                tvSettingsDuration.setText("录音时长 " + durationText);
            });
        });
    }

    private String formatTotalDuration(long durationMs) {
        long totalSeconds = Math.max(0L, durationMs / 1000L);
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        return String.format(java.util.Locale.CHINA, "%02d:%02d:%02d", hours, minutes, seconds);
    }

    private void confirmLogout() {
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.logout_button)
                .setMessage(R.string.logout_confirm_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> logout())
                .show();
    }

    private void logout() {
        preferences.clearSession();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    // ---------------- 数据备份与恢复 ----------------

    /** 备份入口弹窗：导出全部备份，或从 zip 恢复。 */
    private void showBackupDialog() {
        String[] options = {
                getString(R.string.backup_export),
                getString(R.string.backup_restore)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.backup_dialog_title)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        exportBackup();
                    } else {
                        backupRestoreLauncher.launch(new String[]{"application/zip", "*/*"});
                    }
                })
                .setNegativeButton(R.string.action_cancel, null)
                .show();
    }

    private void exportBackup() {
        Toast.makeText(this, R.string.backup_exporting, Toast.LENGTH_SHORT).show();
        AppExecutors.get().io(() -> {
            try {
                final File zip = BackupManager.exportBackup(this);
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    shareBackup(zip);
                });
            } catch (Exception e) {
                final String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Toast.makeText(this, getString(R.string.backup_export_failed, message),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void shareBackup(File zip) {
        try {
            Uri uri = FileProvider.getUriForFile(this,
                    getPackageName() + ".fileprovider", zip);
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("application/zip");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            Intent chooser = Intent.createChooser(send, getString(R.string.backup_export_chooser));
            chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(chooser);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, getString(R.string.backup_export_failed, "没有可用的分享应用"),
                    Toast.LENGTH_LONG).show();
        } catch (RuntimeException e) {
            Toast.makeText(this, getString(R.string.backup_export_failed,
                    e.getMessage() == null ? "未知错误" : e.getMessage()), Toast.LENGTH_LONG).show();
        }
    }

    /** 选好备份文件后先二次确认，再后台恢复并重启应用让所有数据重新加载。 */
    private void onBackupPicked(Uri uri) {
        if (uri == null) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.backup_restore_confirm_title)
                .setMessage(R.string.backup_restore_confirm_message)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_confirm, (dialog, which) -> restoreBackup(uri))
                .show();
    }

    private void restoreBackup(Uri uri) {
        Toast.makeText(this, R.string.backup_restoring, Toast.LENGTH_SHORT).show();
        AppExecutors.get().io(() -> {
            try {
                BackupManager.restoreBackup(this, uri);
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Toast.makeText(this, R.string.backup_restore_done, Toast.LENGTH_SHORT).show();
                    relaunchApp();
                });
            } catch (Exception e) {
                final String message = e.getMessage() == null ? "未知错误" : e.getMessage();
                AppExecutors.get().main(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    Toast.makeText(this, getString(R.string.backup_restore_failed, message),
                            Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** 恢复后重启到登录页（会话在备份外，需重新登录，本地数据已是备份内容）。 */
    private void relaunchApp() {
        Intent intent = new Intent(this, LoginActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
