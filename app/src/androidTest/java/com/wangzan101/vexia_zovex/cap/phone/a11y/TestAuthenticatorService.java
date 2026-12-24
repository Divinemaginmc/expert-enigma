package com.wangzan101.vexia_zovex.cap.phone.a11y;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** 把Test用的Account认证器交给系统(见 {@link TestAuthenticator})。 */
public class TestAuthenticatorService extends Service {
    private TestAuthenticator authenticator;

    @Override
    public void onCreate() {
        super.onCreate();
        authenticator = new TestAuthenticator(this);
    }

    @Override
    public IBinder onBind(Intent intent) {
        return authenticator.getIBinder();
    }
}
