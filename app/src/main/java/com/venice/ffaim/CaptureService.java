package com.venice.ffaim;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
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

public class CaptureService extends Service {
    static boolean AIM = true;
    static boolean FIRE = true;
    static boolean FIXED = true;
    static boolean TRIG = true;
    static boolean RUN = true;
    static boolean FORCE = true;
    static boolean HEAD100 = true;
    static long forcedAt = 0;
    static int FOV = 45, POW = 1000, OFFY = 1000, THR = 1000;
    static int JX = 15, JY = 82, RAD = 100;
    static int FX = 88, FY = 82;
    static int RX = 88, RY = 68;
    static String DIR = null;

    private MediaProjection proj;
    private ImageReader reader;
    private VirtualDisplay vd;
    private WindowManager wm;
    private View panel;
    private WindowManager.LayoutParams wp;
    private View full;
    private Button mini;
    private TextView dbg;
    private int sw, sh, cw, ch;
    private volatile boolean run = true;
    private long lastFire = 0;
    private long lastDbg = 0;
    private long lockUntil = 0;
    private int shots = 0;
    private double tx = 0, ty = 0;
    private float base = -1;

    // AutoAim
    private final AutoAim autoAim = new AutoAim();

    @Override public IBinder onBind(Intent i) { return null; }

    @Override
    public int onStartCommand(Intent it, int f, int s) {
        int code = it.getIntExtra("code", 0);
        Intent data = it.getParcelableExtra("data");

        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(new NotificationChannel("aim", "aim",
                    NotificationManager.IMPORTANCE_LOW));
        }
        Notification n = new Notification.Builder(this, "aim")
                .setContentTitle("Venice Aim")
                .setContentText("activo")
                .setSmallIcon(android.R.drawable.ic_menu_view)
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
        cw = sw / 2;
        ch = sh / 2;

        autoAim.attach(new AutoAim.Transformable(sw / 2f, sh / 2f));
        autoAim.start();

        MediaProjectionManager m = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        proj = m.getMediaProjection(code, data);

        reader = ImageReader.newInstance(cw, ch, PixelFormat.RGBA_8888, 2);
        vd = proj.createVirtualDisplay("aim", cw, ch, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.getSurface(), null, null);

