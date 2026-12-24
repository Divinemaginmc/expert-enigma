package com.wangzan101.vexia_zovex.cap.phone.a11y;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;

/**
 * Tapping按钮,交给另一个进程里的Server({@link SpillLaunchService})带 NEW_TASK Open {@link #EXTRA_TARGET} 那个 App 的启动页:
 * 和 App 经Background的进程(Server", "SDK", "跳转)Open另一个 App 一样,发起的进程在 Vexia Zovex 的屏UpNone页面,系统按Default放到主屏。
 * 用来重现「开到User主屏Up」。(同一进程里从ApplyContextOpen时,安卓按这个进程最Up面页面所在的屏放,不会外溢。)
 * Test APK 的页面运行在TestPackage自己的进程里", "Don’t send Kotlin Standard库,所以用 Java 写。
 */
public class SpillTestActivity extends Activity {
    public static final String EXTRA_TARGET = "target";
    /** 给了时另加一个按钮:同样经BackgroundServerOpen这个Conversations框样式的页面。 */
    public static final String EXTRA_DIALOG = "dialog";
    /** 给了时另加一个按钮:经BackgroundServerOpen这个整屏的AccountSign in页(TestPackage是Account认证器)。 */
    public static final String EXTRA_AUTH = "auth";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String extra = getIntent().getStringExtra(EXTRA_TARGET);
        String target = extra != null ? extra : "com.android.settings";
        String dialog = getIntent().getStringExtra(EXTRA_DIALOG);
        String auth = getIntent().getStringExtra(EXTRA_AUTH);
        Button button = new Button(this);
        button.setText("open elsewhere");
        button.setTextSize(32f);
        button.setOnClickListener(v ->
            startService(new Intent(this, SpillLaunchService.class).putExtra(EXTRA_TARGET, target)));
        if (dialog == null && auth == null) {
            setContentView(button);
            return;
        }
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(button);
        if (dialog != null) {
            Button dialogButton = new Button(this);
            dialogButton.setText("open dialog");
            dialogButton.setTextSize(32f);
            dialogButton.setOnClickListener(v ->
                startService(new Intent(this, SpillLaunchService.class).putExtra(EXTRA_DIALOG, dialog)));
            root.addView(dialogButton);
        }
        if (auth != null) {
            Button authButton = new Button(this);
            authButton.setText("open auth");
            authButton.setTextSize(32f);
            authButton.setOnClickListener(v ->
                startService(new Intent(this, SpillLaunchService.class).putExtra(EXTRA_AUTH, auth)));
            root.addView(authButton);
        }
        setContentView(root);
    }
}
