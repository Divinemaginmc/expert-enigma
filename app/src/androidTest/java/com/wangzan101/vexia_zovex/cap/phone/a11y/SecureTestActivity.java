package com.wangzan101.vexia_zovex.cap.phone.a11y;

import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * 带防截屏标志的页面:Virtual displayUp画成黑色,但None障碍树仍可读。
 * Test APK 的页面运行在TestPackage自己的进程里", "Don’t send Kotlin Standard库,所以用 Java 写。
 */
public class SecureTestActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        TextView text = new TextView(this);
        text.setText("secure page");
        text.setTextSize(32f);
        setContentView(text);
    }
}
