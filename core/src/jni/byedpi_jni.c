#include <android/log.h>
#include <errno.h>
#include <jni.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

// jni bridge to byebyedpi
extern int main(int argc, char **argv);
extern int server_fd;

static pthread_mutex_t proxy_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t proxy_done = PTHREAD_COND_INITIALIZER;
static pthread_mutex_t log_mutex = PTHREAD_MUTEX_INITIALIZER;
static JavaVM *java_vm;
static jobject log_sink;
static jmethodID log_method;
static atomic_int stop_requested;
static int proxy_running;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void) reserved;
    java_vm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    (void) vm;
    (void) reserved;
    java_vm = NULL;
}

static jstring bytesToJstring(JNIEnv *env, const char *bytes, int length) {
    jchar *chars = malloc(((size_t) length + 1) * sizeof(jchar));
    if (chars == NULL) return NULL;
    int out = 0;
    for (int i = 0; i < length;) {
        const unsigned char c = (unsigned char) bytes[i];
        uint32_t code;
        int step;
        if (c < 0x80) {
            code = c;
            step = 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < length &&
                   ((unsigned char) bytes[i + 1] & 0xC0) == 0x80) {
            code = ((uint32_t)(c & 0x1F) << 6) |
                   ((uint32_t)((unsigned char) bytes[i + 1] & 0x3F));
            step = 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < length &&
                   ((unsigned char) bytes[i + 1] & 0xC0) == 0x80 &&
                   ((unsigned char) bytes[i + 2] & 0xC0) == 0x80) {
            code = ((uint32_t)(c & 0x0F) << 12) |
                   ((uint32_t)((unsigned char) bytes[i + 1] & 0x3F) << 6) |
                   ((uint32_t)((unsigned char) bytes[i + 2] & 0x3F));
            step = 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < length &&
                   ((unsigned char) bytes[i + 1] & 0xC0) == 0x80 &&
                   ((unsigned char) bytes[i + 2] & 0xC0) == 0x80 &&
                   ((unsigned char) bytes[i + 3] & 0xC0) == 0x80) {
            code = ((uint32_t)(c & 0x07) << 18) |
                   ((uint32_t)((unsigned char) bytes[i + 1] & 0x3F) << 12) |
                   ((uint32_t)((unsigned char) bytes[i + 2] & 0x3F) << 6) |
                   ((uint32_t)((unsigned char) bytes[i + 3] & 0x3F));
            step = 4;
        } else {
            code = 0xFFFD;
            step = 1;
        }
        if (code > 0xFFFF) {
            code -= 0x10000;
            chars[out++] = (jchar)(0xD800 + (code >> 10));
            chars[out++] = (jchar)(0xDC00 + (code & 0x3FF));
        } else {
            chars[out++] = (jchar) code;
        }
        i += step;
    }
    jstring result = (*env)->NewString(env, chars, out);
    free(chars);
    return result;
}

static void forward_log(int priority, const char *tag, const char *message, int length) {
    if (java_vm == NULL) return;
    JNIEnv *env = NULL;
    int attached = 0;
    jint state = (*java_vm)->GetEnv(java_vm, (void **) &env, JNI_VERSION_1_6);
    if (state == JNI_EDETACHED) {
        if ((*java_vm)->AttachCurrentThread(java_vm, &env, NULL) != JNI_OK) return;
        attached = 1;
    } else if (state != JNI_OK) {
        return;
    }

    pthread_mutex_lock(&log_mutex);
    jobject sink = (log_sink != NULL && log_method != NULL)
        ? (*env)->NewLocalRef(env, log_sink) : NULL;
    jmethodID method = log_method;
    pthread_mutex_unlock(&log_mutex);
    if (sink != NULL) {
        jstring java_tag = (*env)->NewStringUTF(env, tag != NULL ? tag : "proxy");
        jstring java_message = bytesToJstring(env, message, length);
        if (java_tag != NULL && java_message != NULL) {
            (*env)->CallVoidMethod(env, sink, method, (jint) priority, java_tag, java_message);
        }
        if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
        if (java_tag != NULL) (*env)->DeleteLocalRef(env, java_tag);
        if (java_message != NULL) (*env)->DeleteLocalRef(env, java_message);
        (*env)->DeleteLocalRef(env, sink);
    }
    if (attached) (*java_vm)->DetachCurrentThread(java_vm);
}

int __wrap___android_log_print(int priority, const char *tag, const char *format, ...) {
    char message[2048];
    va_list args;
    va_start(args, format);
    va_list log_args;
    va_copy(log_args, args);
    const int length = vsnprintf(message, sizeof(message), format, args);
    va_end(args);
    __android_log_vprint(priority, tag, format, log_args);
    va_end(log_args);
    if (length > 0 && tag != NULL && strcmp(tag, "proxy") == 0) {
        forward_log(priority, tag, message,
                    length < (int) sizeof(message) ? length : (int) sizeof(message) - 1);
    }
    return length;
}

JNIEXPORT void JNICALL
Java_com_heaventreat_obhod_proxy_ByeDpiEngine_setLogSink(
    JNIEnv *env, jclass clazz, jobject sink) {
    (void) clazz;
    jclass sink_class = NULL;
    jmethodID method = NULL;
    if (sink != NULL) {
        sink_class = (*env)->FindClass(env, "com/heaventreat/obhod/proxy/ByeDpiEngine$LogSink");
        if (sink_class == NULL) {
            (*env)->ExceptionClear(env);
            return;
        }
        if (!(*env)->IsInstanceOf(env, sink, sink_class)) {
            (*env)->DeleteLocalRef(env, sink_class);
            return;
        }
        method = (*env)->GetMethodID(
            env, sink_class, "onLog", "(ILjava/lang/String;Ljava/lang/String;)V");
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
            method = NULL;
        }
        (*env)->DeleteLocalRef(env, sink_class);
        if (method == NULL) return;
    }
    jobject new_sink = sink != NULL ? (*env)->NewGlobalRef(env, sink) : NULL;
    if (sink != NULL && new_sink == NULL) return;
    pthread_mutex_lock(&log_mutex);
    jobject old_sink = log_sink;
    log_sink = new_sink;
    log_method = method;
    pthread_mutex_unlock(&log_mutex);
    if (old_sink != NULL) (*env)->DeleteGlobalRef(env, old_sink);
}

