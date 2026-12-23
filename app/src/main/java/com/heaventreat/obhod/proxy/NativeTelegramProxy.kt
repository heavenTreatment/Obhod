package com.heaventreat.obhod.proxy


object NativeTelegramProxy {
    init {
        System.loadLibrary("telegram_proxy")
    }

    private external fun nativeStart(
        host: String,
        port: Int,
        secret: String,
        cacheDir: String
    ): Int

    private external fun nativeStop(): Int

    fun start(host: String, port: Int, secret: String, cacheDir: String): Int =
        nativeStart(host, port, secret, cacheDir)

    fun stop(): Int = nativeStop()
}
