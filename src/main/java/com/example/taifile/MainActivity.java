package com.example.taifile;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {
    private static final int BG = 0xFF0F172A, CARD = 0xFF1E293B, BLUE = 0xFF3B82F6,
        WHITE = 0xFFF8FAFC, GRAY = 0xFF94A3B8;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private EditText input;
    private TextView status;
    private ProgressBar bar;
    private LinearLayout list;
    private String shown = null;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(24), dp(20), dp(24));

        TextView title = text("⚡ Tải File", 28, WHITE);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);
        root.addView(text("Tải nhanh, đa luồng", 14, GRAY));

        input = new EditText(this);
        input.setHint("Dán link tải vào đây");
        input.setSingleLine(true);
        input.setTextColor(WHITE);
        input.setHintTextColor(GRAY);
        input.setBackground(round(CARD));
        input.setPadding(dp(16), dp(16), dp(16), dp(16));
        String shared = getIntent().getStringExtra(Intent.EXTRA_TEXT);
        if (shared != null) input.setText(shared);
        add(root, input, 20);

        add(root, button("Tải / Tải tiếp", BLUE, v -> {
            String url = input.getText().toString().trim();
            if (!url.startsWith("http")) {
                Toast.makeText(this, "Link phải bắt đầu bằng http", Toast.LENGTH_SHORT).show();
                return;
            }
            startForegroundService(new Intent(this, DownloadService.class).putExtra("url", url));
        }), 12);
        add(root, button("Tạm dừng", CARD, v -> DownloadService.paused = true), 8);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(round(CARD));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        bar.setProgressTintList(android.content.res.ColorStateList.valueOf(BLUE));
        card.addView(bar);
        status = text("", 14, WHITE);
        card.addView(status);
        add(root, card, 20);

        add(root, text("Đã tải", 18, WHITE), 24);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFitsSystemWindows(true);
        scroll.addView(root);
        getWindow().getDecorView().setBackgroundColor(BG);
        setContentView(scroll);

        if (Build.VERSION.SDK_INT >= 33)
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable round(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(16));
        return d;
    }

    private TextView text(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private Button button(String s, int color, View.OnClickListener click) {
        Button btn = new Button(this);
        btn.setText(s);
        btn.setAllCaps(false);
        btn.setTextSize(16);
        btn.setTextColor(WHITE);
        btn.setBackground(round(color));
        btn.setStateListAnimator(null);
        btn.setPadding(dp(16), dp(14), dp(16), dp(14));
        btn.setOnClickListener(click);
        return btn;
    }

    private void add(LinearLayout parent, View child, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.topMargin = dp(top);
        parent.addView(child, p);
    }

    private final Runnable tick = new Runnable() {
        public void run() {
            String s = DownloadService.status;
            status.setText(s.isEmpty() ? "Sẵn sàng" : s);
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
            add(list, button("📄 " + p[0], CARD, v -> {
                Uri uri = Uri.parse(p[1]);
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, getContentResolver().getType(uri))
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                } catch (Exception e) {
                    Toast.makeText(this, "Không mở được, xem trong thư mục Download", Toast.LENGTH_LONG).show();
                }
            }), 8);
        }
        if (list.getChildCount() == 0) add(list, text("Chưa có file nào", 14, GRAY), 8);
    }

    @Override protected void onResume() { super.onResume(); handler.post(tick); }
    @Override protected void onPause() { super.onPause(); handler.removeCallbacks(tick); }
}