static int take_server_fd_locked(void) {
    int fd = __atomic_load_n(&server_fd, __ATOMIC_ACQUIRE);
    if (fd < 0) return -1;
    if (__atomic_compare_exchange_n(&server_fd, &fd, -1, 0,
                                    __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) {
        return fd;
    }
    return -1;
}

JNIEXPORT jint JNICALL
Java_com_heaventreat_obhod_proxy_ByeDpiEngine_startProxy(
    JNIEnv *env, jclass clazz, jobjectArray java_args) {
    (void) clazz;
    if (java_args == NULL) return -1;

    const jsize argc = (*env)->GetArrayLength(env, java_args);
    if (argc < 0 || argc > 65535) return -1;
    char **argv = calloc((size_t) argc + 1, sizeof(char *));
    if (argv == NULL) return -1;

    for (jsize index = 0; index < argc; ++index) {
        jstring value = (jstring) (*env)->GetObjectArrayElement(env, java_args, index);
        if (value == NULL) goto cleanup;
        const char *utf = (*env)->GetStringUTFChars(env, value, NULL);
        if (utf == NULL) {
            if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
            (*env)->DeleteLocalRef(env, value);
            goto cleanup;
        }
        argv[index] = strdup(utf);
        (*env)->ReleaseStringUTFChars(env, value, utf);
        (*env)->DeleteLocalRef(env, value);
        if (argv[index] == NULL) goto cleanup;
    }

    pthread_mutex_lock(&proxy_mutex);
    if (proxy_running) {
        pthread_mutex_unlock(&proxy_mutex);
        goto cleanup_busy;
    }
    atomic_store(&stop_requested, 0);
    proxy_running = 1;
    __atomic_store_n(&server_fd, -1, __ATOMIC_RELEASE);
    pthread_mutex_unlock(&proxy_mutex);

    const int result = main((int) argc, argv);
    for (jsize index = 0; index < argc; ++index) free(argv[index]);
    free(argv);

    pthread_mutex_lock(&proxy_mutex);
    proxy_running = 0;
    __atomic_store_n(&server_fd, -1, __ATOMIC_RELEASE);
    atomic_store(&stop_requested, 0);
    pthread_cond_broadcast(&proxy_done);
    pthread_mutex_unlock(&proxy_mutex);
    return result;

cleanup_busy:
    for (jsize index = 0; index < argc; ++index) free(argv[index]);
    free(argv);
    return -2;

cleanup:
    for (jsize index = 0; index < argc; ++index) free(argv[index]);
    free(argv);
    return -1;
}

JNIEXPORT jint JNICALL
Java_com_heaventreat_obhod_proxy_ByeDpiEngine_stopProxy(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    struct timespec deadline;
    clock_gettime(CLOCK_REALTIME, &deadline);
    deadline.tv_sec += 2;

    pthread_mutex_lock(&proxy_mutex);
    if (!proxy_running) {
        pthread_mutex_unlock(&proxy_mutex);
        return 0;
    }
    atomic_store(&stop_requested, 1);
    int fd = take_server_fd_locked();
    pthread_mutex_unlock(&proxy_mutex);
    if (fd >= 0) shutdown(fd, SHUT_RDWR);

    pthread_mutex_lock(&proxy_mutex);
    for (;;) {
        if (!proxy_running) {
            pthread_mutex_unlock(&proxy_mutex);
            return 0;
        }
        if (atomic_load(&stop_requested) == 0) atomic_store(&stop_requested, 1);
        fd = take_server_fd_locked();
        if (fd >= 0) {
            pthread_mutex_unlock(&proxy_mutex);
            shutdown(fd, SHUT_RDWR);
            pthread_mutex_lock(&proxy_mutex);
            continue;
        }
        struct timespec now;
        clock_gettime(CLOCK_REALTIME, &now);
        if (now.tv_sec > deadline.tv_sec ||
                (now.tv_sec == deadline.tv_sec && now.tv_nsec >= deadline.tv_nsec)) {
            pthread_mutex_unlock(&proxy_mutex);
            return -1;
        }
        struct timespec slice = now;
        slice.tv_nsec += 10 * 1000 * 1000;
        if (slice.tv_nsec >= 1000 * 1000 * 1000) {
            slice.tv_sec += 1;
            slice.tv_nsec -= 1000 * 1000 * 1000;
        }
        if (slice.tv_sec > deadline.tv_sec ||
                (slice.tv_sec == deadline.tv_sec && slice.tv_nsec > deadline.tv_nsec)) {
            slice = deadline;
        }
        const int rc = pthread_cond_timedwait(&proxy_done, &proxy_mutex, &slice);
        if (rc == ETIMEDOUT && slice.tv_sec == deadline.tv_sec &&
                slice.tv_nsec == deadline.tv_nsec) {
            if (!proxy_running) {
                pthread_mutex_unlock(&proxy_mutex);
                return 0;
            }
            pthread_mutex_unlock(&proxy_mutex);
            return -1;
        }
    }
}
