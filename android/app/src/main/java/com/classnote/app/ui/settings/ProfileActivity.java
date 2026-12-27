package com.classnote.app.ui.settings;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;
import com.classnote.app.data.local.AppPreferences;
import com.classnote.app.data.remote.ApiCallback;
import com.classnote.app.data.remote.ApiClient;
import com.classnote.app.data.remote.ApiException;
import com.classnote.app.model.User;
import com.google.android.material.textfield.TextInputEditText;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/** 我的资料：展示注册时填写的资料，仅支持修改头像与昵称（用户名）。 */
public class ProfileActivity extends AppCompatActivity {

    private static final int REQ_PICK_AVATAR = 2001;
    private static final String AVATAR_FILE = "profile_avatar.jpg";

    private AppPreferences preferences;
    private ImageView ivProfileAvatar;
    private TextView tvProfileNickname;
    private TextView tvProfileCollege;
    private TextView tvProfileNicknameValue;
    private TextView tvProfileRealName;
    private TextView tvProfileStudentId;
    private TextView tvProfileCollegeValue;
    private TextView tvProfilePhone;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);
        preferences = new AppPreferences(this);

        findViewById(R.id.btnProfileBack).setOnClickListener(v -> finish());
        findViewById(R.id.tvProfileEdit).setOnClickListener(v -> showEditSheet());

        ivProfileAvatar = findViewById(R.id.ivProfileAvatar);
        tvProfileNickname = findViewById(R.id.tvProfileNickname);
        tvProfileCollege = findViewById(R.id.tvProfileCollege);
        tvProfileNicknameValue = findViewById(R.id.tvProfileNicknameValue);
        tvProfileRealName = findViewById(R.id.tvProfileRealName);
        tvProfileStudentId = findViewById(R.id.tvProfileStudentId);
        tvProfileCollegeValue = findViewById(R.id.tvProfileCollegeValue);
        tvProfilePhone = findViewById(R.id.tvProfilePhone);

        ivProfileAvatar.setOnClickListener(v -> pickAvatar());
        loadAvatar();
        bindLocalAndLoad();
    }

    private void bindLocalAndLoad() {
        String notSet = getString(R.string.ai_config_not_set);
        bind(preferences.getUsername(), preferences.getCollege(), preferences.getRealName(),
                preferences.getStudentId(), preferences.getPhone(), notSet);

        // 尝试从后端拉最新资料，更新本地缓存
        ApiClient.getInstance(this).getProfile(new ApiCallback<User>() {
            @Override
            public void onSuccess(User user) {
                if (isFinishing() || isDestroyed() || user == null) {
                    return;
                }
                String n = TextUtils.isEmpty(user.getUsername()) ? preferences.getUsername() : user.getUsername();
                String c = TextUtils.isEmpty(user.getCollege()) ? preferences.getCollege() : user.getCollege();
                String r = TextUtils.isEmpty(user.getRealName()) ? preferences.getRealName() : user.getRealName();
                String s = TextUtils.isEmpty(user.getStudentId()) ? preferences.getStudentId() : user.getStudentId();
                String p = TextUtils.isEmpty(user.getPhone()) ? preferences.getPhone() : user.getPhone();
                bind(n, c, r, s, p, getString(R.string.ai_config_not_set));
            }

            @Override
            public void onError(ApiException error) {
                // 离线时用本地缓存
            }
        });
    }

    private void bind(String nickname, String college, String realName, String studentId,
                      String phone, String notSet) {
        tvProfileNickname.setText(TextUtils.isEmpty(nickname) ? notSet : nickname);
        tvProfileCollege.setText(TextUtils.isEmpty(college) ? "" : college);
        tvProfileNicknameValue.setText(TextUtils.isEmpty(nickname) ? notSet : nickname);
        tvProfileRealName.setText(TextUtils.isEmpty(realName) ? notSet : realName);
        tvProfileStudentId.setText(TextUtils.isEmpty(studentId) ? notSet : studentId);
        tvProfileCollegeValue.setText(TextUtils.isEmpty(college) ? notSet : college);
        tvProfilePhone.setText(TextUtils.isEmpty(phone) ? notSet : phone);
    }

    // ---------- 头像：从相册选图，压缩后存入应用私有目录 ----------

    private File avatarFile() {
        return new File(getFilesDir(), AVATAR_FILE);
    }

    private void loadAvatar() {
        File file = avatarFile();
        if (file.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (bmp != null) {
                ivProfileAvatar.setImageTintList(null);
                ivProfileAvatar.setPadding(0, 0, 0, 0);
                ivProfileAvatar.setImageBitmap(circleCrop(bmp));
                ivProfileAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
        }
    }

    /** 圆形裁剪头像。 */
    private Bitmap circleCrop(Bitmap source) {
        int size = Math.min(source.getWidth(), source.getHeight());
        Bitmap output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas canvas = new android.graphics.Canvas(output);
        android.graphics.Paint paint = new android.graphics.Paint();
        paint.setAntiAlias(true);
        float radius = size / 2f;
        android.graphics.BitmapShader shader = new android.graphics.BitmapShader(
                source, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
        paint.setShader(shader);
        canvas.drawCircle(radius, radius, radius, paint);
        return output;
    }

    /** 没有自定义头像时，恢复默认的淡蓝圆圈里小人图标。 */
    private void showDefaultAvatar() {
        ivProfileAvatar.setImageTintList(android.content.res.ColorStateList.valueOf(
                getColor(R.color.primary_dark)));
        ivProfileAvatar.setPadding(dp(14), dp(14), dp(14), dp(14));
        ivProfileAvatar.setImageResource(R.drawable.ic_person);
        ivProfileAvatar.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
    }

    private int dp(int value) {
        return Math.round(getResources().getDisplayMetrics().density * value);
    }

    private void pickAvatar() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(intent, getString(R.string.profile_avatar_pick)),
                    REQ_PICK_AVATAR);
        } catch (Exception e) {
            Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_PICK_AVATAR && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            if (saveAvatarFromUri(data.getData())) {
                loadAvatar();
                Toast.makeText(this, R.string.profile_avatar_saved, Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, R.string.profile_avatar_pick_failed, Toast.LENGTH_SHORT).show();
            }
        }
    }

    private boolean saveAvatarFromUri(Uri uri) {
        try (InputStream in = getContentResolver().openInputStream(uri)) {
            if (in == null) {
                return false;
            }
            Bitmap source = BitmapFactory.decodeStream(in);
            if (source == null) {
                return false;
            }
            // 缩到 512 以内再保存，避免头像过大占空间
            int max = 512;
            int w = source.getWidth();
            int h = source.getHeight();
            if (w > max || h > max) {
                float scale = Math.min((float) max / w, (float) max / h);
                source = Bitmap.createScaledBitmap(source,
                        Math.max(1, Math.round(w * scale)), Math.max(1, Math.round(h * scale)), true);
            }
            try (FileOutputStream out = new FileOutputStream(avatarFile(), false)) {
                source.compress(Bitmap.CompressFormat.JPEG, 88, out);
                out.flush();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- 修改资料：只改头像和昵称 ----------

    private void showEditSheet() {
        View content = LayoutInflater.from(this).inflate(R.layout.dialog_edit_profile, null);
        ImageView ivEditAvatar = content.findViewById(R.id.ivEditAvatar);
        TextInputEditText etNickname = content.findViewById(R.id.etEditNickname);
        TextView tvPickAvatar = content.findViewById(R.id.tvEditPickAvatar);

        etNickname.setText(preferences.getUsername());
        File file = avatarFile();
        if (file.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
            if (bmp != null) {
                ivEditAvatar.setImageTintList(null);
                ivEditAvatar.setPadding(0, 0, 0, 0);
                ivEditAvatar.setImageBitmap(circleCrop(bmp));
                ivEditAvatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
            }
        }
        View.OnClickListener pick = v -> pickAvatar();
        ivEditAvatar.setOnClickListener(pick);
        tvPickAvatar.setOnClickListener(pick);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.profile_edit_title)
                .setView(content)
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_save, null)
                .create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String nickname = textOf(etNickname).trim();
                    if (TextUtils.isEmpty(nickname)) {
                        Toast.makeText(this, R.string.profile_need_nickname, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (!nickname.matches("^[\\p{L}\\p{N}_]{3,32}$")) {
                        Toast.makeText(this, R.string.register_username_rule, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    saveNickname(nickname, dialog);
                }));
        dialog.show();
    }

    /** 只更新昵称（用户名），其余资料保持原值不变。 */
    private void saveNickname(String nickname, AlertDialog dialog) {
        ApiClient.getInstance(this).updateProfile(nickname,
                preferences.getRealName(), preferences.getStudentId(),
                preferences.getCollege(), preferences.getPhone(), preferences.getGender(),
                new ApiCallback<User>() {
                    @Override
                    public void onSuccess(User user) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        dialog.dismiss();
                        if (user != null) {
                            preferences.updateProfile(user.getUsername(), user.getRealName(),
                                    user.getStudentId(), user.getCollege(), user.getPhone(), user.getGender());
                        } else {
                            preferences.updateProfile(nickname, preferences.getRealName(),
                                    preferences.getStudentId(), preferences.getCollege(),
                                    preferences.getPhone(), preferences.getGender());
                        }
                        bindLocalAndLoad();
                        Toast.makeText(ProfileActivity.this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onError(ApiException error) {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        Toast.makeText(ProfileActivity.this,
                                error == null ? "" : error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                });
    }

    private String textOf(EditText editText) {
        if (editText == null) {
            return "";
        }
        return editText.getText() == null ? "" : editText.getText().toString();
    }
}
