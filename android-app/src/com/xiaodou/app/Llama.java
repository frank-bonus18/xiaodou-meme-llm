package com.xiaodou.app;

/**
 * llama.cpp 的 Java 侧封装。
 * 注意：so 不在 static 块里加载 —— 那样一旦加载失败，异常会抛在 Activity 构造期，
 * 界面还没建出来就闪退，什么都看不到。改成显式调用 + 捕获错误。
 */
public class Llama {

    /** 加载失败时的原因，null 表示成功 */
    public static String loadError = null;
    private static boolean libReady = false;

    public static synchronized boolean ensureLibrary() {
        if (libReady) return true;
        if (loadError != null) return false;
        try {
            System.loadLibrary("xiaodou");
            libReady = true;
        } catch (Throwable t) {
            loadError = t.getClass().getSimpleName() + ": " + t.getMessage();
        }
        return libReady;
    }

    /** 流式回调：每出来一个完整字符调一次，跑在推理线程上 */
    public interface TokenSink {
        void onToken(String piece);
    }

    /** 给 JNI 反射用的回调壳 */
    public static class Callback {
        private final TokenSink sink;

        public Callback(TokenSink sink) {
            this.sink = sink;
        }

        @SuppressWarnings("unused")
        public void onToken(String piece) {
            if (sink != null) sink.onToken(piece);
        }
    }

    private long handle = 0;

    public boolean load(String path, int threads, int nCtx) {
        if (!ensureLibrary()) return false;
        try {
            handle = nativeLoad(path, threads, nCtx);
        } catch (Throwable t) {
            loadError = t.getClass().getSimpleName() + ": " + t.getMessage();
            handle = 0;
        }
        return handle != 0;
    }

    public boolean isLoaded() {
        return handle != 0;
    }

    public String chat(String prompt, int maxNew, float temp, float topP, int topK, TokenSink sink) {
        if (handle == 0) return "";
        try {
            return nativeChat(handle, prompt, maxNew, temp, topP, topK, new Callback(sink));
        } catch (Throwable t) {
            return "";
        }
    }

    public String info() {
        return handle == 0 ? "" : nativeInfo(handle);
    }

    public void free() {
        if (handle != 0) {
            try {
                nativeFree(handle);
            } catch (Throwable ignored) {
            }
            handle = 0;
        }
    }

    private static native long nativeLoad(String path, int threads, int nCtx);

    private static native String nativeChat(long handle, String prompt, int maxNew,
                                           float temp, float topP, int topK, Object callback);

    private static native String nativeInfo(long handle);

    private static native void nativeFree(long handle);
}
