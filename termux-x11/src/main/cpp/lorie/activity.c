#include <stdio.h>
#include <stdlib.h>
#include <stdbool.h>
#include <unistd.h>
#include <string.h>
#include <pthread.h>
#include <sys/ioctl.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/mman.h>
#include <errno.h>
#include <jni.h>
#include <android/looper.h>
#include <wchar.h>
#include <linux/in.h>
#include <arpa/inet.h>
#include <poll.h>
#include <sys/eventfd.h>
#include "lorie.h"
#include "vulkan_broker.h"
#include "vortek_backend.h"
#include "waylandRenderServer.h"
#include "event_channel.h"
#include "../../../../../termux-render/src/main/cpp/include/xserver_io.h"
#include "../../../../../termux-render/src/main/cpp/include/shared_memory.h"
#include <sys/stat.h>

#pragma clang diagnostic ignored "-Wunknown-pragmas"
#pragma ide diagnostic ignored "cppcoreguidelines-narrowing-conversions"
#pragma ide diagnostic ignored "ConstantFunctionResult"
#define log(prio, ...) __android_log_print(ANDROID_LOG_ ## prio, "LorieNative", __VA_ARGS__)

extern volatile int conn_fd; // The only variable from shared with X server code.
bool lorieDebugEnabled = false;

struct {
    jclass self;
    jmethodID getInstance, clientConnectedStateChanged, resetIme, onRenderConnectionChanged, dispatchServerEvent;
} LorieViewRuntimeRegistry = {0};

struct {
    jclass self;
    jmethodID forName;
    jmethodID decode;
} Charset = {0};

struct {
    jclass self;
    jmethodID toString;
} CharBuffer = {0};

JNIEnv *guienv = NULL; // Must be used only in GUI thread.
jobject globalThiz = NULL;

static jclass FindClassOrDie(JNIEnv *env, const char* name) {
    jclass clazz = (*env)->FindClass(env, name);
    if (!clazz) {
        char buffer[1024] = {0};
        sprintf(buffer, "class %s not found", name);
        log(ERROR, "%s", buffer);
        (*env)->FatalError(env, buffer);
        return NULL;
    }

    return (*env)->NewGlobalRef(env, clazz);
}

static jclass FindMethodOrDie(JNIEnv *env, jclass clazz, const char* name, const char* signature, jboolean isStatic) {
    __typeof__((*env)->GetMethodID) getMethodID = isStatic ? (*env)->GetStaticMethodID : (*env)->GetMethodID;
    jmethodID method = getMethodID(env, clazz, name, signature);
    if (!method) {
        char buffer[1024] = {0};
        sprintf(buffer, "method %s %s not found", name, signature);
        log(ERROR, "%s", buffer);
        (*env)->FatalError(env, buffer);
        return NULL;
    }

    return method;
}

static jboolean requestConnection(__unused JNIEnv *env, __unused jclass clazz) {
#define check(cond, fmt, ...) if ((cond)) do { __android_log_print(ANDROID_LOG_ERROR, "requestConnection", fmt, ## __VA_ARGS__); goto end; } while (0)
    bool sent = JNI_FALSE;
    // We do not want to block GUI thread for a long time so we will set timeout to 20 msec.
    struct sockaddr_in server = { .sin_family = AF_INET, .sin_port = htons(PORT), .sin_addr.s_addr = inet_addr("127.0.0.1") };
    int so_error, sock = socket(AF_INET, SOCK_STREAM, 0);
    check(sock < 0, "Could not create socket: %s", strerror(errno));
    check(fcntl(sock, F_SETFL, O_NONBLOCK) < 0, "failed to set socket non-block: %s", strerror(errno));
    int r = connect(sock, (struct sockaddr *)&server, sizeof(server));
    check(r < 0 && errno != EINPROGRESS, "failed to connect socket: %s", strerror(errno));
    if (r < 0 && errno == EINPROGRESS) {
        // Connection is in progress; use poll to wait for it
        struct pollfd pfd = { .fd = sock, .events = POLLOUT };
        r = poll(&pfd, 1, 20);  // timeout set to 50ms
        if (!r) goto end;
        // check(!r, "Connection timed out after 20ms."); // We do not want to flood logcat with this message
        check(r < 0, "poll failed: %s", strerror(errno));
        socklen_t len = sizeof(so_error);
        check(getsockopt(sock, SOL_SOCKET, SO_ERROR, &so_error, &len) < 0, "getsockopt failed: %s", strerror(errno));
        if (so_error == ECONNREFUSED) goto end; // Regular situation which happens often if server is not started. No need to spam logcat with this.
        check(so_error != 0, "Connection failed: %s", strerror(so_error));

        check(write(sock, MAGIC, sizeof(MAGIC)) < 0, "failed to send message: %s", strerror(errno));
        sent = JNI_TRUE;
        goto end;
    }

    check(1, "something went wrong: %s, %s", strerror(errno), strerror(r));

    end: if (sock >= 0) close(sock);
    return sent;
#undef errorReturn
}

