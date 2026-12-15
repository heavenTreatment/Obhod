#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <mutex>
#include <string>
#include <thread>

extern "C" {
#include "hev-main.h"
}

#define LOG_TAG "Tun2SocksBridge"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::atomic<bool> g_tunnelRunning{false};
static bool g_tunnelStopping = false;
static bool g_tunnelPoisoned = false;
static std::thread g_tunnelThread;
static std::mutex g_tunnelMutex;
static std::condition_variable g_tunnelStateChanged;

static constexpr auto STOP_TIMEOUT = std::chrono::seconds(3);

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_heaventreat_obhod_bridge_NativeBridge_startTunnel(
    JNIEnv* env, jclass, jint tunFd, jstring configPath) {
    if (!configPath) {
        LOGE("startTunnel: null configPath");
        return JNI_FALSE;
    }

    const char* path = env->GetStringUTFChars(configPath, nullptr);
    if (!path) {
        LOGE("startTunnel: failed to read configPath");
        return JNI_FALSE;
    }
    std::string cfgPath(path);
    env->ReleaseStringUTFChars(configPath, path);

    std::lock_guard<std::mutex> lock(g_tunnelMutex);
    if (g_tunnelRunning.load() || g_tunnelStopping || g_tunnelPoisoned) {
        LOGD("startTunnel: already running or stopping");
        return JNI_FALSE;
    }
    if (g_tunnelThread.joinable()) g_tunnelThread.join();

    const int fd = dup(static_cast<int>(tunFd));
    if (fd < 0) {
        LOGE("startTunnel: failed to duplicate tun fd");
        return JNI_FALSE;
    }
    LOGD("Starting Hev tun2socks: tunFd=%d, config=%s", fd, cfgPath.c_str());
    g_tunnelRunning.store(true);
    try {
        g_tunnelThread = std::thread([fd, cfgPath]() {
            const int result = hev_socks5_tunnel_main_from_file(cfgPath.c_str(), fd);
            close(fd);
            if (result < 0) {
                LOGE("Hev tun2socks stopped with error %d", result);
            } else {
                LOGD("Hev tun2socks stopped with result %d", result);
            }
            {
                std::lock_guard<std::mutex> stateLock(g_tunnelMutex);
                g_tunnelStopping = false;
                g_tunnelPoisoned = false;
                g_tunnelRunning.store(false);
            }
            g_tunnelStateChanged.notify_all();
        });
    } catch (const std::exception& error) {
        close(fd);
        g_tunnelRunning.store(false);
        LOGE("Failed to start Hev thread: %s", error.what());
        return JNI_FALSE;
    }
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_heaventreat_obhod_bridge_NativeBridge_isTunnelRunning(JNIEnv*, jclass) {
    return g_tunnelRunning.load() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_heaventreat_obhod_bridge_NativeBridge_stopTunnel(JNIEnv*, jclass) {
    {
        std::lock_guard<std::mutex> lock(g_tunnelMutex);
        if (g_tunnelPoisoned || g_tunnelStopping) return;
        if (!g_tunnelRunning.load()) {
            if (g_tunnelThread.joinable()) g_tunnelThread.join();
            return;
        }
        g_tunnelStopping = true;
    }

    hev_socks5_tunnel_quit();

    std::unique_lock<std::mutex> lock(g_tunnelMutex);
    if (!g_tunnelStateChanged.wait_for(lock, STOP_TIMEOUT, [] {
            return !g_tunnelRunning.load();
        })) {
        g_tunnelPoisoned = true;
        g_tunnelStopping = false;
        if (g_tunnelThread.joinable()) g_tunnelThread.detach();
        LOGE("Hev tun2socks did not stop within %lld seconds",
             static_cast<long long>(STOP_TIMEOUT.count()));
        return;
    }
    if (g_tunnelThread.joinable()) g_tunnelThread.join();
}

}
