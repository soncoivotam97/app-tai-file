package com.example.taifile;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.*;
import android.widget.*;

public class MainActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText input;
    private TextView status;
    private ProgressBar bar;
    private LinearLayout list;
    private String shown = "";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(40, 40, 40, 40);

        input = new EditText(this);
        input.setHint("Dán link tải vào đây");
        input.setSingleLine(true);
        String shared = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        if (shared != null) input.setText(shared);
        root.addView(input);

        Button start = new Button(this);
        start.setText("Tải / Tải tiếp");
        start.setOnClickListener(v -> {
            String url = input.getText().toString().trim();
            if (!url.startsWith("http")) {
                Toast.makeText(this, "Link phải bắt đầu bằng http", Toast.LENGTH_SHORT).show();
                return;
            }
            startForegroundService(new Intent(this, DownloadService.class).putExtra("url", url));
        });
        root.addView(start);

        Button pause = new Button(this);
        pause.setText("Tạm dừng");
        pause.setOnClickListener(v -> DownloadService.paused = true);
        root.addView(pause);

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar);
        status = new TextView(this);
        root.addView(status);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        ScrollView scroll = new ScrollView(this);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            status.setText(DownloadService.status);
            bar.setProgress(DownloadService.percent);
            refreshList();
            handler.postDelayed(this, 500);
        }
    };

    private void refreshList() {
        String history = getSharedPreferences("app", MODE_PRIVATE).getString("history", "");
        if (history.equals(shown)) return;
        shown = history;
        list.removeAllViews();
        for (String line : history.split("\n")) {
            String[] p = line.split("\t");
            if (p.length < 2) continue;
            Button item = new Button(this);
            item.setText(p[0]);
            item.setAllCaps(false);
            item.setOnClickListener(v -> {
                Uri uri = Uri.parse(p[1]);
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, getContentResolver().getType(uri))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception e) {
                    Toast.makeText(this, "Không mở được, xem trong thư mục Download", Toast.LENGTH_LONG).show();
                }
            });
            list.addView(item);
        }
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }
}
