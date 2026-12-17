package com.xiaodou.app;

/** llama.cpp 的 Java 侧封装，一个实例对应一个模型。 */
public class Llama {

    static {
        System.loadLibrary("xiaodou");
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
        handle = nativeLoad(path, threads, nCtx);
        return handle != 0;
    }

    public boolean isLoaded() {
        return handle != 0;
    }

    public String chat(String prompt, int maxNew, float temp, float topP, int topK, TokenSink sink) {
        if (handle == 0) return "";
        return nativeChat(handle, prompt, maxNew, temp, topP, topK, new Callback(sink));
    }

    public String info() {
        return handle == 0 ? "" : nativeInfo(handle);
    }

    public void free() {
        if (handle != 0) {
            nativeFree(handle);
            handle = 0;
        }
    }

    private static native long nativeLoad(String path, int threads, int nCtx);

    private static native String nativeChat(long handle, String prompt, int maxNew,
                                           float temp, float topP, int topK, Object callback);

    private static native String nativeInfo(long handle);

    private static native void nativeFree(long handle);
}
