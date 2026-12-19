#include <concord.h>
#include <jni.h>
#include <pthread.h>

namespace {
JavaVM *vm;
pthread_key_t nativeThread;
jmethodID deliver, closed, protect, resolveUid, resolvePackage;

// Core callbacks can arrive on a Rust worker or synchronously on a Java caller.
struct CallbackEnv {
    JNIEnv *env = nullptr;
    bool detachOnReturn = false;

    CallbackEnv() {
        if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) == JNI_EDETACHED) {
            if (vm->AttachCurrentThreadAsDaemon(&env, nullptr) != JNI_OK) {
                env = nullptr;
                return;
            }
            // Reuse the attachment for subsequent callbacks until this worker exits.
            detachOnReturn = pthread_setspecific(nativeThread, env) != 0;
        }
    }

    bool failed() const {
        if (!env->ExceptionCheck()) return false;
        env->ExceptionClear();
        return true;
    }

    ~CallbackEnv() {
        if (env) failed();
        if (detachOnReturn) vm->DetachCurrentThread();
    }
};

bool onMessage(void *context, const uint8_t *data, size_t len) {
    CallbackEnv call;
    auto env = call.env;
    if (!env || len > INT32_MAX) return false;
    auto bytes = env->NewByteArray(static_cast<jsize>(len));
    if (!bytes) return false;
    env->SetByteArrayRegion(bytes, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte *>(data));
    bool accepted = !call.failed() &&
        env->CallBooleanMethod(static_cast<jobject>(context), deliver, bytes);
    env->DeleteLocalRef(bytes);
    return !call.failed() && accepted;
}

void releaseReceiver(void *context) {
    CallbackEnv call;
    if (auto env = call.env) {
        auto receiver = static_cast<jobject>(context);
        env->CallVoidMethod(receiver, closed);
        env->DeleteGlobalRef(receiver);
    }
}

bool onProtect(void *context, int32_t fd) {
    CallbackEnv call;
    if (!call.env) return false;
    bool result = call.env->CallBooleanMethod(static_cast<jobject>(context), protect, fd);
    return !call.failed() && result;
}

int32_t onResolveUid(void *context, int32_t protocol, const char *source, const char *target) {
    CallbackEnv call;
    auto env = call.env;
    if (!env) return -1;
    // Concord formats both SocketAddr arguments as ASCII.
    auto from = env->NewStringUTF(source);
    if (!from) return -1;
    auto to = env->NewStringUTF(target);
    jint uid = to ? env->CallIntMethod(static_cast<jobject>(context), resolveUid, protocol, from, to) : -1;
    env->DeleteLocalRef(from);
    env->DeleteLocalRef(to);
    return call.failed() ? -1 : uid;
}

size_t onResolvePackage(void *context, int32_t uid, uint8_t *buffer, size_t capacity) {
    CallbackEnv call;
    auto env = call.env;
    if (!env) return 0;
    auto bytes = static_cast<jbyteArray>(
        env->CallObjectMethod(static_cast<jobject>(context), resolvePackage, uid));
    if (call.failed() || !bytes) return 0;
    auto len = env->GetArrayLength(bytes);
    if (len > 0 && static_cast<size_t>(len) <= capacity) {
        env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte *>(buffer));
    }
    env->DeleteLocalRef(bytes);
    return call.failed() ? 0 : len;
}

void releaseHost(void *context) {
    CallbackEnv call;
    if (call.env) call.env->DeleteGlobalRef(static_cast<jobject>(context));
}

jboolean start(JNIEnv *, jobject) {
    return concord_start(nullptr, nullptr) == 0;
}

jboolean setHost(JNIEnv *env, jobject, jobject host) {
    if (!host) return concord_set_platform_host(nullptr) == 0;
    auto ref = env->NewGlobalRef(host);
    if (!ref) return JNI_FALSE;
    ConcordPlatformHost callbacks{ref, onProtect, onResolveUid, onResolvePackage, releaseHost};
    // Both host and session refs belong to Concord until release, including on failure.
    return concord_set_platform_host(&callbacks) == 0;
}

jlong openSession(JNIEnv *env, jobject, jobject receiver) {
    auto ref = env->NewGlobalRef(receiver);
    return ref ? concord_open_callback(onMessage, ref, releaseReceiver) : 0;
}

jboolean send(JNIEnv *env, jobject, jlong session, jbyteArray bytes) {
    auto len = env->GetArrayLength(bytes);
    auto data = env->GetByteArrayElements(bytes, nullptr);
    if (!data) return JNI_FALSE;
    auto ok = concord_send(session, reinterpret_cast<const uint8_t *>(data), len);
    env->ReleaseByteArrayElements(bytes, data, JNI_ABORT);
    return ok != 0;
}

void closeSession(JNIEnv *, jobject, jlong session) {
    concord_close(session);
}

jlong adoptFd(JNIEnv *, jobject, jint fd) {
    return concord_adopt_fd(fd);
}
} // namespace

#define PACKAGE "com/github/kr328/clash/core/concord/"

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *javaVm, void *) {
    vm = javaVm;
    JNIEnv *env = nullptr;
    if (vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
    if (pthread_key_create(&nativeThread, [](void *) { vm->DetachCurrentThread(); }) != 0)
        return JNI_ERR;
    auto receiver = env->FindClass(PACKAGE "NativeReceiver");
    if (!receiver) return JNI_ERR;
    deliver = env->GetMethodID(receiver, "deliver", "([B)Z");
    if (!deliver) return JNI_ERR;
    closed = env->GetMethodID(receiver, "closed", "()V");
    if (!closed) return JNI_ERR;
    auto host = env->FindClass(PACKAGE "PlatformHost");
    if (!host) return JNI_ERR;
    protect = env->GetMethodID(host, "protect", "(I)Z");
    if (!protect) return JNI_ERR;
    resolveUid = env->GetMethodID(host, "resolveUid", "(ILjava/lang/String;Ljava/lang/String;)I");
    if (!resolveUid) return JNI_ERR;
    resolvePackage = env->GetMethodID(host, "resolvePackage", "(I)[B");
    if (!resolvePackage) return JNI_ERR;
    auto bridge = env->FindClass(PACKAGE "NativeBridge");
    if (!bridge) return JNI_ERR;
    const JNINativeMethod methods[] = {
        {"start", "()Z", reinterpret_cast<void *>(start)},
        {"setHost", "(L" PACKAGE "PlatformHost;)Z", reinterpret_cast<void *>(setHost)},
        {"open", "(L" PACKAGE "NativeReceiver;)J", reinterpret_cast<void *>(openSession)},
        {"send", "(J[B)Z", reinterpret_cast<void *>(send)},
        {"close", "(J)V", reinterpret_cast<void *>(closeSession)},
        {"adoptFd", "(I)J", reinterpret_cast<void *>(adoptFd)},
    };
    if (env->RegisterNatives(bridge, methods, sizeof(methods) / sizeof(methods[0])) != JNI_OK)
        return JNI_ERR;
    return JNI_VERSION_1_6;
}
