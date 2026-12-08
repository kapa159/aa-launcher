package dev.allofus.fusioncore;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;

/**
 * 悬浮日志：在游戏上面挂一个可拖动的小窗，实时显示 BepInEx 日志尾部。
 * 需要「显示在其他应用上层」权限。
 *
 * 生命周期刻意不跟随 Activity（启动游戏时主界面会 finish），
 * 用静态引用一直挂着，直到手动关闭或进程结束。
 */
public final class LogOverlay {

    private static View root;
    private static LinearLayout box;
    private static TextView title;
    private static TextView close;
    private static TextView minBtn;
    private static TextView chip;
    private static TextView body;
    private static boolean minimized;
    private static WindowManager wm;
    private static WindowManager.LayoutParams lp;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static File logFile;
    private static Runnable ticker;

    private LogOverlay() {
    }

    static boolean canDraw(Context c) {
        try {
            return Settings.canDrawOverlays(c);
        } catch (Throwable t) {
            return false;
        }
    }

    static boolean isShowing() {
        return root != null;
    }

    static void toggle(Activity a, File log) {
        if (root != null) {
            hide();
            return;
        }
        show(a, log);
    }

    static void show(Activity a, File log) {
        if (root != null) return;
        if (!canDraw(a)) return;
        logFile = log;

        Context app = a.getApplicationContext();
        wm = (WindowManager) app.getSystemService(Context.WINDOW_SERVICE);

        box = new LinearLayout(app);
        box.setOrientation(LinearLayout.VERTICAL);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(214, 10, 18, 30));
        bg.setCornerRadius(22f);
        box.setBackground(bg);
        box.setPadding(24, 16, 24, 20);

        // 顶部条：标题 + 关闭
        LinearLayout bar = new LinearLayout(app);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        title = new TextView(app);
        title.setText("日志");
        title.setTextColor(Color.parseColor("#9CC7F5"));
        title.setTextSize(11f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bar.addView(title, tlp);

        close = new TextView(app);
        close.setText("×");
        close.setTextColor(Color.parseColor("#FF9A9A"));
        close.setTextSize(17f);
        close.setPadding(20, 0, 8, 6);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hide();
            }
        });
        minBtn = new TextView(app);
        minBtn.setText("—");
        minBtn.setTextColor(Color.parseColor("#9CC7F5"));
        minBtn.setTextSize(13f);
        minBtn.setPadding(20, 0, 16, 6);
        minBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setMinimized(true);
            }
        });
        bar.addView(minBtn);

        bar.addView(close);
        box.addView(bar);

        body = new TextView(app);
        body.setTextColor(Color.parseColor("#C7D6E8"));
        body.setTextSize(9f);
        body.setMaxLines(9);
        body.setTypeface(android.graphics.Typeface.MONOSPACE);
        body.setLineSpacing(0f, 1.08f);
        body.setText("读取中…");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = 8;
        box.addView(body, blp);

        lp = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                android.graphics.PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.x = 24;
        lp.y = 240;

        // 收起后的小标签：点它展开
        chip = new TextView(app);
        chip.setText("日志 ▸");
        chip.setTextColor(Color.parseColor("#9CC7F5"));
        chip.setTextSize(11f);
        chip.setPadding(20, 10, 22, 10);
        chip.setVisibility(View.GONE);
        chip.setOnTouchListener(dragOrTap(true));
        box.addView(chip);

        // 拖动（只认标题栏/小标签，正文区域不拦触摸）；单点 = 收起/展开
        bar.setOnTouchListener(dragOrTap(true));

        try {
            wm.addView(box, lp);
            root = box;
            startTicker();
        } catch (Throwable t) {
            root = null;
        }
    }

    /** 拖动 + 单点（拖动过的不算点，避免拖完又收起）。 */
    private static View.OnTouchListener dragOrTap(final boolean tapToggles) {
        return new View.OnTouchListener() {
            private int startX, startY;
            private float downX, downY;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int action = e.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    startX = lp.x;
                    startY = lp.y;
                    downX = e.getRawX();
                    downY = e.getRawY();
                    moved = false;
                    return true;
                }
                if (action == MotionEvent.ACTION_MOVE) {
                    int dx = (int) (e.getRawX() - downX);
                    int dy = (int) (e.getRawY() - downY);
                    if (Math.abs(dx) > 6 || Math.abs(dy) > 6) moved = true;
                    lp.x = startX + dx;
                    lp.y = startY + dy;
                    try {
                        wm.updateViewLayout(root, lp);
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                if (action == MotionEvent.ACTION_UP && !moved && tapToggles) {
                    setMinimized(!minimized);
                }
                return moved;
            }
        };
    }

    /** 最小化成一条小标签（只留标题栏），点它展开。 */
    private static void setMinimized(boolean m) {
        minimized = m;
        if (box == null) return;
        body.setVisibility(m ? View.GONE : View.VISIBLE);
        if (chip != null) chip.setVisibility(m ? View.VISIBLE : View.GONE);
        View barView = title == null ? null : (View) title.getParent();
        if (barView != null) barView.setVisibility(m ? View.GONE : View.VISIBLE);
        close.setVisibility(m ? View.GONE : View.VISIBLE);
        minBtn.setVisibility(m ? View.GONE : View.VISIBLE);
        title.setText("日志");
        box.setPadding(m ? 18 : 24, m ? 8 : 16, m ? 14 : 24, m ? 8 : 20);
        if (m && lp != null && lp.y < 0) lp.y = 0;   // 拖到屏幕下沿外时，缩起来也要能看见
        if (wm != null && root != null) {
            try {
                wm.updateViewLayout(root, lp);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void startTicker() {
        stopTicker();
        ticker = new Runnable() {
            @Override
            public void run() {
                if (root == null) return;
                if (!minimized) {
                    try {
                        body.setText(tail(logFile, 9));
                    } catch (Throwable ignored) {
                    }
                }
                ui.postDelayed(this, 900);
            }
        };
        ui.post(ticker);
    }

    private static void stopTicker() {
        if (ticker != null) {
            ui.removeCallbacks(ticker);
            ticker = null;
        }
    }

    private static String tail(File f, int lines) {
        if (f == null || !f.isFile()) return "(还没有日志)";
        try {
            String all = Fs.readAllText(f);
            String[] arr = all.split("\n", -1);
            int from = Math.max(0, arr.length - lines);
            StringBuilder sb = new StringBuilder();
            for (int i = from; i < arr.length; i++) {
                sb.append(arr[i]);
                if (i < arr.length - 1) sb.append("\n");
            }
            return sb.toString();
        } catch (Throwable t) {
            return "(读取失败)";
        }
    }

    static void hide() {
        stopTicker();
        minimized = false;
        box = null;
        title = null;
        close = null;
        minBtn = null;
        if (root != null && wm != null) {
            try {
                wm.removeView(root);
            } catch (Throwable ignored) {
            }
        }
        root = null;
    }
}