static bool writeWakeupFd(int fd, void *context) { return ancil_send_fd(fd, *(int *)context) >= 0; }
static void releaseWakeupFd(void *context) { close(*(int *)context); free(context); }
static void connect_(__unused JNIEnv* env, __unused jobject cls, jint fd);
static LorieEventChannel *embeddedSender;
static pthread_mutex_t embeddedSenderLock = PTHREAD_MUTEX_INITIALIZER;
typedef struct {
    int fd, notification;
    pthread_t thread;
    JavaVM *vm;
    JNIEnv *env; /* Set and used exclusively on the reader thread. */
    uint64_t generation;
} EmbeddedInput;
static EmbeddedInput *embeddedInput;
static uint64_t eventGeneration, embeddedGeneration;
static void stopEmbeddedInput(void) {
    if (!embeddedInput) return;
    ALooper_removeFd(ALooper_forThread(), embeddedInput->notification);
    shutdown(embeddedInput->fd, SHUT_RDWR);
    pthread_join(embeddedInput->thread, NULL);
    close(embeddedInput->fd); close(embeddedInput->notification);
    free(embeddedInput); embeddedInput = NULL;
}

uint64_t lorieEventGeneration(void) { return __atomic_load_n(&eventGeneration, __ATOMIC_ACQUIRE); }
uint64_t lorieAdvanceEventGeneration(void) { return __atomic_add_fetch(&eventGeneration, 1, __ATOMIC_ACQ_REL); }
static jlong serverEventGeneration(__unused JNIEnv *env, __unused jclass cls) {
    return (jlong)lorieEventGeneration();
}

void lorieDispatchServerEvent(JNIEnv *env, const lorieEvent *event,
                              const void *payload, uint64_t generation) {
    if (!env || generation != lorieEventGeneration()) return;
    int kind = event->type == EVENT_CLIPBOARD_SEND ? 0
        : event->type == EVENT_CLIPBOARD_REQUEST ? 1 : 2;
    jbyteArray bytes = NULL;
    if (kind == 0) {
        bytes = (*env)->NewByteArray(env, event->clipboardSend.count);
        if (!bytes) { (*env)->ExceptionClear(env); return; }
        if (event->clipboardSend.count)
            (*env)->SetByteArrayRegion(env, bytes, 0, event->clipboardSend.count, payload);
    }
    (*env)->CallStaticVoidMethod(env, LorieViewRuntimeRegistry.self,
        LorieViewRuntimeRegistry.dispatchServerEvent, kind, bytes, (jlong)generation);
    if (bytes) (*env)->DeleteLocalRef(env, bytes);
    if ((*env)->ExceptionCheck(env)) { (*env)->ExceptionDescribe(env); (*env)->ExceptionClear(env); }
}

bool lorieSendEventToActiveConnection(const lorieEvent *event, const void *payload, size_t size) {
    pthread_mutex_lock(&embeddedSenderLock);
    bool embedded = embeddedSender != NULL;
    bool sent = embedded && lorieChannelSend(embeddedSender, event, payload, size);
    pthread_mutex_unlock(&embeddedSenderLock);
    return embedded ? sent : waylandRenderSendEvent(event, payload, size);
}

