#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

extern "C" {
#include "hev-main.h"
}

#define LOG_TAG "Tun2SocksBridge"
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

static std::atomic<bool> g_tunnelRunning{false};
static std::atomic<bool> g_tunnelStopping{false};
static std::thread g_tunnelThread;
static std::mutex g_tunnelMutex;
static std::mutex g_stopMutex;
static std::condition_variable g_tunnelCv;

static std::string jstringToUtf8(JNIEnv* env, jstring value) {
    if (!value) return std::string();
    const jsize length = env->GetStringLength(value);
    if (length <= 0) return std::string();
    std::vector<jchar> chars(static_cast<size_t>(length));
    env->GetStringRegion(value, 0, length, chars.data());
    if (env->ExceptionCheck()) {
        env->ExceptionClear();
        return std::string();
    }
    std::string result;
    result.reserve(chars.size() * 3);
    for (size_t i = 0; i < chars.size(); ++i) {
        uint32_t code = chars[i];
        if (code >= 0xD800 && code <= 0xDBFF && i + 1 < chars.size()) {
            const uint32_t low = chars[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                code = 0x10000 + ((code - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            }
        } else if (code >= 0xD800 && code <= 0xDFFF) {
            code = 0xFFFD;
        }
        if (code < 0x80) {
            result.push_back(static_cast<char>(code));
        } else if (code < 0x800) {
            result.push_back(static_cast<char>(0xC0 | (code >> 6)));
            result.push_back(static_cast<char>(0x80 | (code & 0x3F)));
        } else if (code < 0x10000) {
            result.push_back(static_cast<char>(0xE0 | (code >> 12)));
            result.push_back(static_cast<char>(0x80 | ((code >> 6) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | (code & 0x3F)));
        } else {
            result.push_back(static_cast<char>(0xF0 | (code >> 18)));
            result.push_back(static_cast<char>(0x80 | ((code >> 12) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | ((code >> 6) & 0x3F)));
            result.push_back(static_cast<char>(0x80 | (code & 0x3F)));
        }
    }
    return result;
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_heaventreat_obhod_bridge_NativeBridge_startTunnel(
    JNIEnv* env, jclass, jint tunFd, jstring configPath) {
    const std::string cfgPath = jstringToUtf8(env, configPath);
    if (cfgPath.empty()) {
        LOGE("startTunnel: null or invalid configPath");
        return JNI_FALSE;
    }

    std::lock_guard<std::mutex> lock(g_tunnelMutex);
    if (g_tunnelRunning.load() || g_tunnelStopping.load()) {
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
                g_tunnelStopping.store(false);
                g_tunnelRunning.store(false);
            }
            g_tunnelCv.notify_all();
        });
    } catch (const std::exception& error) {
        close(fd);
        g_tunnelRunning.store(false);
        g_tunnelStopping.store(false);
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
    std::lock_guard<std::mutex> stopLock(g_stopMutex);
    std::thread worker;
    {
        std::lock_guard<std::mutex> lock(g_tunnelMutex);
        if (!g_tunnelRunning.load()) {
            if (g_tunnelThread.joinable()) g_tunnelThread.join();
            g_tunnelStopping.store(false);
            return;
        }
        g_tunnelStopping.store(true);
        worker = std::move(g_tunnelThread);
    }

    hev_socks5_tunnel_quit();

    {
        std::unique_lock<std::mutex> lock(g_tunnelMutex);
        const bool stopped = g_tunnelCv.wait_for(
            lock,
            std::chrono::seconds(2),
            []() { return !g_tunnelRunning.load(); }
        );
        if (!stopped) {
            LOGE("Hev tun2socks did not stop within timeout");
            lock.unlock();
            if (worker.joinable()) {
                std::thread([thread = std::move(worker)]() mutable {
                    thread.join();
                }).detach();
            }
            return;
        }
        g_tunnelRunning.store(false);
        g_tunnelStopping.store(false);
    }
    if (worker.joinable()) worker.join();
}

}
