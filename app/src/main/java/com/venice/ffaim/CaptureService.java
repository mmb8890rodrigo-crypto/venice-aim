package com.venice.ffaim;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.SeekBar;
import android.widget.TextView;

import java.nio.ByteBuffer;
import java.util.Arrays;

public class CaptureService extends Service {

    private static final String CH_ID = "venice_aim";
    private static final String PREFS = "venice_aim_cfg";

    static volatile boolean RUNNING = false;
    static volatile boolean AIM = true;
    static volatile boolean FIRE = true;
    static volatile boolean FIXED = true;
    static volatile boolean TRIG = true;
    static volatile boolean RUN = true;
    static volatile boolean FORCE = true;
    static volatile boolean HEAD100 = true;
    static volatile long forcedAt = 0L;

    static volatile int FOV = 45, POW = 120, OFFY = 30, THR = 10;
    static volatile int VEL = 360;
    static volatile int JX = 15, JY = 82, RAD = 9;
    static volatile int FX = 88, FY = 82;
    static volatile int RX = 88, RY = 68;
    static volatile String DIR = null;

    private MediaProjection proj;
    private ImageReader reader;
    private VirtualDisplay vd;
    private WindowManager wm;
    private View panel;
    private WindowManager.LayoutParams wp;
    private View full;
    private Button mini;
    private TextView dbg, fps;
    private HandlerThread worker;
    private Handler handler;
    private SharedPreferences prefs;

    private int sw, sh, cw, ch, gw, maxPix, dpi;
    private volatile boolean run = true;
    private long lastFire = 0, lastDbg = 0, lockUntil = 0;
    private int shots = 0;
    private double tx = 0, ty = 0;
    private float base = -1;

    private byte[] buf;
    private int[] cells, sumX, sumY, xs, ys, keys;
    private int frames = 0;
    private long fpsAt = 0;

    private final AutoAim autoAim = new AutoAim();

