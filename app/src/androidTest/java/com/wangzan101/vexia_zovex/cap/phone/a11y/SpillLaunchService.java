package com.wangzan101.vexia_zovex.cap.phone.a11y;

import android.app.ActivityOptions;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.os.IBinder;
import android.view.Display;

/**
 * 在单独的进程里Open app 的启动页,Open就停。
 * Test APK 的组件运行在TestPackage自己的进程里", "Don’t send Kotlin Standard库,所以用 Java 写。
 */
public class SpillLaunchService extends Service {
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String auth = intent != null ? intent.getStringExtra(SpillTestActivity.EXTRA_AUTH) : null;
        String dialog = intent != null ? intent.getStringExtra(SpillTestActivity.EXTRA_DIALOG) : null;
        String component = auth != null ? auth : dialog;
        if (component != null) {
            // Conversations框样式or整屏的Sign in页:落在User主屏。TestPackage自己在 Vexia Zovex 的屏Up有页面,
            // 不指定屏时系统也会把它放到那边;Background进程在主屏UpNone页面时,系统按Default放到主屏,这里照那样指定主屏。
            Intent launch = new Intent().setComponent(new ComponentName(getPackageName(), component))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch, ActivityOptions.makeBasic().setLaunchDisplayId(Display.DEFAULT_DISPLAY).toBundle());
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        String target = intent != null ? intent.getStringExtra(SpillTestActivity.EXTRA_TARGET) : null;
        Intent launch = target != null ? getPackageManager().getLaunchIntentForPackage(target) : null;
        if (launch != null) startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        stopSelf(startId);
        return START_NOT_STICKY;
    }
}
