package com.heaventreat.obhod.proxy;

// jni for native byedpi engine
public final class ByeDpiEngine {
    public interface LogSink {
        void onLog(int priority, String tag, String message);
    }

    static {
        System.loadLibrary("byedpi");
    }

    public static native void setLogSink(LogSink sink);
    public static native int startProxy(String[] args);
    public static native int stopProxy();

    private ByeDpiEngine() {}
}
