package com.apple.android.music;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.ApplicationExitInfo;
import android.content.Intent;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Launcher gateway and independent history viewer. Never initializes the player or Compose. */
public final class RecoveryActivity extends Activity {
    private long reportTime;
    private String report = "";
    private boolean history;
    private static final int MAX = 260000;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        history = getIntent().getBooleanExtra("history", false);
        showLoading();
        new Thread(() -> {
            readLatest();
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                long acknowledged = getSharedPreferences("nlmusic_crash_report", MODE_PRIVATE).getLong("acknowledged", 0L);
                if (!history && reportTime <= acknowledged) { continueStartup(); return; }
                showReport();
            });
        }, "NLmusic-recovery-read").start();
    }

    private void showLoading() {
        TextView text = new TextView(this);
        text.setGravity(android.view.Gravity.CENTER);
        text.setText("NLmusic");
        setContentView(text);
    }

    private void readLatest() {
        for (String name : new String[]{"last_uncaught_crash.txt", "last_uncaught_crash_minimal.txt", "last_uncaught_crash_passport.txt"}) {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    new AtomicFile(new File(getFilesDir(), name)).openRead(), StandardCharsets.UTF_8))) {
                long time = Long.parseLong(reader.readLine());
                if (time < reportTime) continue;
                StringBuilder body = new StringBuilder();
                char[] chars = new char[4096];
                for (int n; body.length() < MAX && (n = reader.read(chars)) != -1; ) body.append(chars, 0, Math.min(n, MAX-body.length()));
                reportTime = time;
                report = body.toString();
            } catch (Exception ignored) {}
        }
        try {
            ActivityManager am = getSystemService(ActivityManager.class);
            for (ApplicationExitInfo exit : am.getHistoricalProcessExitReasons(getPackageName(), 0, 16)) {
                int reason = exit.getReason();
                if (reason != ApplicationExitInfo.REASON_CRASH && reason != ApplicationExitInfo.REASON_CRASH_NATIVE
                        && reason != ApplicationExitInfo.REASON_ANR && reason != ApplicationExitInfo.REASON_LOW_MEMORY) continue;
                if (exit.getTimestamp() + 120000L < reportTime) continue;
                String os = "\nAndroid exit: " + java.time.Instant.ofEpochMilli(exit.getTimestamp())
                        + "\nreason=" + reason + " status=" + exit.getStatus()
                        + " pid=" + exit.getPid() + " PSS=" + exit.getPss() + " KiB RSS=" + exit.getRss() + " KiB";
                boolean same = report.contains("pid=" + exit.getPid() + ")") || report.contains("PID=" + exit.getPid() + "\n");
                if (same && Math.abs(exit.getTimestamp() - reportTime) <= 120000L) {
                    report += os; reportTime = Math.max(reportTime, exit.getTimestamp());
                } else if (exit.getTimestamp() > reportTime) {
                    report = "NLmusic · Android 系统退出记录\n" + os + "\nJava 堆栈未由系统提供。";
                    reportTime = exit.getTimestamp();
                }
                break;
            }
        } catch (Throwable ignored) {}
        if (report.isEmpty()) report = "尚无闪退记录。闪退日志始终启用。";
    }

    private int dp(int value) { return (int)(value * getResources().getDisplayMetrics().density + .5f); }

    private void showReport() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(24), dp(18), dp(18));
        if (android.os.Build.VERSION.SDK_INT >= 35) {
            layout.setOnApplyWindowInsetsListener((v,insets) -> {
                android.graphics.Insets safe = insets.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.displayCutout());
                v.setPadding(dp(18)+safe.left, dp(12)+safe.top, dp(18)+safe.right, dp(12)+safe.bottom);
                return insets;
            });
        }
        TextView title = new TextView(this);
        title.setText("NLmusic · 闪退报告"); title.setTextSize(23); layout.addView(title);
        TextView info = new TextView(this);
        info.setText("独立安全诊断 · 始终启用 · 仅本机保存");
        layout.addView(info);
        ScrollView scroll = new ScrollView(this);
        TextView text = new TextView(this);
        text.setText(report); text.setTextSize(12); text.setTextIsSelectable(true);
        text.setTypeface(android.graphics.Typeface.MONOSPACE);
        scroll.addView(text);
        layout.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        Button export = new Button(this); export.setText("导出 TXT");
        export.setOnClickListener(v -> {
            Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("text/plain").putExtra(Intent.EXTRA_TITLE, "NLmusic-crash-" + reportTime + ".txt");
            try { startActivityForResult(intent, 901); } catch (Exception e) { Toast.makeText(this, "无法打开文件选择器", Toast.LENGTH_LONG).show(); }
        }); layout.addView(export);
        Button proceed = new Button(this); proceed.setText(history ? "返回" : "继续启动");
        proceed.setOnClickListener(v -> {
            if (history) { finish(); return; }
            proceed.setEnabled(false);
            new Thread(() -> {
                boolean saved = getSharedPreferences("nlmusic_crash_report", MODE_PRIVATE).edit().putLong("acknowledged", reportTime).commit();
                runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (saved) continueStartup();
                    else { proceed.setEnabled(true); Toast.makeText(this, "无法保存确认状态，仍可导出报告", Toast.LENGTH_LONG).show(); }
                });
            }, "NLmusic-recovery-ack").start();
        }); layout.addView(proceed);
        setContentView(layout);
    }

    private void continueStartup() {
        try {
            startActivity(new Intent().setClassName(getPackageName(), getPackageName() + ".MainActivity")
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
            finish();
        } catch (Throwable e) {
            report += "\n主界面启动失败：" + e.getClass().getName();
            showReport();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 901 || result != RESULT_OK || data == null || data.getData() == null) return;
        new Thread(() -> {
            boolean ok = false;
            try (OutputStream out = getContentResolver().openOutputStream(data.getData(), "wt")) {
                if (out != null) { out.write(report.getBytes(StandardCharsets.UTF_8)); ok = true; }
            } catch (Exception ignored) {}
            final boolean success = ok;
            runOnUiThread(() -> Toast.makeText(this, success ? "已导出" : "导出失败", Toast.LENGTH_LONG).show());
        }, "NLmusic-recovery-export").start();
    }
}
