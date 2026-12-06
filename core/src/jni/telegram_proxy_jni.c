#include <dlfcn.h>
#include <jni.h>
#include <pthread.h>
#include <stdlib.h>

typedef int (*start_proxy_fn)(const char *, int, const char *, const char *, int);
typedef int (*stop_proxy_fn)(void);
typedef void (*set_pool_size_fn)(int);
typedef void (*set_cache_dir_fn)(const char *);

static pthread_mutex_t load_mutex = PTHREAD_MUTEX_INITIALIZER;
static void *proxy_library;
static start_proxy_fn proxy_start;
static stop_proxy_fn proxy_stop;
static set_pool_size_fn proxy_set_pool_size;
static set_cache_dir_fn proxy_set_cache_dir;

static int ensure_loaded(void) {
    pthread_mutex_lock(&load_mutex);
    if (proxy_library == NULL) {
        void *library = dlopen("libtgwsproxy.so", RTLD_NOW | RTLD_LOCAL);
        if (library != NULL) {
            start_proxy_fn start = (start_proxy_fn) dlsym(library, "StartProxy");
            stop_proxy_fn stop = (stop_proxy_fn) dlsym(library, "StopProxy");
            set_pool_size_fn pool = (set_pool_size_fn) dlsym(library, "SetPoolSize");
            set_cache_dir_fn cache = (set_cache_dir_fn) dlsym(library, "SetCfProxyCacheDir");
            if (start != NULL && stop != NULL && pool != NULL && cache != NULL) {
                proxy_start = start;
                proxy_stop = stop;
                proxy_set_pool_size = pool;
                proxy_set_cache_dir = cache;
                proxy_library = library;
            } else {
                dlclose(library);
            }
        }
    }
    const int loaded = proxy_library != NULL;
    pthread_mutex_unlock(&load_mutex);
    return loaded;
}

JNIEXPORT jint JNICALL
Java_com_heaventreat_obhod_proxy_NativeTelegramProxy_nativeStart(
    JNIEnv *env, jclass clazz, jstring host, jint port,
    jstring secret, jstring cache_dir) {
    (void) clazz;
    if (!ensure_loaded()) return -1;

    const char *host_chars = (*env)->GetStringUTFChars(env, host, NULL);
    if (host_chars == NULL) return -1;
    const char *secret_chars = (*env)->GetStringUTFChars(env, secret, NULL);
    if (secret_chars == NULL) {
        (*env)->ReleaseStringUTFChars(env, host, host_chars);
        return -1;
    }
    const char *cache_chars = cache_dir != NULL
        ? (*env)->GetStringUTFChars(env, cache_dir, NULL) : "";
    if (cache_chars == NULL) {
        (*env)->ReleaseStringUTFChars(env, secret, secret_chars);
        (*env)->ReleaseStringUTFChars(env, host, host_chars);
        return -1;
    }

    proxy_set_pool_size(4);
    proxy_set_cache_dir(cache_chars);
    const jint result = (jint) proxy_start(
        host_chars, (int) port, "", secret_chars, 1);

    if (cache_dir != NULL) (*env)->ReleaseStringUTFChars(env, cache_dir, cache_chars);
    (*env)->ReleaseStringUTFChars(env, secret, secret_chars);
    (*env)->ReleaseStringUTFChars(env, host, host_chars);
    return result;
}

JNIEXPORT jint JNICALL
Java_com_heaventreat_obhod_proxy_NativeTelegramProxy_nativeStop(
    JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    if (!ensure_loaded()) return -1;
    return (jint) proxy_stop();
}