static void nativeInit(JNIEnv *env, jobject thiz) {
    JavaVM* vm;
    if (!Charset.self) {
        // Init clipboard-related JNI stuff
        Charset.self = FindClassOrDie(env, "java/nio/charset/Charset");
        Charset.forName = FindMethodOrDie(env, Charset.self, "forName", "(Ljava/lang/String;)Ljava/nio/charset/Charset;", JNI_TRUE);
        Charset.decode = FindMethodOrDie(env, Charset.self, "decode", "(Ljava/nio/ByteBuffer;)Ljava/nio/CharBuffer;", JNI_FALSE);

        CharBuffer.self = FindClassOrDie(env,  "java/nio/CharBuffer");
        CharBuffer.toString = FindMethodOrDie(env, CharBuffer.self, "toString", "()Ljava/lang/String;", JNI_FALSE);

        LorieViewRuntimeRegistry.self = FindClassOrDie(env,  "com/termux/x11/LorieViewRuntimeRegistry");
        LorieViewRuntimeRegistry.dispatchServerEvent = FindMethodOrDie(env, LorieViewRuntimeRegistry.self, "dispatchServerEvent", "(I[BJ)V", JNI_TRUE);
        LorieViewRuntimeRegistry.getInstance = FindMethodOrDie(env, LorieViewRuntimeRegistry.self, "getInstance", "()Lcom/termux/x11/LorieViewRuntimeRegistry;", JNI_TRUE);
        LorieViewRuntimeRegistry.clientConnectedStateChanged = FindMethodOrDie(env, LorieViewRuntimeRegistry.self, "clientConnectedStateChanged", "()V", JNI_FALSE);
        LorieViewRuntimeRegistry.resetIme = FindMethodOrDie(env, (*env)->GetObjectClass(env, thiz), "resetIme", "()V", JNI_FALSE);
        LorieViewRuntimeRegistry.onRenderConnectionChanged = FindMethodOrDie(env, LorieViewRuntimeRegistry.self, "onRenderConnectionChanged", "()V", JNI_FALSE);
    }

    (void)vortekBackendInitialize(env);
    rendererInit(env);

    (*env)->GetJavaVM(env, &vm);
    (*vm)->AttachCurrentThread(vm, &guienv, NULL);
    if (globalThiz) (*guienv)->DeleteGlobalRef(guienv, globalThiz);
    globalThiz = (*guienv)->NewGlobalRef(env, thiz);
    connect_(NULL, NULL, -1);

    waylandRenderInit(vm);
}

static bool embeddedEvent(void *context, const lorieEvent *event, const void *payload) {
    EmbeddedInput *input = context;
    int fd = input->fd;
    if (input->generation != lorieEventGeneration()) return false;
    switch (event->type) {
        case EVENT_CLIPBOARD_SEND:
        case EVENT_CLIPBOARD_REQUEST:
        case EVENT_WINDOW_FOCUS_CHANGED:
            lorieDispatchServerEvent(input->env, event, payload, input->generation);
            break;
        case EVENT_SHARED_SERVER_STATE: {
            int stateFd = ancil_recv_fd(fd);
            if (stateFd < 0) return false;
            size_t size = lorieSharedMemorySize(stateFd);
            bool valid = size == sizeof(struct lorie_shared_server_state);
            void *state = valid ? mmap(NULL, sizeof(struct lorie_shared_server_state),
                PROT_READ | PROT_WRITE, MAP_SHARED, stateFd, 0) : MAP_FAILED;
            int mapError = valid ? errno : EINVAL;
            close(stateFd);
            if (state == MAP_FAILED) {
                log(ERROR, "Embedded shared state rejected: stage=%s bytes=%zu expected=%zu errno=%d",
                    valid ? "mmap" : "size", size, sizeof(struct lorie_shared_server_state), mapError);
                return false;
            }
            rendererSetExternalBufferMode(false);
            rendererSetSharedState(state);
            break;
        }
        case EVENT_ADD_BUFFER: {
            LorieBuffer *buffer = NULL;
            LorieBuffer_recvHandleFromUnixSocket(fd, &buffer);
            if (!buffer) {
                log(ERROR, "Embedded shared buffer receive failed: errno=%d", errno);
                return false;
            }
            rendererAddBuffer(buffer);
            break;
        }
        case EVENT_REMOVE_BUFFER:
            rendererRemoveBuffer(event->removeBuffer.id);
            break;
        default:
            log(ERROR, "Embedded unexpected server event: type=%u", event->type);
            return false;
    }
    return true;
}

