#include "external_window_provider.h"
#include "vulkan_broker.h"
#include "vortek_backend.h"
#include "../../../../../termux-render/src/main/cpp/include/xserver_io.h"
#include <android/log.h>
#include <stdatomic.h>
#include "../../../../../termux-render/src/main/cpp/include/vortek_perf.h"
#include <unistd.h>

#ifndef AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM
#define AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM 5
#endif

typedef struct RemoteBuffer {
    struct RemoteBuffer *next;
    AHardwareBuffer *buffer;
    uint64_t id;
    uint32_t window;
} RemoteBuffer;
static pthread_mutex_t rpcLock = PTHREAD_MUTEX_INITIALIZER;
static _Atomic int rpcFd = -1;
static uint64_t rpcSession, nextRequest;
static RemoteBuffer *buffers;
static pthread_t monitor;
static bool monitorStarted;
static _Atomic bool stopping;
static int controlSocket;
static void *watchConnection(void *unused) {
    (void)unused;
    struct pollfd fd = { atomic_load(&rpcFd), 0, 0 };
    int result;
    do { result = poll(&fd, 1, -1); } while (result < 0 && errno == EINTR);
    if (!atomic_load(&stopping)) shutdown(controlSocket, SHUT_RDWR);
    return NULL;
}

/* Called under rpcLock, never on the Android UI thread. A failed/late RPC
 * poisons the connection; it is never retried against a different session. */
static bool exchange(LorieWindowPacket *packet) {
    int fd = atomic_load(&rpcFd);
    if (fd < 0) { packet->status = -EPIPE; return false; }
    packet->magic = LORIE_WINDOW_RPC_MAGIC;
    packet->version = LORIE_WINDOW_RPC_VERSION;
    packet->session = rpcSession;
    packet->requestId = ++nextRequest;
    LorieWindowPacket response;
    struct iovec iov = { &response, sizeof(response) };
    struct msghdr message = { .msg_iov = &iov, .msg_iovlen = 1 };
    bool valid = lorieSocketTransfer(fd, packet, sizeof(*packet), true, LORIE_WINDOW_RPC_TIMEOUT_MS);
    struct pollfd pollFd = { fd, POLLIN, 0 };
    int ready = -1;
    if (valid) do { ready = poll(&pollFd, 1, LORIE_WINDOW_RPC_TIMEOUT_MS); } while (ready < 0 && errno == EINTR);
    ssize_t n = ready > 0 ? recvmsg(fd, &message, MSG_DONTWAIT) : -1;
    valid = valid && n == sizeof(response) && !(message.msg_flags & (MSG_TRUNC | MSG_CTRUNC)) &&
        lorieWindowPacketValid(&response) && response.session == rpcSession &&
        response.requestId == packet->requestId && response.operation == packet->operation;
    if (!valid) {
        __android_log_print(ANDROID_LOG_ERROR, "libxserver", "window RPC failed op=%u request=%llu: %s",
            packet->operation, (unsigned long long)packet->requestId, strerror(errno));
        packet->status = -EPIPE;
        shutdown(fd, SHUT_RDWR);
        return false;
    }
    *packet = response;
    return response.status == 0;
}
static bool remoteSize(uint32_t window, uint32_t *width, uint32_t *height) {
    pthread_mutex_lock(&rpcLock);
    LorieWindowPacket p = { .operation = LORIE_WINDOW_SIZE, .windowId = window };
    bool ok = exchange(&p);
    if (ok) { *width = p.width; *height = p.height; }
    pthread_mutex_unlock(&rpcLock);
    return ok;
}
static bool remoteAcquire(uint32_t window, bool bgra, AHardwareBuffer **buffer,
                          uint32_t *width, uint32_t *height) {
    RemoteBuffer *record = calloc(1, sizeof(*record));
    if (!record) return false;
    pthread_mutex_lock(&rpcLock);
    LorieWindowPacket p = { .operation = LORIE_WINDOW_CREATE, .windowId = window,
        .format = bgra ? AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM : AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM };
    bool ok = exchange(&p);
    int fd = atomic_load(&rpcFd);
    AHardwareBuffer *ahb = NULL;
    if (ok) {
        struct pollfd pollFd = { fd, POLLIN, 0 };
        int ready;
        do { ready = poll(&pollFd, 1, LORIE_WINDOW_RPC_TIMEOUT_MS); } while (ready < 0 && errno == EINTR);
        ok = ready > 0 && AHardwareBuffer_recvHandleFromUnixSocket(fd, &ahb) == 0 && ahb;
        if (!ok) shutdown(fd, SHUT_RDWR);
    }
    if (ok) {
        AHardwareBuffer_Desc desc;
        AHardwareBuffer_describe(ahb, &desc);
        ok = p.bufferId && desc.width == p.width && desc.height == p.height &&
             desc.format == p.format && p.windowId == window;
    }
    if (ok) {
        record->id = p.bufferId; record->window = window; record->buffer = ahb;
        record->next = buffers; buffers = record;
        *buffer = ahb; *width = p.width; *height = p.height;
    } else {
        if (ahb) AHardwareBuffer_release(ahb);
        if (fd >= 0) shutdown(fd, SHUT_RDWR);
        free(record);
    }
    pthread_mutex_unlock(&rpcLock);
    return ok;
}
static void remoteRelease(AHardwareBuffer *buffer) {
    pthread_mutex_lock(&rpcLock);
    RemoteBuffer **cursor = &buffers;
    while (*cursor && (*cursor)->buffer != buffer) cursor = &(*cursor)->next;
    if (*cursor) {
        RemoteBuffer *record = *cursor;
        LorieWindowPacket p = { .operation = LORIE_WINDOW_RELEASE,
            .bufferId = record->id, .windowId = record->window };
        (void)exchange(&p);
        *cursor = record->next;
        AHardwareBuffer_release(record->buffer);
        free(record);
    }
    pthread_mutex_unlock(&rpcLock);
}
static int remotePresent(uint32_t window, AHardwareBuffer *buffer) {
    int result;
    static _Thread_local LoriePerf perf = { .stage = "present-rpc" };
    uint64_t start = loriePerfBegin(&perf);
    pthread_mutex_lock(&rpcLock);
    result = atomic_load(&rpcFd) >= 0 ? -ENOENT : -EPIPE;
    RemoteBuffer *record = buffers;
    while (record && (record->buffer != buffer || record->window != window)) record = record->next;
    if (record) {
        LorieWindowPacket p = { .operation = LORIE_WINDOW_PRESENT,
            .bufferId = record->id, .windowId = window };
        (void)exchange(&p);
        result = p.status;
    }
    pthread_mutex_unlock(&rpcLock);
    loriePerfEnd(&perf, start, result < 0 && result != -EAGAIN);
    return result;
}
static const LorieWindowProvider provider = { remoteAcquire, remoteSize, remoteRelease, remotePresent };