    // Callback de la proyección (clase abstracta, no interfaz)
    private final MediaProjection.Callback projCb = new MediaProjection.Callback() {
        @Override
        public void onStop() {
            run = false;
        }

        @Override
        public void onCapturedContentResize(int width, int height) {
            if (handler != null) handler.post(() -> resize(width, height));
        }
    };

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        load();
    }

    @Override
    public int onStartCommand(Intent it, int f, int s) {
        if (it == null || it.getParcelableExtra("data") == null) {
            stopSelf();
            return START_NOT_STICKY;
        }

        int code = it.getIntExtra("code", 0);
        Intent data = it.getParcelableExtra("data");

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        nm.createNotificationChannel(new NotificationChannel(CH_ID, "Venice Aim",
                NotificationManager.IMPORTANCE_LOW));

        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);

        Notification n = new Notification.Builder(this, CH_ID)
                .setContentTitle("Venice Aim")
                .setContentText("activo")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .setContentIntent(pi)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 29)
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        else
            startForeground(1, n);

        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        sw = dm.widthPixels;
        sh = dm.heightPixels;
        dpi = dm.densityDpi;
        cw = sw / 2;
        ch = sh / 2;
        gw = cw / 12 + 2;

        int maxFw = cw * 70 / 100;
        maxPix = (maxFw / 2 + 2) * (maxFw / 2 + 2);
        buf = new byte[cw * ch * 4 + 4096];
        cells = new int[(cw / 12 + 2) * (ch / 12 + 2)];
        sumX = new int[cells.length];
        sumY = new int[cells.length];
        xs = new int[maxPix];
        ys = new int[maxPix];
        keys = new int[maxPix];

        autoAim.attach(new AutoAim.Transformable(sw / 2f, sh / 2f));
        autoAim.rotationSpeed = VEL;

        worker = new HandlerThread("aim");
        worker.start();
        handler = new Handler(worker.getLooper());

        MediaProjectionManager m =
                (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        proj = m.getMediaProjection(code, data);
        proj.registerCallback(projCb, handler);

        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 3);
        vd = proj.createVirtualDisplay("aim", cw, ch, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, handler);
        reader.setOnImageAvailableListener(this::onFrame, handler);

        buildPanel();
        RUNNING = true;
        return START_NOT_STICKY;
    }

    private void resize(int w, int h) {
        int nw = Math.max(2, w / 2);
        int nh = Math.max(2, h / 2);
        if (nw == cw && nh == ch) return;

        sw = Math.max(2, w);
        sh = Math.max(2, h);
        cw = nw;
        ch = nh;
        gw = cw / 12 + 2;

        int maxFw = cw * 70 / 100;
        maxPix = (maxFw / 2 + 2) * (maxFw / 2 + 2);
        buf = new byte[cw * ch * 4 + 4096];
        cells = new int[(cw / 12 + 2) * (ch / 12 + 2)];
        sumX = new int[cells.length];
        sumY = new int[cells.length];
        xs = new int[maxPix];
        ys = new int[maxPix];
        keys = new int[maxPix];

        autoAim.attach(new AutoAim.Transformable(sw / 2f, sh / 2f));

        try {
            if (reader != null) {
                reader.setOnImageAvailableListener(null, null);
                reader.close();
            }
            reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 3);
            reader.setOnImageAvailableListener(this::onFrame, handler);
            if (vd != null) {
                vd.resize(w, h, dpi);
                vd.setSurface(reader.getSurface());
            }
        } catch (Exception ignored) {}
    }

    // ---------------- panel ----------------

    private void buildPanel() {
        panel = LayoutInflater.from(this).inflate(R.layout.panel, null);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = 10;
        p.y = 70;
        wp = p;
        wm.addView(panel, p);

        dbg = panel.findViewById(R.id.dbg);
        fps = panel.findViewById(R.id.fps);
        full = panel.findViewById(R.id.full);
        mini = panel.findViewById(R.id.mini);

        panel.findViewById(R.id.hide).setOnClickListener(v -> {
            full.setVisibility(View.GONE);
            mini.setVisibility(View.VISIBLE);
        });

        drag(panel.findViewById(R.id.head), panel);
        drag(mini, panel);
        mini.setOnClickListener(v -> {
            mini.setVisibility(View.GONE);
            full.setVisibility(View.VISIBLE);
        });

        CheckBox ch = panel.findViewById(R.id.cHead);
        ch.setChecked(HEAD100);
        ch.setOnCheckedChangeListener((b, c) -> { HEAD100 = c; save(); });

        Button tog = panel.findViewById(R.id.tog);
        paint(tog);
        tog.setOnClickListener(v -> {
            AIM = !AIM;
            base = -1;
            lockUntil = 0;
            autoAim.reset();
            paint(tog);
            save();
        });

        panel.findViewById(R.id.test).setOnClickListener(v -> {
            FORCE = true;
            forcedAt = System.currentTimeMillis();
        });

        slider(R.id.sFov, R.id.lFov, FOV - 15, 55, 15,
                v -> FOV = v, v -> "FOV " + v);

        slider(R.id.sPow, R.id.lPow, POW - 30, 270, 30,
                v -> POW = v, v -> "POTENCIA " + String.format("%.2f", v / 100f));

        slider(R.id.sOff, R.id.lOff, OFFY, 80, 0,
                v -> OFFY = v, v -> "CABEZA " + v);

        slider(R.id.sVel, R.id.lVel, VEL - 60, 900, 60,
                v -> { VEL = v; autoAim.rotationSpeed = v; },
                v -> "GIRO " + v + "/s");

        slider(R.id.sThr, R.id.lThr, THR - 3, 40, 3,
                v -> THR = v, v -> "UMBRAL " + v);

        CheckBox ct = panel.findViewById(R.id.cTrig);
        ct.setChecked(TRIG);
        ct.setOnCheckedChangeListener((b, c) -> {
            TRIG = c;
            base = -1;
            save();
        });

        slider(R.id.sFx, R.id.lFx, FX, 99, 2,
                v -> { FX = v; base = -1; }, v -> "BOTON X " + v);

        slider(R.id.sFy, R.id.lFy, FY, 99, 2,
                v -> { FY = v; base = -1; }, v -> "BOTON Y " + v);

        CheckBox cf = panel.findViewById(R.id.cFire);
        cf.setChecked(FIRE);
        cf.setOnCheckedChangeListener((b, c) -> { FIRE = c; save(); });

        CheckBox cr = panel.findViewById(R.id.cRun);
        cr.setChecked(RUN);
        cr.setOnCheckedChangeListener((b, c) -> { RUN = c; save(); });

        slider(R.id.sRx, R.id.lRx, RX, 99, 2, v -> RX = v, v -> "CORRER X " + v);
        slider(R.id.sRy, R.id.lRy, RY, 99, 2, v -> RY = v, v -> "CORRER Y " + v);

        CheckBox fx2 = panel.findViewById(R.id.cFixed);
        fx2.setChecked(FIXED);
        fx2.setOnCheckedChangeListener((b, c) -> {
            FIXED = c;
            if (!c) DIR = null;
            save();
        });

        move(panel.findViewById(R.id.mLeft), "left");
        move(panel.findViewById(R.id.mUp), "up");
        move(panel.findViewById(R.id.mDown), "down");
        move(panel.findViewById(R.id.mRight), "right");

        slider(R.id.sJx, R.id.lJx, JX - 2, 45, 2, v -> JX = v, v -> "JOY X " + v);
        slider(R.id.sJy, R.id.lJy, JY - 10, 95, 10, v -> JY = v, v -> "JOY Y " + v);
        slider(R.id.sRad, R.id.lRad, RAD - 5, 16, 5, v -> RAD = v, v -> "RECORRIDO " + v);

        panel.findViewById(R.id.close).setOnClickListener(v -> stopSelf());
    }

    private void paint(Button tog) {
        tog.setText(AIM ? "AIM: ON" : "AIM: OFF");
        tog.setBackgroundColor(AIM ? 0xFFFF2D3A : 0xFF1C1C22);
    }

    private interface IntSink { void set(int v); }

    private interface IntText { String make(int v); }

    private void slider(int seekId, int labelId, int progress, int max, int min,
                        IntSink sink, IntText text) {
        TextView label = panel.findViewById(labelId);
        SeekBar bar = panel.findViewById(seekId);
        bar.setMax(max);
        bar.setProgress(Math.max(0, Math.min(max, progress)));
        label.setText(text.make(progress + min));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                int real = v + min;
                sink.set(real);
                label.setText(text.make(real));
                if (u) save();
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) { save(); }
        });
    }

    private void drag(View handle, View target) {
        handle.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int sx, sy;
            boolean moved;

            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        sx = wp.x;
                        sy = wp.y;
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nx = sx + (int) (e.getRawX() - downX);
                        int ny = sy + (int) (e.getRawY() - downY);
                        if (Math.abs(nx - sx) > 8 || Math.abs(ny - sy) > 8) moved = true;
                        wp.x = nx;
                        wp.y = ny;
                        try { wm.updateViewLayout(target, wp); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) v.performClick();
                        return true;
                }
                return false;
            }
        });
    }

    private void move(View b, String d) {
        b.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                DIR = d;
            } else if (ev.getAction() == MotionEvent.ACTION_UP
                    || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                if (!FIXED) DIR = null;
            }
            return false;
        });
    }

    private void load() {
        AIM = prefs.getBoolean("aim", AIM);
        FIRE = prefs.getBoolean("fire", FIRE);
        FIXED = prefs.getBoolean("fixed", FIXED);
        TRIG = prefs.getBoolean("trig", TRIG);
        RUN = prefs.getBoolean("run", RUN);
        HEAD100 = prefs.getBoolean("head", HEAD100);
        FOV = prefs.getInt("fov", FOV);
        POW = prefs.getInt("pow", POW);
        OFFY = prefs.getInt("off", OFFY);
        THR = prefs.getInt("thr", THR);
        VEL = prefs.getInt("vel", VEL);
        JX = prefs.getInt("jx", JX);
        JY = prefs.getInt("jy", JY);
        RAD = prefs.getInt("rad", RAD);
        FX = prefs.getInt("fx", FX);
        FY = prefs.getInt("fy", FY);
        RX = prefs.getInt("rx", RX);
        RY = prefs.getInt("ry", RY);
    }

    private void save() {
        prefs.edit()
                .putBoolean("aim", AIM)
                .putBoolean("fire", FIRE)
                .putBoolean("fixed", FIXED)
                .putBoolean("trig", TRIG)
                .putBoolean("run", RUN)
                .putBoolean("head", HEAD100)
                .putInt("fov", FOV).putInt("pow", POW).putInt("off", OFFY)
                .putInt("thr", THR).putInt("vel", VEL)
                .putInt("jx", JX).putInt("jy", JY).putInt("rad", RAD)
                .putInt("fx", FX).putInt("fy", FY).putInt("rx", RX).putInt("ry", RY)
                .apply();
    }

    // ---------------- captura ----------------

    private float[] joy(String d) {
        float cx = sw * JX / 100f;
        float cy = sh * JY / 100f;
        float r = Math.max(30f, sh * RAD / 100f);
        float dx = d.equals("left") ? -1 : d.equals("right") ? 1 : 0;
        float dy = d.equals("up") ? -1 : d.equals("down") ? 1 : 0;
        return new float[]{cx, cy, cx + dx * r, cy + dy * r};
    }

    private float btnLum(byte[] b, int rs) {
        int cx = (int) (cw * FX / 100f);
        int cy = (int) (ch * FY / 100f);
        int r = Math.max(14, (int) (cw * 0.07f));
        int sum = 0, n = 0;
        for (int y = cy - r; y <= cy + r; y += 2) {
            if (y < 0 || y >= ch) continue;
            int row = y * rs;
            for (int x = cx - r; x <= cx + r; x += 2) {
                if (x < 0 || x >= cw) continue;
                int o = row + x * 4;
                sum += (b[o] & 0xFF) + (b[o + 1] & 0xFF) + (b[o + 2] & 0xFF);
                n++;
            }
        }
        return n == 0 ? -1 : sum / (float) (n * 3);
    }

    private void pump() {
        if (DIR == null && !RUN) return;
        TouchService t = TouchService.get();
        if (t == null) return;
        android.accessibilityservice.GestureDescription.Builder gb =
                new android.accessibilityservice.GestureDescription.Builder();
        if (RUN) {
            float rx = sw * RX / 100f;
            float ry = sh * RY / 100f;
            gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                    TouchService.line(rx, ry, rx + 1, ry), 0, 220));
        }
        if (DIR != null) {
            float[] p = joy(DIR);
            gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                    TouchService.line(p[0], p[1], p[2], p[3]), 0, 130));
        }
        t.send(gb);
    }

    private void onFrame(ImageReader r) {
        if (!run) return;
        Image img = null;
        try {
            img = r.acquireLatestImage();
        } catch (Exception ignored) {}
        if (img == null) { pump(); return; }

        try {
            if (TouchService.get() == null) return;

            ByteBuffer b = img.getPlanes()[0].getBuffer();
            int rs = img.getPlanes()[0].getRowStride();
            int need = rs * ch;
            b.rewind();
            if (need > buf.length) buf = new byte[need + 4096];
            if (b.remaining() < need) return;
            b.get(buf, 0, need);

            frames++;
            long now = System.currentTimeMillis();
            if (now - fpsAt > 1000) {
                final int f = frames;
                if (fps != null) fps.post(() -> fps.setText("fps " + f));
                frames = 0;
                fpsAt = now;
            }

            if (!AIM) { pump(); return; }
            if (FORCE && now - forcedAt > 2500) FORCE = false;

            boolean firing = true;
            float lum = btnLum(buf, rs);
            if (lum >= 0) {
                if (base < 0) base = lum;
                if (Math.abs(lum - base) > THR) firing = true;
                else base = base * 0.9f + lum * 0.1f;
            }

            int fw = Math.min(cw * FOV / 100, cw * 70 / 100);
            int x0 = cw / 2 - fw / 2;
            int y0 = ch / 2 - fw / 2;

            Arrays.fill(cells, 0);
            Arrays.fill(sumX, 0);
            Arrays.fill(sumY, 0);
            int found = 0;
            int xsLen = 0;

            for (int y = 0; y < fw; y += 2) {
                int row = (y0 + y) * rs;
                for (int x = 0; x < fw; x += 2) {
                    int o = row + (x0 + x) * 4;
                    int rr = buf[o] & 0xFF;
                    int g = buf[o + 1] & 0xFF;
                    int bl = buf[o + 2] & 0xFF;
                    if (rr > 115 && rr - g > 50 && rr - bl > 50) {
                        int ci = (y / 12) * gw + (x / 12);
                        cells[ci]++;
                        sumX[ci] += x;
                        sumY[ci] += y;
                        found++;
                        if (xsLen < maxPix) {
                            xs[xsLen] = x;
                            ys[xsLen] = y;
                            keys[xsLen] = ci;
                            xsLen++;
                        }
                    }
                }
            }

            boolean hasAim = true;
            boolean foundTarget = false;
            float dx = 0, dy = 0, dxNeed = 0, dyNeed = 0;
            boolean locked = now < lockUntil;

            if (found >= 10) {
                double refx = locked ? tx : cw / 2.0;
                double refy = locked ? ty : ch / 2.0;
                int best = -1;
                double bs = 0;
                for (int i = 0; i < cells.length; i++) {
                    if (cells[i] < 6) continue;
                    double px = sumX[i] / (double) cells[i];
                    double py = sumY[i] / (double) cells[i];
                    double sc = cells[i] / (1.0 + Math.hypot(px - refx, py - refy)
                            * (locked ? 0.25 : 0.06));
                    if (sc > bs) { bs = sc; best = i; }
                }
                if (best >= 0) {
                    int minX = Integer.MAX_VALUE, maxX = -1;
                    int minY = Integer.MAX_VALUE, maxY = -1;
                    for (int k = 0; k < xsLen; k++) {
                        if (keys[k] != best) continue;
                        if (xs[k] < minX) minX = xs[k];
                        if (xs[k] > maxX) maxX = xs[k];
                        if (ys[k] < minY) minY = ys[k];
                        if (ys[k] > maxY) maxY = ys[k];
                    }
                    if (maxX >= 0) {
                        double w = Math.max(4, maxX - minX + 1);
                        double cxp = (minX + maxX) / 2.0;
                        double headY = maxY + w * OFFY / 100.0;
                        tx = cxp;
                        ty = (minY + maxY) / 2.0;
                        lockUntil = now + 700;
                        dxNeed = (float) ((cxp - cw / 2.0) * 2);
                        dyNeed = (float) ((headY - ch / 2.0) * 2);
                        foundTarget = true;

                        autoAim.rotationSpeed = VEL;
                        autoAim.setTarget((float) (cxp * 2), (float) (headY * 2));
                        autoAim.update();

                        double gain = POW / 100.0;
                        if (HEAD100) {
                            if (Math.abs(dyNeed) <= 12) gain *= 0.65;
                        } else if (Math.hypot(dxNeed, dyNeed) < 60) {
                            gain *= 0.7;
                        }
                        double sx = autoAim.dx * gain;
                        double sy = autoAim.dy * gain;
                        if (HEAD100 && Math.abs(dyNeed) > 12) sx = 0;
                        double mag = Math.hypot(sx, sy);
                        double lim = HEAD100 ? 40 : 46;
                        if (mag > lim) {
                            sx *= lim / mag;
                            sy *= lim / mag;
                        }
                        if (Math.abs(sx) < 2 && Math.abs(sy) < 2) { sx = 0; sy = 0; }
                        dx = (float) sx;
                        dy = (float) sy;
                        hasAim = dx != 0 || dy != 0;
                    }
                }
            }

            if (!foundTarget) autoAim.clearTarget();
            if (TRIG && !firing && !FORCE && !HEAD100) hasAim = true;

            if (now - lastDbg > 250) {
                lastDbg = now;
                final String s = "tag " + found + " | " + (locked ? "ENGA" : "libre")
                        + (HEAD100 ? " | CABEZA" : "") + " | d " + (int) dxNeed + "," + (int) dyNeed;
                if (dbg != null) dbg.post(() -> dbg.setText(s));
            }

            TouchService t = TouchService.get();
            if (t == null) return;

            if (hasAim || DIR != null || RUN) {
                android.accessibilityservice.GestureDescription.Builder gb =
                        new android.accessibilityservice.GestureDescription.Builder();
                if (RUN) {
                    float rx = sw * RX / 100f;
                    float ry = sh * RY / 100f;
                    gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                            TouchService.line(rx, ry, rx + 1, ry), 0, 220));
                }
                if (DIR != null) {
                    float[] p = joy(DIR);
                    gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                            TouchService.line(p[0], p[1], p[2], p[3]), 0, 130));
                }
                if (hasAim) {
                    gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                            TouchService.line(sw / 2f, sh / 2f,
                                    sw / 2f + dx, sh / 2f + dy), 0, 50));
                }
                t.send(gb);
            }

            if ((HEAD100 || FIRE) && foundTarget
                    && Math.abs(dxNeed) < 16 && Math.abs(dyNeed) < 16
                    && now - lastFire > 130) {
                lastFire = now;
                shots++;
                if (shots >= 3) {
                    shots = 0;
                    lastFire = now + 260;
                }
                t.tap(sw * FX / 100f, sh * FY / 100f);
            }
        } catch (Exception ignored) {
        } finally {
            try { img.close(); } catch (Exception ignored) {}
        }
    }

    // ---------------- ciclo de vida ----------------

    @Override
    public void onDestroy() {
        run = false;
        RUNNING = false;
        DIR = null;
        lockUntil = 0;
        autoAim.reset();
        try { if (reader != null) reader.setOnImageAvailableListener(null, null); } catch (Exception ignored) {}
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) {}
        try { if (vd != null) vd.release(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (proj != null) proj.unregisterCallback(projCb); } catch (Exception ignored) {}
        try { if (proj != null) proj.stop(); } catch (Exception ignored) {}
        try { if (worker != null) worker.quitSafely(); } catch (Exception ignored) {}
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }
}