/* Handle/FD transfer APIs may wait for continuation bytes. Keep them, the
 * handshake and clipboard framing off the UI looper, even for the embedded peer. */
static void *readEmbeddedInput(void *context) {
    EmbeddedInput *input = context;
    LorieEventReader reader = {0};
    LorieProtocolHello hello;
    bool attached = (*input->vm)->AttachCurrentThread(input->vm, &input->env, NULL) == JNI_OK;
    bool ok = attached && lorieSocketTransfer(input->fd, &hello, sizeof(hello), false, 5000) &&
        lorieProtocolCompatible(&hello) && hello.role == LORIE_ROLE_XSERVER;
    if (!ok) log(ERROR, "Embedded XServer handshake failed or mismatched");
    while (ok) {
        struct pollfd p = {input->fd, POLLIN, 0};
        int result;
        do { result = poll(&p, 1, -1); } while (result < 0 && errno == EINTR);
        ok = result > 0 && !(p.revents & (POLLERR | POLLHUP | POLLNVAL));
        if (ok) ok = lorieEventReaderPump(input->fd, &reader, embeddedEvent, input);
    }
    lorieEventReaderReset(&reader);
    shutdown(input->fd, SHUT_RDWR);
    if (attached) (*input->vm)->DetachCurrentThread(input->vm);
    uint64_t signal = 1;
    (void)write(input->notification, &signal, sizeof(signal));
    return NULL;
}
static int xcallback(int fd, __unused int events, __unused void *data) {
    if (!embeddedInput || fd != embeddedInput->notification) return 0;
    connect_(NULL, NULL, -1);
    jobject instance = (*guienv)->CallStaticObjectMethod(guienv, LorieViewRuntimeRegistry.self,
        LorieViewRuntimeRegistry.getInstance);
    if (instance) {
        (*guienv)->CallVoidMethod(guienv, instance, LorieViewRuntimeRegistry.clientConnectedStateChanged);
        (*guienv)->DeleteLocalRef(guienv, instance);
    }
    return 0;
}

static void connect_(__unused JNIEnv* env, __unused jobject cls, jint fd) {
    if (fd >= 0 || conn_fd >= 0 || !waylandRenderConnected())
        embeddedGeneration = lorieAdvanceEventGeneration();
    pthread_mutex_lock(&embeddedSenderLock);
    LorieEventChannel *oldSender = embeddedSender; embeddedSender = NULL;
    pthread_mutex_unlock(&embeddedSenderLock);
    lorieChannelStop(oldSender);
    stopEmbeddedInput();
    if (conn_fd != -1) {
        close(conn_fd);
        if (!waylandRenderConnected()) {
            rendererSetSharedState(NULL);
            rendererRemoveAllBuffers();
        }
        log(DEBUG, "disconnected");
    }

    if ((conn_fd = fd) != -1) {
        pthread_mutex_lock(&embeddedSenderLock);
        embeddedSender = lorieChannelStart(dup(fd), NULL, NULL);
        pthread_mutex_unlock(&embeddedSenderLock);
        EmbeddedInput *input = calloc(1, sizeof(*input));
        if (input) {
            input->fd = dup(fd);
            input->notification = eventfd(0, EFD_CLOEXEC | EFD_NONBLOCK);
            input->generation = embeddedGeneration;
            (*guienv)->GetJavaVM(guienv, &input->vm);
            struct timeval timeout = { .tv_sec = 5 };
            setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
            setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
            if (input->fd >= 0 && input->notification >= 0 &&
                pthread_create(&input->thread, NULL, readEmbeddedInput, input) == 0) {
                embeddedInput = input;
                ALooper_addFd(ALooper_forThread(), input->notification, 0, ALOOPER_EVENT_INPUT, xcallback, NULL);
            } else {
                if (input->fd >= 0) close(input->fd);
                if (input->notification >= 0) close(input->notification);
                free(input);
            }
        }
        if (!embeddedInput) { connect_(NULL, NULL, -1); return; }

        LorieProtocolHello hello = lorieProtocolHello(LORIE_ROLE_RENDER_CLIENT, 0);
        lorieEvent helloBytes;
        memcpy(&helloBytes, &hello, sizeof(helloBytes));
        (void)lorieChannelSend(embeddedSender, &helloBytes, NULL, 0);
        // Give the X server our renderer wakeup cond var fd, resent on every reconnect.
        lorieEvent e = { .type = EVENT_RENDERER_WAKEUP_COND };
        int *wakeup = malloc(sizeof(*wakeup));
        if (wakeup) {
            *wakeup = dup(rendererGetWakeupCondFd());
            pthread_mutex_lock(&embeddedSenderLock);
            if (*wakeup >= 0) (void)lorieChannelSendJob(embeddedSender, &e, writeWakeupFd, releaseWakeupFd, wakeup);
            else free(wakeup);
            pthread_mutex_unlock(&embeddedSenderLock);
        }

        log(DEBUG, "XCB connection is successfull");
    }
}

