package com.classnote.app.ui.message;

import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.classnote.app.R;

public class MessageActivity extends AppCompatActivity {

    private static final String PREFS = "classnote_messages";

    private final String[] titleKeys = {"title_0", "title_1", "title_2"};
    private SharedPreferences prefs;
    private LinearLayout llList;
    private TextView tvUnread;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_message);

        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        ImageButton btnBack = findViewById(R.id.btnMessageBack);
        tvUnread = findViewById(R.id.tvMessageUnread);
        llList = findViewById(R.id.llMessageList);
        TextView btnMarkAll = findViewById(R.id.btnMarkAllRead);

        btnBack.setOnClickListener(v -> finish());
        btnMarkAll.setOnClickListener(v -> {
            SharedPreferences.Editor editor = prefs.edit();
            for (String key : titleKeys) {
                editor.putBoolean(key, true);
            }
            editor.apply();
            render();
        });
        render();
    }

    private void render() {
        int[] titles = {R.string.message_welcome_title, R.string.message_sync_title,
                R.string.message_privacy_title};
        int[] bodies = {R.string.message_welcome_body, R.string.message_sync_body,
                R.string.message_privacy_body};

        llList.removeAllViews();
        LayoutInflater inflater = LayoutInflater.from(this);
        int unread = 0;
        for (int i = 0; i < titles.length; i++) {
            boolean read = prefs.getBoolean(titleKeys[i], false);
            if (!read) {
                unread++;
            }
            View item = inflater.inflate(R.layout.item_message, llList, false);
            TextView tvTitle = item.findViewById(R.id.tv_title);
            TextView tvTime = item.findViewById(R.id.tv_time);
            TextView tvContent = item.findViewById(R.id.tv_content);
            TextView tvState = item.findViewById(R.id.tv_state);
            View dot = item.findViewById(R.id.view_dot);

            tvTitle.setText(titles[i]);
            tvTime.setText(R.string.ui_message_time_now);
            tvContent.setText(bodies[i]);
            dot.setVisibility(read ? View.GONE : View.VISIBLE);
            tvState.setText(read ? R.string.ui_message_state_read : R.string.ui_message_state_unread);
            final int index = i;
            item.setOnClickListener(v -> {
                if (!prefs.getBoolean(titleKeys[index], false)) {
                    prefs.edit().putBoolean(titleKeys[index], true).apply();
                    render();
                }
                new androidx.appcompat.app.AlertDialog.Builder(this)
                        .setTitle(titles[index])
                        .setMessage(bodies[index])
                        .setPositiveButton("知道了", null)
                        .show();
            });
            llList.addView(item);
        }
        if (unread == 0) {
            tvUnread.setText(R.string.ui_message_all_read);
        } else {
            tvUnread.setText(getString(R.string.ui_message_unread, unread));
        }
    }
}
