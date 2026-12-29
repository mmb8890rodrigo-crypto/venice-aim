package com.venice.ffaim;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {

    private static final int RQ_CAPTURE = 1;
    private static final int RQ_NOTIF = 2;

    private MediaProjectionManager mpm;
    private TextView sOverlay, sAcc, sProj;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.main);

        mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);
        sOverlay = findViewById(R.id.sOverlay);
        sAcc = findViewById(R.id.sAcc);
        sProj = findViewById(R.id.sProj);

        findViewById(R.id.bOverlay).setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName())));
            } else {
                Toast.makeText(this, "Superposición ya concedida", Toast.LENGTH_SHORT).show();
            }
        });

        findViewById(R.id.bAcc).setOnClickListener(v -> {
            if (TouchService.ready()) {
                Toast.makeText(this, "Accesibilidad ya activa", Toast.LENGTH_SHORT).show();
            } else {
                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }
        });

        findViewById(R.id.bStart).setOnClickListener(v -> {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Falta el permiso de superposición", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!TouchService.ready()) {
                Toast.makeText(this, "Activa la accesibilidad primero", Toast.LENGTH_SHORT).show();
                return;
            }
            if (Build.VERSION.SDK_INT >= 33) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, RQ_NOTIF);
            }
            startActivityForResult(mpm.createScreenCaptureIntent(), RQ_CAPTURE);
        });

        findViewById(R.id.bTest).setOnClickListener(v -> {
            TouchService t = TouchService.get();
            if (t == null) {
                Toast.makeText(this, "Accesibilidad no activa", Toast.LENGTH_SHORT).show();
                return;
            }
            android.util.DisplayMetrics dm = new android.util.DisplayMetrics();
            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
            t.tap(dm.widthPixels / 2f, dm.heightPixels / 2f);
            Toast.makeText(this, "Toque enviado", Toast.LENGTH_SHORT).show();
        });

        findViewById(R.id.bStop).setOnClickListener(v -> {
            stopService(new Intent(this, CaptureService.class));
            CaptureService.RUNNING = false;
            refresh();
            Toast.makeText(this, "Captura detenida", Toast.LENGTH_SHORT).show();
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean ov = Settings.canDrawOverlays(this);
        boolean ac = TouchService.ready();
        boolean pr = CaptureService.RUNNING;

        sOverlay.setText(ov ? "OK" : "pendiente");
        sOverlay.setTextColor(ov ? 0xFF4ADE80 : 0xFFFFB86B);

        sAcc.setText(ac ? "OK" : "pendiente");
        sAcc.setTextColor(ac ? 0xFF4ADE80 : 0xFFFFB86B);

        sProj.setText(pr ? "activa" : "pendiente");
        sProj.setTextColor(pr ? 0xFF4ADE80 : 0xFFFFB86B);

        Button start = findViewById(R.id.bStart);
        start.setText(pr ? "3. Reiniciar captura" : "3. Iniciar captura");
    }

    @Override
    protected void onActivityResult(int rq, int res, Intent data) {
        super.onActivityResult(rq, res, data);
        if (rq == RQ_CAPTURE && res == RESULT_OK && data != null) {
            Intent i = new Intent(this, CaptureService.class);
            i.putExtra("code", res);
            i.putExtra("data", data);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            CaptureService.RUNNING = true;
            refresh();
        }
    }
}