static jboolean connected(__unused JNIEnv* env,__unused jclass clazz) {
    return conn_fd != -1 || waylandRenderConnected();
}

static jboolean xConnected(__unused JNIEnv* env,__unused jclass clazz) {
    return conn_fd != -1;
}

static jboolean vulkanBrokerNativeStart(JNIEnv *env, __unused jclass clazz, jstring socketPath) {
    if (!socketPath) return JNI_FALSE;
    const char *path = (*env)->GetStringUTFChars(env, socketPath, NULL);
    if (!path) return JNI_FALSE;
    bool started = vortekBackendInitialize(env) && vulkanBrokerStart(path);
    (*env)->ReleaseStringUTFChars(env, socketPath, path);
    return started ? JNI_TRUE : JNI_FALSE;
}

static void vulkanBrokerNativeStop(__unused JNIEnv *env, __unused jclass clazz) {
    vulkanBrokerStop();
}

static jboolean vulkanBrokerNativeIsRunning(__unused JNIEnv *env, __unused jclass clazz) {
    return vulkanBrokerIsRunning() ? JNI_TRUE : JNI_FALSE;
}

/* One main-thread/RPC round trip gives an atomic width/height snapshot. */
static jlong vortekGetWindowExtent(__unused JNIEnv *env, __unused jobject self, jint windowId) {
    uint32_t width = 0, height = 0;
    if (!vulkanBrokerGetWindowSize((uint32_t)windowId, &width, &height)) return 0;
    return (jlong)(((uint64_t)width << 32) | height);
}

static jlong vortekGetWindowHardwareBuffer(__unused JNIEnv *env, __unused jobject self,
                                           jint windowId, jboolean bgra8888) {
    AHardwareBuffer *buffer = NULL;
    uint32_t width = 0;
    uint32_t height = 0;
    if (!vulkanBrokerAcquireWindowBuffer((uint32_t) windowId, bgra8888 == JNI_TRUE,
                                         &buffer, &width, &height)) {
        return 0;
    }
    return (jlong) (uintptr_t) buffer;
}

static void vortekReleaseWindowHardwareBuffer(__unused JNIEnv *env, __unused jobject self,
                                              jlong buffer) {
    vulkanBrokerReleaseWindowBuffer((AHardwareBuffer *) (uintptr_t) buffer);
}

static jint vortekUpdateWindowContent(__unused JNIEnv *env, __unused jobject self, jint windowId,
                                      jlong buffer) {
    return vulkanBrokerNotifyWindowContent((uint32_t) windowId,
                                    (AHardwareBuffer *) (uintptr_t) buffer);
}

static jboolean killExternalServer(__unused JNIEnv *env, __unused jclass clazz, jint signal) {
    return waylandRenderKillExternalServer(signal);
}