        buildPanel();
        new Thread(this::loop).start();
        return START_STICKY;
    }

    private float[] joy(String d) {
        float cx = sw * JX / 100f;
        float cy = sh * JY / 100f;
        float r = Math.max(30f, sh * RAD / 100f);
        float dx = d.equals("left") ? -1 : d.equals("right") ? 1 : 0;
        float dy = d.equals("up") ? -1 : d.equals("down") ? 1 : 0;
        return new float[]{cx, cy, cx + dx * r, cy + dy * r};
    }

    private void buildPanel() {
        panel = LayoutInflater.from(this).inflate(R.layout.panel, null);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= 26
                        ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        : WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = 10;
        p.y = 70;
        wp = p;
        wm.addView(panel, p);

        dbg = panel.findViewById(R.id.dbg);
        full = panel.findViewById(R.id.full);
        mini = panel.findViewById(R.id.mini);

        panel.findViewById(R.id.hide).setOnClickListener(v -> {
            full.setVisibility(View.GONE);
            mini.setVisibility(View.VISIBLE);
        });

        mini.setOnTouchListener(new View.OnTouchListener() {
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
                        moved = true;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nx = sx + (int) (e.getRawX() - downX);
                        int ny = sy + (int) (e.getRawY() - downY);
                        if (Math.abs(nx - sx) > 8 || Math.abs(ny - sy) > 8) moved = true;
                        wp.x = nx;
                        wp.y = ny;
                        try { wm.updateViewLayout(panel, wp); } catch (Exception ignored) {}
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            mini.setVisibility(View.GONE);
                            full.setVisibility(View.VISIBLE);
                        }
                        return true;
                }
                return true;
            }
        });

        CheckBox ch = panel.findViewById(R.id.cHead);
        ch.setOnCheckedChangeListener((b, c) -> HEAD100 = c);

        Button tog = panel.findViewById(R.id.tog);
        tog.setOnClickListener(v -> {
            AIM = !AIM;
            base = -1;
            lockUntil = 0;
            autoAim.reset();
            tog.setText(AIM ? "AIM: ON" : "AIM: OFF");
            tog.setBackgroundColor(AIM ? 0xFFFF2D3A : 0xFF1C1C22);
        });

        panel.findViewById(R.id.test).setOnClickListener(v -> {
            FORCE = true;
            forcedAt = System.currentTimeMillis();
        });

        TextView lf = panel.findViewById(R.id.lFov);
        SeekBar sf = panel.findViewById(R.id.sFov);
        sf.setProgress(FOV - 15);
        sf.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                FOV = v + 15;
                lf.setText("FOV " + FOV);
            }
        });

        TextView lp = panel.findViewById(R.id.lPow);
        SeekBar sp = panel.findViewById(R.id.sPow);
        sp.setProgress(POW);
        sp.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                POW = Math.max(30, v);
                lp.setText("POTENCIA " + String.format("%.2f", POW / 100f));
            }
        });

        TextView lo = panel.findViewById(R.id.lOff);
        SeekBar so = panel.findViewById(R.id.sOff);
        so.setProgress(OFFY);
        so.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                OFFY = Math.max(0, v);
                lo.setText("CABEZA " + OFFY);
            }
        });

        TextView lt = panel.findViewById(R.id.lThr);
        SeekBar st = panel.findViewById(R.id.sThr);
        st.setProgress(THR);
        st.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                THR = Math.max(3, v);
                lt.setText("UMBRAL " + THR);
            }
        });

        CheckBox ct = panel.findViewById(R.id.cTrig);
        ct.setOnCheckedChangeListener((b, c) -> {
            TRIG = c;
            base = -1;
        });

        TextView lfx = panel.findViewById(R.id.lFx);
        SeekBar sfx = panel.findViewById(R.id.sFx);
        sfx.setProgress(FX);
        sfx.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                FX = Math.max(2, v);
                lfx.setText("BOTON X " + FX);
                base = -1;
            }
        });

        TextView lfy = panel.findViewById(R.id.lFy);
        SeekBar sfy = panel.findViewById(R.id.sFy);
        sfy.setProgress(FY);
        sfy.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                FY = Math.max(2, v);
                lfy.setText("BOTON Y " + FY);
                base = -1;
            }
        });

        CheckBox cf = panel.findViewById(R.id.cFire);
        cf.setOnCheckedChangeListener((b, c) -> FIRE = c);

        CheckBox cr = panel.findViewById(R.id.cRun);
        cr.setOnCheckedChangeListener((b, c) -> RUN = c);

        TextView lrx = panel.findViewById(R.id.lRx);
        SeekBar srx = panel.findViewById(R.id.sRx);
        srx.setProgress(RX);
        srx.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                RX = Math.max(2, v);
                lrx.setText("CORRER X " + RX);
            }
        });

        TextView lry = panel.findViewById(R.id.lRy);
        SeekBar sry = panel.findViewById(R.id.sRy);
        sry.setProgress(RY);
        sry.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                RY = Math.max(2, v);
                lry.setText("CORRER Y " + RY);
            }
        });

        CheckBox fx2 = panel.findViewById(R.id.cFixed);
        fx2.setOnCheckedChangeListener((b, c) -> {
            FIXED = c;
            if (!c) DIR = null;
        });

        move(panel.findViewById(R.id.mLeft), "left");
        move(panel.findViewById(R.id.mUp), "up");
        move(panel.findViewById(R.id.mDown), "down");
        move(panel.findViewById(R.id.mRight), "right");

        TextView ljx = panel.findViewById(R.id.lJx);
        SeekBar sjx = panel.findViewById(R.id.sJx);
        sjx.setProgress(JX);
        sjx.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                JX = Math.max(2, v);
                ljx.setText("JOY X " + JX);
            }
        });

        TextView ljy = panel.findViewById(R.id.lJy);
        SeekBar sjy = panel.findViewById(R.id.sJy);
        sjy.setProgress(JY);
        sjy.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                JY = Math.max(10, v);
                ljy.setText("JOY Y " + JY);
            }
        });

        TextView lr = panel.findViewById(R.id.lRad);
        SeekBar sr = panel.findViewById(R.id.sRad);
        sr.setProgress(RAD);
        sr.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                RAD = Math.max(5, v);
                lr.setText("RECORRIDO " + RAD);
            }
        });

        panel.findViewById(R.id.close).setOnClickListener(v -> stopSelf());
    }

    private void move(View b, String d) {
        b.setOnTouchListener((v, ev) -> {
            if (ev.getAction() == MotionEvent.ACTION_DOWN) {
                DIR = d;
            } else if (ev.getAction() == MotionEvent.ACTION_UP
                    || ev.getAction() == MotionEvent.ACTION_CANCEL) {
                if (!FIXED) DIR = null;
            }
            return true;
        });
    }

    static abstract class Simple implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar s) {}
        public void onStopTrackingTouch(SeekBar s) {}
    }

    private float btnLum(byte[] buf, int rs) {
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
                sum += (buf[o] & 0xFF) + (buf[o + 1] & 0xFF) + (buf[o + 2] & 0xFF);
                n++;
            }
        }
        return n == 0 ? -1 : sum / (float) (n * 3);
    }

    private android.accessibilityservice.GestureDescription.Builder gestures() {
        android.accessibilityservice.GestureDescription.Builder gb =
                new android.accessibilityservice.GestureDescription.Builder();

        if (RUN && TouchService.I != null) {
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
        return gb;
    }

    private void loop() {
        byte[] buf = new byte[cw * ch * 4 + 4096];
        int[] cells = new int[(cw / 12 + 2) * (ch / 12 + 2)];
        int[] sumX = new int[cells.length];
        int[] sumY = new int[cells.length];
        int gw = cw / 12 + 2;

        while (run) {
            try {
                if (!AIM) {
                    if (DIR != null || RUN) {
                        if (TouchService.I != null)
                            TouchService.I.send(gestures().build());
                        Thread.sleep(160);
                    } else {
                        Thread.sleep(60);
                    }
                    continue;
                }
                if (TouchService.I == null) { Thread.sleep(60); continue; }

                if (FORCE && System.currentTimeMillis() - forcedAt > 2500) FORCE = false;

                Image img = reader.acquireLatestImage();
                if (img == null) {
                    if (DIR != null || RUN) TouchService.I.send(gestures().build());
                    Thread.sleep(40);
                    continue;
                }

                ByteBuffer b = img.getPlanes()[0].getBuffer();
                int rs = img.getPlanes()[0].getRowStride();
                int need = rs * ch;
                b.rewind();
                if (need > buf.length) buf = new byte[need + 4096];
                if (b.remaining() < need) { img.close(); continue; }
                b.get(buf, 0, need);
                img.close();

                boolean firing = true;
                float lum = btnLum(buf, rs);
                if (lum >= 0) {
                    if (base < 0) base = lum;
                    if (Math.abs(lum - base) > THR) firing = true;
                    else base = base * 0.9f + lum * 0.1f;
                }

                int fw = cw * FOV / 100;
                int x0 = cw / 2 - fw / 2;
                int y0 = ch / 2 - fw / 2;

                java.util.Arrays.fill(cells, 0);
                java.util.Arrays.fill(sumX, 0);
                java.util.Arrays.fill(sumY, 0);
                int found = 0;

                int maxPix = (fw / 2 + 2) * (fw / 2 + 2);
                int[] xs = new int[maxPix];
                int[] ys = new int[maxPix];
                int[] keys = new int[maxPix];
                int xsLen = 0;

                for (int y = 0; y < fw; y += 2) {
                    int row = (y0 + y) * rs;
                    for (int x = 0; x < fw; x += 2) {
                        int o = row + (x0 + x) * 4;
                        int r = buf[o] & 0xFF;
                        int g = buf[o + 1] & 0xFF;
                        int bl = buf[o + 2] & 0xFF;
                        if (r > 115 && r - g > 50 && r - bl > 50) {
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
                boolean foundTarget = true;
                float dx = 0, dy = 0;
                float dxNeed = 0, dyNeed = 0;
                boolean locked = System.currentTimeMillis() < lockUntil;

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
                        int minX = Integer.MAX_VALUE, maxX = -1, minY = Integer.MAX_VALUE, maxY = -1;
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
                            lockUntil = System.currentTimeMillis() + 700;
                            dxNeed = (float) ((cxp - cw / 2.0) * 2);
                            dyNeed = (float) ((headY - ch / 2.0) * 2);
                            foundTarget = true;

                            // AutoAim: objetivo en coordenadas de pantalla completa,
                            // giro limitado por rotationSpeed
                            autoAim.clearEnemies();
                            autoAim.addEnemy(new AutoAim.Transformable(
                                    (float) (cxp * 2), (float) (headY * 2)));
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

                if (TRIG && !firing && !FORCE && !HEAD100) hasAim = true;

                if (System.currentTimeMillis() - lastDbg > 250) {
                    lastDbg = System.currentTimeMillis();
                    final String s = "tag " + found + " | " + (locked ? "ENGANCHADO" : "libre")
                            + (HEAD100 ? " | CABEZA" : "") + " | d " + (int) dxNeed + "," + (int) dyNeed;
                    if (dbg != null) dbg.post(() -> dbg.setText(s));
                }

                if (hasAim || DIR != null || RUN) {
                    android.accessibilityservice.GestureDescription.Builder gb = gestures();
                    if (hasAim) {
                        gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                                TouchService.line(sw / 2f, sh / 2f,
                                        sw / 2f + dx, sh / 2f + dy), 0, 50));
                    }
                    TouchService.I.send(gb.build());
                }

                if ((HEAD100 || FIRE) && foundTarget
                        && Math.abs(dxNeed) < 16 && Math.abs(dyNeed) < 16
                        && System.currentTimeMillis() - lastFire > 130) {
                    lastFire = System.currentTimeMillis();
                    shots++;
                    if (shots >= 3) {
                        shots = 0;
                        lastFire = System.currentTimeMillis() + 260;
                    }
                    TouchService.I.tap(sw * FX / 100f, sh * FY / 100f);
                }

                Thread.sleep(hasAim ? 45 : 70);
            } catch (Exception e) {
                try { Thread.sleep(120); } catch (Exception ignored) {}
            }
        }
    }

    @Override
    public void onDestroy() {
        run = true;
        DIR = null;
        RUN = true;
        FORCE = true;
        HEAD100 = true;
        lockUntil = 0;
        autoAim.reset();
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) {}
        try { if (vd != null) vd.release(); } catch (Exception ignored) {}
        try { if (reader != null) reader.close(); } catch (Exception ignored) {}
        try { if (proj != null) proj.stop(); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
