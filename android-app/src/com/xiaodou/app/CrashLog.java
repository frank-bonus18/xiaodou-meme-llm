package com.xiaodou.app;

import android.content.Context;
import android.os.Build;
import android.text.TextUtils;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/** 崩溃取证：装在 Application 里，Activity 还没造出来就能记录。 */
public final class CrashLog {

    private static File FILE;

    private CrashLog() {
    }

    public static void install(Context ctx) {
        try {
            FILE = new File(ctx.getFilesDir(), "crash.txt");
        } catch (Throwable ignored) {
            return;
        }
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            public void uncaughtException(Thread t, Throwable e) {
                write(e);
                if (prev != null) {
                    prev.uncaughtException(t, e);
                } else {
                    android.os.Process.killProcess(android.os.Process.myPid());
                    System.exit(10);
                }
            }
        });
    }

    public static String describe(Throwable t) {
        StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    public static void write(Throwable t) {
        if (FILE == null) return;
        try {
            android.util.Log.e("Xiaodou", describe(t));
            FileOutputStream fos = new FileOutputStream(FILE);
            fos.write((describe(t) + "\n\n" + deviceInfo()).getBytes("UTF-8"));
            fos.close();
        } catch (Throwable ignored) {
        }
    }

    /** 读一次就删掉，避免每次启动都弹 */
    public static String readAndClear() {
        if (FILE == null || !FILE.exists()) return null;
        try {
            FileInputStream in = new FileInputStream(FILE);
            byte[] buf = new byte[(int) FILE.length()];
            int n = in.read(buf);
            in.close();
            FILE.delete();
            return n > 0 ? new String(buf, 0, n, "UTF-8") : null;
        } catch (Throwable t) {
            return null;
        }
    }

    public static void clear() {
        if (FILE != null) {
            //noinspection ResultOfMethodCallIgnored
            FILE.delete();
        }
    }

    public static String deviceInfo() {
        String abis = "";
        try {
            abis = TextUtils.join(", ", Build.SUPPORTED_ABIS);
        } catch (Throwable ignored) {
        }
        return "--- 设备 ---\n"
                + "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                + "机型 " + Build.BRAND + " " + Build.MODEL + "\n"
                + "ABI " + abis + "\n"
                + "so 加载 " + (Llama.loadError == null ? "未尝试/成功" : "失败 " + Llama.loadError) + "\n";
    }
}