static void startLogcat(JNIEnv *env, __unused jobject cls, jint fd) {
    log(DEBUG, "Starting logcat with output to given fd");

    switch(fork()) {
        case -1:
            log(ERROR, "fork: %s", strerror(errno));
            return;
        case 0:
            dup2(fd, 1);
            dup2(fd, 2);
            prctl(PR_SET_PDEATHSIG, SIGTERM);
            char buf[64] = {0};
            sprintf(buf, "--pid=%d", getppid());
            execl("/system/bin/logcat", "logcat", buf, NULL);
            log(ERROR, "exec logcat: %s", strerror(errno));
            (*env)->FatalError(env, "Exiting");
    }
}

static void setClipboardSyncEnabled(__unused JNIEnv *env, __unused jobject cls, jboolean enable, __unused jboolean ignored) {
    lorieEvent event = { .clipboardEnable = { .t = EVENT_CLIPBOARD_ENABLE, .enable = enable } };
    lorieSendEventToActiveConnection(&event, NULL, 0);
}
static void sendClipboardAnnounce(__unused JNIEnv *env, __unused jobject cls) {
    lorieEvent event = { .type = EVENT_CLIPBOARD_ANNOUNCE };
    lorieSendEventToActiveConnection(&event, NULL, 0);
}
static void sendClipboardEvent(JNIEnv *env, __unused jobject cls, jbyteArray text) {
    if (!text) return;
    jsize length = (*env)->GetArrayLength(env, text);
    if ((uint32_t)length > LORIE_CLIPBOARD_LIMIT) return;
    jbyte *bytes = (*env)->GetByteArrayElements(env, text, NULL);
    if (!bytes) return;
    lorieEvent event = { .clipboardSend = { .t = EVENT_CLIPBOARD_SEND, .count = length } };
    lorieSendEventToActiveConnection(&event, bytes, length);
    (*env)->ReleaseByteArrayElements(env, text, bytes, JNI_ABORT);
}

static void sendWindowChange(__unused JNIEnv* env, __unused jobject cls, jint width, jint height, jint framerate, jstring jname) {
    if (conn_fd != -1 || waylandRenderConnected()) {
        const char *name = (!jname || width <= 0 || height <= 0) ? NULL : (*env)->GetStringUTFChars(env, jname, JNI_FALSE);
        lorieEvent e = { .screenSize = { .t = EVENT_SCREEN_SIZE, .width = width, .height = height, .framerate = framerate, .name_size = (name ? strlen(name) : 0) } };
        lorieSendEventToActiveConnection(&e, name, e.screenSize.name_size);
        if (name)
            (*env)->ReleaseStringUTFChars(env, jname, name);
    }
}

static void sendMouseEvent(__unused JNIEnv* env, __unused jobject cls, jfloat x, jfloat y, jint which_button, jboolean button_down, jboolean relative) {
    if (conn_fd != -1 || waylandRenderConnected()) {
        if (which_button > 0)
            (*env)->CallVoidMethod(env, globalThiz, LorieViewRuntimeRegistry.resetIme);
        lorieEvent e = { .mouse = { .t = EVENT_MOUSE, .x = x, .y = y, .detail = which_button, .down = button_down, .relative = relative } };
        lorieSendEventToActiveConnection(&e, NULL, 0);
    }
}

static void sendTouchEvent(__unused JNIEnv* env, __unused jobject cls, jint action, jint id, jint x, jint y) {
    if ((conn_fd != -1 || waylandRenderConnected()) && action != -1) {
        lorieEvent e = { .touch = { .t = EVENT_TOUCH, .type = action, .id = id, .x = x, .y = y } };
        lorieSendEventToActiveConnection(&e, NULL, 0);
    }
}

