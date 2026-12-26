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
    static boolean AIM = false;
    static boolean FIRE = false;
    static boolean FIXED = false;
    static boolean TRIG = false;
    static boolean RUN = false;
    static int FOV = 40, SENS = 85, OFFY = 14;
    static int JX = 15, JY = 82, RAD = 9;
    static int FX = 88, FY = 82;
    static int RX = 88, RY = 68;
    static String DIR = null;

    private MediaProjection proj;
    private ImageReader reader;
    private VirtualDisplay vd;
    private WindowManager wm;
    private View panel;
    private int sw, sh, cw, ch;
    private volatile boolean run = true;
    private long lastFire = 0;
    private float base = -1;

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
        p.x = 12;
        p.y = 80;
        wm.addView(panel, p);

        Button tog = panel.findViewById(R.id.tog);
        tog.setOnClickListener(v -> {
            AIM = !AIM;
            base = -1;
            tog.setText(AIM ? "AIM: ON" : "AIM: OFF");
            tog.setBackgroundColor(AIM ? 0xFFFF2D3A : 0xFF1C1C22);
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

        TextView ls = panel.findViewById(R.id.lSens);
        SeekBar ss = panel.findViewById(R.id.sSens);
        ss.setProgress(SENS - 30);
        ss.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                SENS = v + 30;
                ls.setText("SENS " + String.format("%.2f", SENS / 100f));
            }
        });

        TextView lo = panel.findViewById(R.id.lOff);
        SeekBar so = panel.findViewById(R.id.sOff);
        so.setProgress(OFFY + 10);
        so.setOnSeekBarChangeListener(new Simple() {
            public void onProgressChanged(SeekBar s, int v, boolean u) {
                OFFY = v - 10;
                lo.setText("CABEZA " + OFFY);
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
            return false;
        });
    }

    static abstract class Simple implements SeekBar.OnSeekBarChangeListener {
        public void onStartTrackingTouch(SeekBar s) {}
        public void onStopTrackingTouch(SeekBar s) {}
    }

    private float btnLum(byte[] buf, int rs) {
        int cx = (int) (cw * FX / 100f);
        int cy = (int) (ch * FY / 100f);
        int r = Math.max(10, (int) (cw * 0.05f));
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
                    TouchService.line(rx, ry, rx + 1, ry), 0, 200));
        }
        if (DIR != null) {
            float[] p = joy(DIR);
            gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                    TouchService.line(p[0], p[1], p[2], p[3]), 0, 120));
        }
        return gb;
    }

    private void loop() {
        byte[] buf = new byte[cw * ch * 4 + 4096];
        int[] cells = new int[(cw / 16 + 2) * (ch / 16 + 2)];
        int[] sumX = new int[cells.length];
        int[] sumY = new int[cells.length];
        int gw = cw / 16 + 2;

        while (run) {
            try {
                if (!AIM) {
                    if (DIR != null || RUN) {
                        if (TouchService.I != null)
                            TouchService.I.send(gestures().build());
                        Thread.sleep(150);
                    } else {
                        Thread.sleep(60);
                    }
                    continue;
                }
                if (TouchService.I == null) { Thread.sleep(60); continue; }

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

                boolean firing = false;
                float lum = btnLum(buf, rs);
                if (lum >= 0) {
                    if (base < 0) base = lum;
                    if (Math.abs(lum - base) > 10f) firing = true;
                    else base = base * 0.9f + lum * 0.1f;
                }

                int fw = cw * FOV / 100;
                int x0 = cw / 2 - fw / 2;
                int y0 = ch / 2 - fw / 2;

                java.util.Arrays.fill(cells, 0);
                java.util.Arrays.fill(sumX, 0);
                java.util.Arrays.fill(sumY, 0);
                int found = 0;

                for (int y = 0; y < fw; y += 2) {
                    int row = (y0 + y) * rs;
                    for (int x = 0; x < fw; x += 2) {
                        int o = row + (x0 + x) * 4;
                        int r = buf[o] & 0xFF;
                        int g = buf[o + 1] & 0xFF;
                        int bl = buf[o + 2] & 0xFF;
                        if (r > 115 && r - g > 50 && r - bl > 50) {
                            int ci = (y / 16) * gw + (x / 16);
                            cells[ci]++;
                            sumX[ci] += x;
                            sumY[ci] += y;
                            found++;
                        }
                    }
                }

                boolean hasAim = false;
                float dx = 0, dy = 0;

                if (found >= 10) {
                    int best = -1;
                    double bs = 0;
                    for (int i = 0; i < cells.length; i++) {
                        if (cells[i] < 6) continue;
                        double px = (sumX[i] / (double) cells[i]) - fw / 2.0;
                        double py = (sumY[i] / (double) cells[i]) - fw / 2.0;
                        double sc = cells[i] / (1.0 + Math.hypot(px, py) * 0.06);
                        if (sc > bs) { bs = sc; best = i; }
                    }
                    if (best >= 0) {
                        double ax = sumX[best] / (double) cells[best] - fw / 2.0;
                        double ay = sumY[best] / (double) cells[best] - fw / 2.0 + OFFY;
                        dx = (float) (ax * 2 * SENS / 100f);
                        dy = (float) (ay * 2 * SENS / 100f);
                        hasAim = Math.abs(dx) > 4 || Math.abs(dy) > 4;
                    }
                }

                if (TRIG && !firing) hasAim = false;

                if (hasAim || DIR != null || RUN) {
                    android.accessibilityservice.GestureDescription.Builder gb = gestures();
                    if (hasAim) {
                        gb.addStroke(new android.accessibilityservice.GestureDescription.StrokeDescription(
                                TouchService.line(sw / 2f, sh / 2f,
                                        sw / 2f + dx, sh / 2f + dy), 0, 45));
                    }
                    TouchService.I.send(gb.build());
                }

                if (FIRE && hasAim && Math.abs(dx) < 30
                        && System.currentTimeMillis() - lastFire > 220) {
                    lastFire = System.currentTimeMillis();
                    TouchService.I.tap(sw * 0.88f, sh * 0.82f);
                }

                Thread.sleep(DIR != null || RUN ? 110 : 90);
            } catch (Exception e) {
                try { Thread.sleep(120); } catch (Exception ignored) {}
            }
        }
    }

    @Override
    public void onDestroy() {
        run = false;
        DIR = null;
        RUN = false;
        try { if (panel != null) wm.removeView(panel); } catch (Exception ignored) {}
        try { if (vd != null) vd.release(); } catch (Exception ignored) {}
        try { if (reader != null) reader.release(); } catch (Exception ignored) {}
        try { if (proj != null) proj.stop(); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
     
                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                
                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                            
                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               
