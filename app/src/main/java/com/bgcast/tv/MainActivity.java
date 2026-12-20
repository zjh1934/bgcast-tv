package com.bgcast.tv;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 电视端界面：待机时显示 IP 和配对码；投屏时全屏播放，并用传统遥控器操作被投的应用：
 * 刷剧模式（上下左右 = 滑动）/ 鼠标模式（方向键移动指针，确定点击）/ 方向键直通；菜单键一键切换横竖屏。
 */
public class MainActivity extends Activity
        implements ReceiverCore.Sink, SurfaceHolder.Callback, VideoPlayer.Listener {

    private static final int M_SWIPE = 0;
    private static final int M_POINTER = 1;
    private static final int M_DPAD = 2;
    private static final String[] MODE_NAME = {"刷剧模式", "鼠标模式", "方向键直通"};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private ReceiverCore core;
    private VideoPlayer player;
    private SharedPreferences sp;

    private FrameLayout root;
    private SurfaceView sv;
    private LinearLayout idle;
    private TextView tvIp;
    private TextView tvPin;
    private TextView tvName;
    private TextView osd;
    private TextView pauseView;
    private CursorView cursor;

    private volatile boolean casting;
    private volatile boolean paused;
    private boolean launchedByCast;
    private int vw;
    private int vh;

    private int mode;
    private float curU = 0.5f;
    private float curV = 0.5f;
    private boolean okLongFired;
    private long lastGestureAt;

    private final Runnable hideOsd = new Runnable() {
        @Override
        public void run() {
            osd.setVisibility(View.GONE);
        }
    };

    private final Runnable refreshIdle = new Runnable() {
        @Override
        public void run() {
            updateIdle();
            ui.postDelayed(this, 4000);
        }
    };

    /** 长按确定键 → 切换操作模式。 */
    private final Runnable okLong = new Runnable() {
        @Override
        public void run() {
            okLongFired = true;
            cycleMode();
        }
    };

    private final Runnable layoutCursor = new Runnable() {
        @Override
        public void run() {
            updateCursor();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        sp = getSharedPreferences("bgcast_tv", MODE_PRIVATE);
        mode = sp.getInt("mode", M_SWIPE);
        if (mode < 0 || mode > 2) {
            mode = M_SWIPE;
        }
        buildUi();
        core = ReceiverCore.get(this);
        core.start();
        player = new VideoPlayer(this);
        launchedByCast = getIntent() != null && getIntent().getBooleanExtra("cast", false);
        Intent si = new Intent(this, ReceiverService.class);
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(si);
            } else {
                startService(si);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (intent != null && intent.getBooleanExtra("cast", false)) {
            launchedByCast = true;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        updateIdle();
        ui.removeCallbacks(refreshIdle);
        ui.postDelayed(refreshIdle, 4000);
        player.start();
        if (sv.getHolder().getSurface() != null && sv.getHolder().getSurface().isValid()) {
            player.setSurface(sv.getHolder().getSurface());
        }
        core.setSink(this);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(refreshIdle);
        ui.removeCallbacks(okLong);
        core.setSink(null);
        player.stop();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUi();
        }
    }

    // ---------------------------------------------------------------- UI

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        sv = new SurfaceView(this);
        sv.getHolder().addCallback(this);
        root.addView(sv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        idle = new LinearLayout(this);
        idle.setOrientation(LinearLayout.VERTICAL);
        idle.setGravity(Gravity.CENTER);
        idle.setBackgroundColor(0xFF0B1030);
        idle.addView(text("后台投屏", 54, Color.WHITE, true));
        idle.addView(text("电视端已就绪，请在手机 App 里选择本电视", 24, 0xFFB8C2FF, false));
        tvIp = text("", 30, Color.WHITE, false);
        idle.addView(tvIp);
        tvPin = text("", 64, 0xFF7CF5C4, true);
        idle.addView(tvPin);
        tvName = text("", 22, 0xFF8892C8, false);
        idle.addView(tvName);
        root.addView(idle, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        cursor = new CursorView(this);
        root.addView(cursor, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        pauseView = text("投屏已暂停\n手机回到所选应用后自动继续", 34, Color.WHITE, true);
        pauseView.setBackgroundColor(0xE6000000);
        pauseView.setVisibility(View.GONE);
        root.addView(pauseView, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        osd = text("", 24, Color.WHITE, false);
        osd.setGravity(Gravity.START);
        osd.setPadding(32, 18, 32, 18);
        GradientDrawable g = new GradientDrawable();
        g.setColor(0xB3000000);
        g.setCornerRadius(16);
        osd.setBackground(g);
        osd.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        lp.setMargins(48, 0, 48, 48);
        root.addView(osd, lp);

        root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                fit();
            }
        });
        setContentView(root);
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setGravity(Gravity.CENTER);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        t.setPadding(0, 12, 0, 12);
        return t;
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    private void updateIdle() {
        String ip = NetUtil.localIp();
        tvIp.setText(ip != null ? "本机地址  " + ip : "未连接到局域网，请检查电视网络");
        tvPin.setText("配对码  " + core.getPin());
        tvName.setText("设备名：" + core.getDeviceName());
    }

    private void showOsd(String s, long ms) {
        osd.setText(s);
        osd.setVisibility(View.VISIBLE);
        ui.removeCallbacks(hideOsd);
        ui.postDelayed(hideOsd, ms);
    }

    /** 按视频宽高比把 SurfaceView 放到屏幕中间（黑边由背景填充）。 */
    private void fit() {
        int cw = root.getWidth();
        int ch = root.getHeight();
        if (cw <= 0 || ch <= 0 || vw <= 0 || vh <= 0) {
            return;
        }
        float s = Math.min((float) cw / vw, (float) ch / vh);
        int w = Math.round(vw * s);
        int h = Math.round(vh * s);
        ViewGroup.LayoutParams cur = sv.getLayoutParams();
        if (cur != null && cur.width == w && cur.height == h) {
            return;
        }
        sv.setLayoutParams(new FrameLayout.LayoutParams(w, h, Gravity.CENTER));
        root.post(layoutCursor); // 视频区域变了，指针要跟着换算位置
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    // ------------------------------------------------------- 遥控器操作

    private static boolean isSystemKey(int code) {
        switch (code) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
            case KeyEvent.KEYCODE_VOLUME_MUTE:
            case KeyEvent.KEYCODE_HOME:
            case KeyEvent.KEYCODE_POWER:
            case KeyEvent.KEYCODE_TV_POWER:
            case KeyEvent.KEYCODE_TV_INPUT:
            case KeyEvent.KEYCODE_SETTINGS:
            case KeyEvent.KEYCODE_APP_SWITCH:
                return true;
            default:
                return false;
        }
    }

    private static boolean isOkKey(int c) {
        return c == KeyEvent.KEYCODE_DPAD_CENTER || c == KeyEvent.KEYCODE_ENTER
                || c == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private static boolean isDirKey(int c) {
        return c == KeyEvent.KEYCODE_DPAD_UP || c == KeyEvent.KEYCODE_DPAD_DOWN
                || c == KeyEvent.KEYCODE_DPAD_LEFT || c == KeyEvent.KEYCODE_DPAD_RIGHT;
    }

    /** 一键切换横/竖屏：菜单键；菜单键被电视系统占用时，也可用 信息键 / 红键 / * 键。 */
    private static boolean isRotateKey(int c) {
        return c == KeyEvent.KEYCODE_MENU || c == KeyEvent.KEYCODE_INFO || c == KeyEvent.KEYCODE_PROG_RED
                || c == KeyEvent.KEYCODE_STAR;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (!casting) {
            return super.dispatchKeyEvent(e);
        }
        final int code = e.getKeyCode();
        final int action = e.getAction();
        if (isSystemKey(code)) {
            return super.dispatchKeyEvent(e);
        }

        if (code == KeyEvent.KEYCODE_BACK) {
            // 返回键：按一下 = 在手机那边"返回"；长按约 1 秒 = 结束投屏
            if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 12) {
                core.disconnectCurrent();
                return true;
            }
            if (e.getRepeatCount() == 0 && (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP)) {
                core.sendKey(action == KeyEvent.ACTION_DOWN ? 0 : 1, code, 0);
            }
            return true;
        }

        if (isRotateKey(code)) {
            if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0 && !paused) {
                core.sendRotate();
                showOsd("正在切换横 / 竖屏…", 1800);
            }
            return true;
        }

        if (isOkKey(code)) {
            handleOk(action, e.getRepeatCount());
            return true;
        }

        if (isDirKey(code)) {
            handleDirection(code, action, e.getRepeatCount());
            return true;
        }

        // 其他键（媒体键、数字键、频道键…）
        if (mode == M_POINTER || mode == M_SWIPE) {
            if (code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_PAGE_UP) {
                if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                    gesture(Proto.G_SWIPE_UP, mode == M_POINTER ? curU : 0.5f, 0.5f);
                }
                return true;
            }
            if (code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_PAGE_DOWN) {
                if (action == KeyEvent.ACTION_DOWN && e.getRepeatCount() == 0) {
                    gesture(Proto.G_SWIPE_DOWN, mode == M_POINTER ? curU : 0.5f, 0.5f);
                }
                return true;
            }
        }
        if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) {
            core.sendKey(action == KeyEvent.ACTION_DOWN ? 0 : 1, code, e.getRepeatCount());
        }
        return true;
    }

    private void gesture(int kind, float u, float v) {
        if (!paused) {
            core.sendGesture(kind, u, v);
        }
    }

    /** 确定键：短按 = 点击/暂停；长按 = 切换操作模式。 */
    private void handleOk(int action, int repeat) {
        if (action == KeyEvent.ACTION_DOWN) {
            if (repeat == 0) {
                okLongFired = false;
                ui.removeCallbacks(okLong);
                ui.postDelayed(okLong, 600);
            }
        } else if (action == KeyEvent.ACTION_UP) {
            ui.removeCallbacks(okLong);
            if (!okLongFired) {
                onOkClick();
            }
            okLongFired = false;
        }
    }

    private void onOkClick() {
        if (paused) {
            return;
        }
        if (mode == M_DPAD) {
            core.sendKey(0, KeyEvent.KEYCODE_DPAD_CENTER, 0);
            core.sendKey(1, KeyEvent.KEYCODE_DPAD_CENTER, 0);
        } else if (mode == M_POINTER) {
            core.sendGesture(Proto.G_TAP, curU, curV);
            cursor.pulse();
        } else {
            core.sendGesture(Proto.G_TAP, 0.5f, 0.5f); // 刷剧模式：点屏幕中央 = 暂停 / 继续
        }
    }

    private void handleDirection(int code, int action, int repeat) {
        if (paused) {
            return;
        }
        if (mode == M_DPAD) {
            if (action == KeyEvent.ACTION_DOWN || action == KeyEvent.ACTION_UP) {
                core.sendKey(action == KeyEvent.ACTION_DOWN ? 0 : 1, code, repeat);
            }
            return;
        }
        if (action != KeyEvent.ACTION_DOWN) {
            return;
        }
        if (mode == M_POINTER) {
            moveCursor(code, repeat);
            return;
        }
        // 刷剧模式：方向键 = 滑动。按住不放时每 0.45 秒滑一次。
        long now = SystemClock.uptimeMillis();
        if ((repeat > 0 && now - lastGestureAt < 450) || (repeat == 0 && now - lastGestureAt < 150)) {
            return;
        }
        lastGestureAt = now;
        int kind;
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            kind = Proto.G_SWIPE_UP;
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            kind = Proto.G_SWIPE_DOWN;
        } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            kind = Proto.G_SWIPE_LEFT;
        } else {
            kind = Proto.G_SWIPE_RIGHT;
        }
        core.sendGesture(kind, 0.5f, 0.5f);
    }

    private void moveCursor(int code, int repeat) {
        int w = sv.getWidth();
        int h = sv.getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float step = dp(9) + Math.min(repeat, 24) * dp(2.2f); // 按住越久越快
        float du = step / w;
        float dv = step / h;
        if (code == KeyEvent.KEYCODE_DPAD_UP) {
            curV -= dv;
        } else if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
            curV += dv;
        } else if (code == KeyEvent.KEYCODE_DPAD_LEFT) {
            curU -= du;
        } else {
            curU += du;
        }
        curU = Math.max(0f, Math.min(1f, curU));
        curV = Math.max(0f, Math.min(1f, curV));
        updateCursor();
    }

    private void updateCursor() {
        int w = sv.getWidth();
        int h = sv.getHeight();
        cursor.moveTo(sv.getLeft() + curU * w, sv.getTop() + curV * h);
        cursor.setShown(casting && !paused && mode == M_POINTER);
    }

    private void cycleMode() {
        mode = (mode + 1) % 3;
        sp.edit().putInt("mode", mode).apply();
        updateCursor();
        showOsd(hint(), 7000);
    }

    private String hint() {
        String tail = "\n菜单键 = 横 / 竖屏　·　长按确定 = 换模式　·　长按返回 = 结束投屏";
        if (mode == M_SWIPE) {
            return MODE_NAME[mode] + "：▲ 上滑(下一集)　▼ 下滑(上一集)　◀▶ 左右滑　确定 = 暂停/继续" + tail;
        }
        if (mode == M_POINTER) {
            return MODE_NAME[mode] + "：方向键移动指针（按住加速），确定 = 点击" + tail;
        }
        return MODE_NAME[mode] + "：方向键和确定直接发给应用" + tail;
    }

    // ------------------------------------------------------ Surface

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        player.setSurface(holder.getSurface());
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        player.setSurface(null);
    }

    @Override
    public void onNeedKeyframe() {
        core.requestKeyframe();
    }

    @Override
    public void onError(final String msg) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                showOsd(msg, 8000);
            }
        });
    }

    // ------------------------------------------------- ReceiverCore.Sink

    @Override
    public void onConnected(final String phoneName) {
        casting = true;
        ui.post(new Runnable() {
            @Override
            public void run() {
                idle.setVisibility(View.GONE);
                showOsd("已连接：" + phoneName + "，正在启动投屏…", 6000);
                updateCursor();
            }
        });
    }

    @Override
    public void onSession(final int w, final int h) {
        player.onSession(w, h);
        ui.post(new Runnable() {
            @Override
            public void run() {
                vw = w;
                vh = h;
                fit();
            }
        });
    }

    @Override
    public void onConfig(byte[] cfg) {
        player.onConfig(cfg);
    }

    @Override
    public void onFrame(boolean key, long pts, byte[] buf, int off, int len) {
        player.onFrame(key, pts, buf, off, len);
    }

    @Override
    public void onTitle(final String title) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                showOsd("正在投屏：" + title + "\n" + hint(), 7000);
            }
        });
    }

    @Override
    public void onPaused(final boolean p) {
        paused = p;
        ui.post(new Runnable() {
            @Override
            public void run() {
                pauseView.setVisibility(p ? View.VISIBLE : View.GONE);
                updateCursor();
            }
        });
    }

    @Override
    public void onStop() {
        casting = false;
        paused = false;
        ui.post(new Runnable() {
            @Override
            public void run() {
                idle.setVisibility(View.VISIBLE);
                pauseView.setVisibility(View.GONE);
                osd.setVisibility(View.GONE);
                updateCursor();
                updateIdle();
                if (launchedByCast) {
                    launchedByCast = false;
                    moveTaskToBack(true); // 投屏结束，自动退回之前的界面
                }
            }
        });
    }
}