static void sendStylusEvent(__unused JNIEnv *env, __unused jobject thiz, jfloat x, jfloat y,
                            jint pressure, jint tilt_x, jint tilt_y,
                            jint orientation, jint buttons, jboolean eraser, jboolean mouse, jboolean proximity) {
    if (conn_fd != -1 || waylandRenderConnected()) {
        (*env)->CallVoidMethod(env, globalThiz, LorieViewRuntimeRegistry.resetIme);
        lorieEvent e = { .stylus = { .t = EVENT_STYLUS, .x = x, .y = y, .pressure = max(0, min(pressure, 65535)), .tilt_x = max(-64, min(tilt_x, 63)), .tilt_y = max(-64, min(tilt_y, 63)), .orientation = max(-900, min(orientation, 899)), .buttons = buttons, .eraser = eraser, .mouse = mouse, .proximity = proximity } };
        lorieSendEventToActiveConnection(&e, NULL, 0);
    }
}

static void requestStylusEnabled(__unused JNIEnv *env, __unused jclass clazz, jboolean enabled) {
    if (conn_fd != -1 || waylandRenderConnected()) {
        lorieEvent e = { .stylusEnable = { .t = EVENT_STYLUS_ENABLE, .enable = enabled } };
        lorieSendEventToActiveConnection(&e, NULL, 0);
    }
}

static int activeKeycodeFormat(void) {
    if (conn_fd != -1)
        return LORIE_KEYCODE_XKB;

    return waylandRenderKeycodeFormat();
}

static int formatKeycode(int evdev_code, int format) {
    switch (format) {
    case LORIE_KEYCODE_EVDEV:
        return evdev_code;
    case LORIE_KEYCODE_XKB:
    default:
        return evdev_code + 8;
    }
}

static jboolean sendKeyEvent(__unused JNIEnv* env, __unused jobject cls, jint scan_code, jint key_code, jboolean key_down, jint a) {
    if (conn_fd != -1 || waylandRenderConnected()) {
        int code = (scan_code) ?: android_to_linux_keycode[key_code];
        int format = activeKeycodeFormat();
        int formatted_code = formatKeycode(code, format);
        log(DEBUG, "Sending key: %d (%d %d %d format=%d)", formatted_code, scan_code, key_code, key_down, format);
        lorieEvent e = { .key = { .t = EVENT_KEY, .key = formatted_code, .state = key_down } };
        lorieSendEventToActiveConnection(&e, NULL, 0);
    }

    return true;
}

