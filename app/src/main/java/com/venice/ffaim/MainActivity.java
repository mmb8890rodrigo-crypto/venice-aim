package com.venice.ffaim;

import android.app.Activity;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.DisplayMetrics;

public class MainActivity extends Activity {
    private MediaProjectionManager mpm;

        @Override
            protected void onCreate(Bundle b) {
                    super.onCreate(b);
                            setContentView(R.layout.main);
                                    mpm = (MediaProjectionManager) getSystemService(MEDIA_PROJECTION_SERVICE);

                                            findViewById(R.id.bOverlay).setOnClickListener(v -> {
                                                        if (!Settings.canDrawOverlays(this))
                                                                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                                                                Uri.parse("package:" + getPackageName())));
                                                                                                        });

                                                                                                                findViewById(R.id.bAcc).setOnClickListener(v ->
                                                                                                                                startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

                                                                                                                                        findViewById(R.id.bStart).setOnClickListener(v -> {
                                                                                                                                                    if (Build.VERSION.SDK_INT >= 33)
                                                                                                                                                                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9);
                                                                                                                                                                                startActivityForResult(mpm.createScreenCaptureIntent(), 1);
                                                                                                                                                                                        });

                                                                                                                                                                                                findViewById(R.id.bTest).setOnClickListener(v -> {
                                                                                                                                                                                                            if (TouchService.I != null) {
                                                                                                                                                                                                                            DisplayMetrics dm = new DisplayMetrics();
                                                                                                                                                                                                                                            getWindowManager().getDefaultDisplay().getRealMetrics(dm);
                                                                                                                                                                                                                                                            TouchService.I.tap(dm.widthPixels / 2f, dm.heightPixels / 2f);
                                                                                                                                                                                                                                                                        }
                                                                                                                                                                                                                                                                                });
                                                                                                                                                                                                                                                                                    }

                                                                                                                                                                                                                                                                                        @Override
                                                                                                                                                                                                                                                                                            protected void onActivityResult(int rq, int res, Intent data) {
                                                                                                                                                                                                                                                                                                    super.onActivityResult(rq, res, data);
                                                                                                                                                                                                                                                                                                            if (rq == 1 && res == RESULT_OK && data != null) {
                                                                                                                                                                                                                                                                                                                        Intent i = new Intent(this, CaptureService.class);
                                                                                                                                                                                                                                                                                                                                    i.putExtra("code", res);
                                                                                                                                                                                                                                                                                                                                                i.putExtra("data", data);
                                                                                                                                                                                                                                                                                                                                                            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
                                                                                                                                                                                                                                                                                                                                                                        else startService(i);
                                                                                                                                                                                                                                                                                                                                                                                }
                                                                                                                                                                                                                                                                                                                                                                                    }
                                                                                                                                                                                                                                                                                                                                                                                    }