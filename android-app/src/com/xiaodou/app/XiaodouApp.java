package com.xiaodou.app;

import android.app.Application;

/** 只做一件事：在一切之前装上崩溃取证。 */
public class XiaodouApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        CrashLog.install(this);
    }
}