bool lorieExternalWindowsStart(int fd, uint64_t session, int controlFd) {
    if (atomic_load(&rpcFd) >= 0) { close(fd); return false; }
    struct timeval timeout = { .tv_sec = 5 };
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout));
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    pthread_mutex_lock(&rpcLock);
    atomic_store(&rpcFd, fd); rpcSession = session; nextRequest = 0;
    LorieWindowPacket p = { .operation = LORIE_WINDOW_PROBE };
    bool ok = exchange(&p);
    pthread_mutex_unlock(&rpcLock);
    if (ok) {
        atomic_store(&stopping, false);
        controlSocket = controlFd;
        monitorStarted = pthread_create(&monitor, NULL, watchConnection, NULL) == 0;
        ok = monitorStarted;
    }
    if (ok) ok = vortekBackendIsReady() && vulkanBrokerSetWindowProvider(&provider) &&
                 vulkanBrokerStart("/data/data/com.termux/files/usr/tmp/.vortek/V0");
    if (!ok) lorieExternalWindowsStop();
    return ok;
}
void lorieExternalWindowsStop(void) {
    int fd = atomic_load(&rpcFd);
    if (fd < 0) return; /* Never stop the embedded server's broker. */
    atomic_store(&stopping, true);
    shutdown(fd, SHUT_RDWR); /* Wake exchange before waiting for broker clients. */
    if (monitorStarted) { pthread_join(monitor, NULL); monitorStarted = false; }
    vulkanBrokerStop();
    (void)vulkanBrokerSetWindowProvider(NULL);
    pthread_mutex_lock(&rpcLock);
    atomic_store(&rpcFd, -1);
    close(fd);
    while (buffers) {
        RemoteBuffer *record = buffers; buffers = record->next;
        AHardwareBuffer_release(record->buffer); free(record);
    }
    rpcSession = 0;
    pthread_mutex_unlock(&rpcLock);
}