static void sendTextEvent(JNIEnv *env, __unused jobject thiz, jbyteArray text) {
    if ((conn_fd != -1 || waylandRenderConnected()) && text) {
        jsize length = (*env)->GetArrayLength(env, text);
        jbyte *str = (*env)->GetByteArrayElements(env, text, NULL);
        if (!str) return;
        char *p = (char*) str;
        const char *end = p + length;
        mbstate_t mbstate = { 0 };
        if (!length) {
            (*env)->ReleaseByteArrayElements(env, text, str, JNI_ABORT);
            return;
        }

        /* JNI byte arrays are length-delimited, not NUL-terminated. */
        while (p < end) {
            wchar_t wc;
            size_t len = mbrtowc(&wc, p, (size_t)(end - p), &mbstate);

            if (len == (size_t)-1 || len == (size_t)-2) {
                log(ERROR, "Invalid UTF-8 sequence encountered");
                break;
            }

            if (len == 0)
                break;

            lorieEvent e = { .unicode = { .t = EVENT_UNICODE, .code = wc } };
            lorieSendEventToActiveConnection(&e, NULL, 0);
            p += len;
            if (p - (char*) str >= length)
                break;
            usleep(2500);
        }

        (*env)->ReleaseByteArrayElements(env, text, str, JNI_ABORT);
    }
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, __unused void *reserved) {
    JNIEnv* env;
    static JNINativeMethod methods[] = {
            {"nativeInit", "()V", (void *)&nativeInit},
            {"serverEventGeneration", "()J", (void *)&serverEventGeneration},
            {"surfaceChanged", "(Landroid/view/Surface;)V", (void *)&rendererSetWindow},
            {"setViewport", "(IIIIII)V", (void *)&rendererSetViewport},
            {"setRendererZoom", "(I)V", (void *)&rendererSetZoom},
            {"captureRootNative", "(IJJZLjava/util/concurrent/atomic/AtomicBoolean;)[I", (void *)&rendererCaptureRoot},
            {"rootGeometryNative", "(Z)[J", (void *)&rendererRootGeometry},
            {"getRenderedFrameCount", "()J", (void *)&rendererGetPresentedFrameCount},
            {"setFiltering", "(I)V", (void *)&rendererSetFiltering},
            {"connect", "(I)V", (void *)&connect_},
            {"connected", "()Z", (void *)&connected},
            {"xConnected", "()Z", (void *)&xConnected},
            {"killExternalServer", "(I)Z", (void *)&killExternalServer},
            {"startLogcat", "(I)V", (void *)&startLogcat},
            {"setClipboardSyncEnabled", "(ZZ)V", (void *)&setClipboardSyncEnabled},
            {"sendClipboardAnnounce", "()V", (void *)&sendClipboardAnnounce},
            {"sendClipboardEvent", "([B)V", (void *)&sendClipboardEvent},
            {"sendWindowChange", "(IIILjava/lang/String;)V", (void *)&sendWindowChange},
            {"sendMouseEvent", "(FFIZZ)V", (void *)&sendMouseEvent},
            {"sendTouchEvent", "(IIII)V", (void *)&sendTouchEvent},
            {"sendStylusEvent", "(FFIIIIIZZZ)V", (void *)&sendStylusEvent},
            {"requestStylusEnabled", "(Z)V", (void *)&requestStylusEnabled},
            {"sendKeyEvent", "(IIZI)Z", (void *)&sendKeyEvent},
            {"sendTextEvent", "([B)V", (void *)&sendTextEvent},
            {"requestConnection", "()Z", (void *)&requestConnection},
    };
    (*vm)->AttachCurrentThread(vm, &env, NULL);
    jclass cls = (*env)->FindClass(env, "com/termux/x11/LorieView");
    (*env)->RegisterNatives(env, cls, methods, sizeof(methods)/sizeof(methods[0]));

    static JNINativeMethod brokerMethods[] = {
            {"nativeStart", "(Ljava/lang/String;)Z", (void *)&vulkanBrokerNativeStart},
            {"nativeStop", "()V", (void *)&vulkanBrokerNativeStop},
            {"nativeIsRunning", "()Z", (void *)&vulkanBrokerNativeIsRunning},
    };
    jclass brokerClass = (*env)->FindClass(env, "com/termux/x11/VulkanBroker");
    (*env)->RegisterNatives(env, brokerClass, brokerMethods,
        sizeof(brokerMethods)/sizeof(brokerMethods[0]));

    static JNINativeMethod vortekMethods[] = {
            {"getWindowExtent", "(I)J", (void *)&vortekGetWindowExtent},
            {"getWindowHardwareBuffer", "(IZ)J", (void *)&vortekGetWindowHardwareBuffer},
            {"releaseWindowHardwareBuffer", "(J)V", (void *)&vortekReleaseWindowHardwareBuffer},
            {"updateWindowContent", "(IJ)I", (void *)&vortekUpdateWindowContent},
    };
    jclass vortekClass = (*env)->FindClass(env, "com/termux/x11/VortekServerCallbacks");
    (*env)->RegisterNatives(env, vortekClass, vortekMethods,
        sizeof(vortekMethods)/sizeof(vortekMethods[0]));

    return JNI_VERSION_1_6;
}


// It is needed to redirect stderr to logcat
static void* stderrToLogcatThread(__unused void* cookie) {
    FILE *fp;
    int p[2];
    size_t len;
    char *line = NULL;
    pipe(p);

    fp = fdopen(p[0], "r");

    dup2(p[1], 2);
    dup2(p[1], 1);
    while ((getline(&line, &len, fp)) != -1) {
        log(DEBUG, "%s%s", line, (line[len - 1] == '\n') ? "" : "\n");
    }

    return NULL;
}

extern char* __progname;
__attribute__((constructor)) static void init(void) {
    pthread_t t;
    if (!strcmp(__progname, "com.termux.x11"))
        pthread_create(&t, NULL, stderrToLogcatThread, NULL);
}
