#pragma once
/* One wire contract for the embedded server, libxserver and termux-render.
 * Export this exact header with component sources. Never edit a generated copy. */
#include <stdint.h>
#include <stddef.h>
#include <stdbool.h>
#include <pthread.h>
#include <sys/types.h>

typedef enum {
    EVENT_UNKNOWN = 0,
    EVENT_SHARED_SERVER_STATE,
    EVENT_ADD_BUFFER,
    EVENT_REMOVE_BUFFER,
    EVENT_SCREEN_SIZE,
    EVENT_TOUCH,
    EVENT_MOUSE,
    EVENT_KEY,
    EVENT_STYLUS,
    EVENT_STYLUS_ENABLE,
    EVENT_UNICODE,
    EVENT_CLIPBOARD_ENABLE,
    EVENT_CLIPBOARD_ANNOUNCE,
    EVENT_CLIPBOARD_REQUEST,
    EVENT_CLIPBOARD_SEND,
    EVENT_WINDOW_FOCUS_CHANGED,
    EVENT_APPLY_SERVER_STATE,
    EVENT_APPLY_BUFFER,
    EVENT_APPLY_EVENT_FD,
    EVENT_SHARED_EVENT_FD,
    EVENT_SERVER_VERIFY_SUCCEED,
    EVENT_CLIENT_VERIFY_SUCCEED,
    EVENT_STOP_RENDER,
    EVENT_RENDERER_WAKEUP_COND,
    EVENT_GPU_COPY_DONE,
    EVENT_ROOT_SNAPSHOT,
} eventType;

typedef enum {
    LORIE_KEYCODE_XKB = 0,
    LORIE_KEYCODE_EVDEV = 1,
} lorieKeycodeFormat;

typedef union {
    uint64_t wire[4];
    uint8_t type;
    struct {
        uint8_t t;
        uint16_t width, height, framerate;
        uint32_t name_size;
        uint32_t reserved_size;
        uint64_t reserved_name;
        uint8_t format;
        uint8_t type;
        uint8_t keycode_format;
    } screenSize;
    struct {
        uint8_t t;
        uint64_t id;
    } removeBuffer;
    struct {
        uint8_t t;
        uint16_t type, id, x, y;
    } touch;
    struct {
        uint8_t t;
        float x, y;
        uint8_t detail, down, relative;
    } mouse;
    struct {
        uint8_t t;
        uint16_t key;
        uint8_t state;
    } key;
    struct {
        uint8_t t;
        float x, y;
        uint16_t pressure;
        int8_t tilt_x, tilt_y;
        int16_t orientation;
        uint8_t buttons, eraser, mouse, proximity;
    } stylus;
    struct {
        uint8_t t, enable;
    } stylusEnable;
    struct {
        uint8_t t;
        uint32_t code;
    } unicode;
    struct { uint8_t t; uint64_t serial; } rootSnapshot;
    struct {
        uint8_t t;
        uint8_t enable;
    } clipboardEnable;
    struct {
        uint8_t t;
        uint32_t count;
    } clipboardSend;
} lorieEvent;

typedef struct { int16_t x1, y1, x2, y2; } LorieGpuCopyRect;

#define LORIE_GPU_COPY_MAX_RECTS 16
#define LORIE_GPU_COPY_QUEUE_CAPACITY 8

typedef enum {
    LORIE_GPU_COPY_XORG_PIXELS,
    LORIE_GPU_COPY_VULKAN_COLORS,
} LorieGpuCopySource;

typedef struct {
    uint64_t serial;
    uint64_t srcBufferId;
    uint64_t dstBufferId;
    int16_t xOff, yOff;
    uint16_t numRects;
    // Content convention, independent of the source AHardwareBuffer's storage format.
    uint8_t sourceEncoding;
    LorieGpuCopyRect rects[LORIE_GPU_COPY_MAX_RECTS];
} LorieGpuCopyEntry;

struct lorie_shared_server_state {
    /*
     * Renderer and X server are separated into 2 different processes.
     * Root window and cursor content and properties are shared across these 2 processes.
     * Reading/drawing root window in renderer the same time X server writes it can cause
     * tearing, texture garbling and other visual artifacts so we should block X server while we are drawing.
     */
    pthread_mutex_t lock; // initialized at X server side.
    pid_t lockingPid;

    /*
     * Single-producer (X server, present_execute_copy)/single-consumer (renderer) ring buffer
     * of deferred GPU copies to be applied to the root window texture before it is drawn to screen.
     * X server only ever advances writeIndex, renderer only ever advances readIndex and completedSerial.
     */
    struct {
        volatile uint32_t writeIndex;
        volatile uint32_t readIndex;
        volatile uint64_t completedSerial;
        LorieGpuCopyEntry entries[LORIE_GPU_COPY_QUEUE_CAPACITY];
    } gpuCopyQueue;

    /* Authoritative root geometry. Only actual X11 resolution changes advance generation.
     * Snapshot publication is a same-connection server-main-thread barrier; it does not
     * acknowledge that a client application has handled earlier input. Protected by lock. */
    struct { uint32_t width, height; uint64_t generation, sequence; } rootGeometry;
    struct { uint64_t serial, completedSerial, bufferId, generation; uint32_t width, height; } rootSnapshot;

    /* ID of root window texture to be drawn. */
    uint64_t rootWindowTextureID;

    /* A signal to renderer to update root window texture content from shared fragment if needed */
    volatile uint8_t drawRequested;

    /* We should avoid triggering renderer if there is no output surface */
    volatile uint8_t surfaceAvailable;

    /*
     * We do not want to block the X server for an extended period; ideally, we would avoid blocking it at all.
     * However, if we don’t block the X server, it will overwrite root window memory fragment, causing tearing or frame distortion.
     * On some devices, there is no way to make EGL/GLES2 render a frame without calling eglSwapBuffers;
     * calls like glFinish, eglWaitGL, and eglWaitClient have no effect.
     * The only way to force EGL to render a frame and flush the command queue is by invoking eglSwapBuffers.
     * But eglSwapBuffers will not return until Android actually displays the frame.
     * Since we want to proceed as quickly as possible, waiting for the frame to be shown is not acceptable.
     *
     * Therefore, we set eglSwapInterval(dpy, 1), so that eglSwapBuffers does not block until the frame is displayed.
     * Even then, we do not want to waste GPU resources rendering more than one full-screen quad per vsync,
     * because that would spend GPU time on a frame that will never be shown.
     * To handle this, we use a waitForNextFrame flag, which we set after a successful render and clear from the AChoreographer’s frame callback.
     */
    volatile uint8_t waitForNextFrame;

    /* Needed to show FPS counter in logcat */
    volatile int renderedFrames;

    struct {
        // We should not allow updating cursor content the same time renderer draws it.
        // locking the mutex protecting the root window can cause waiting for the frame to be drawn which is unacceptable
        pthread_mutex_t lock; // initialized at X server side.
        pid_t lockingPid;
        uint32_t x, y, xhot, yhot, width, height;
        uint32_t bits[512*512]; // 1 megabyte should be enough for any cursor up to 512x512
        // Signals to renderer to update cursor's texture or its coordinates
        volatile uint8_t updated, moved;
    } cursor;
};


#define LORIE_PROTOCOL_MAGIC UINT32_C(0x3353584c) /* LXS3 */
#define LORIE_PROTOCOL_VERSION 3u
#define LORIE_CLIPBOARD_LIMIT (16u * 1024u * 1024u)
#define LORIE_SCREEN_NAME_LIMIT 4096u
#define LORIE_ROLE_RENDER_CLIENT 1u
#define LORIE_ROLE_XSERVER 2u
#define LORIE_CAP_CLIPBOARD (1u << 0)
#define LORIE_CAP_FOCUS (1u << 1)
#define LORIE_CAP_STYLUS (1u << 2)
#define LORIE_CAP_WINDOW_RPC (1u << 3)

typedef struct {
    uint32_t magic;
    uint16_t version, headerSize;
    uint32_t stateSize, eventSize;
    uint64_t layout;
    uint32_t role, capabilities;
} LorieProtocolHello;

#ifdef __cplusplus
#define LORIE_ASSERT(c, m) static_assert(c, m)
#else
#define LORIE_ASSERT(c, m) _Static_assert(c, m)
#endif
LORIE_ASSERT(offsetof(LorieGpuCopyEntry, sourceEncoding) == 30, "gpu source encoding offset");
LORIE_ASSERT(offsetof(lorieEvent, clipboardSend.count) == 4, "clipboard length offset");
LORIE_ASSERT(offsetof(lorieEvent, stylus.proximity) == 21, "stylus proximity offset");
LORIE_ASSERT(sizeof(lorieEvent) == 32, "event wire size");
LORIE_ASSERT(sizeof(LorieProtocolHello) == 32, "hello wire size");
LORIE_ASSERT(offsetof(lorieEvent, screenSize.format) == 24, "screen format offset");
LORIE_ASSERT(offsetof(LorieGpuCopyEntry, rects) == 32, "gpu copy rectangle offset");
LORIE_ASSERT(sizeof(LorieGpuCopyEntry) == 160, "gpu copy entry size");
#undef LORIE_ASSERT

static inline uint64_t lorieProtocolLayout(void) {
    const uint64_t fields[] = { sizeof(struct lorie_shared_server_state),
        sizeof(pthread_mutex_t), sizeof(pid_t), sizeof(lorieEvent),
        offsetof(struct lorie_shared_server_state, gpuCopyQueue),
        offsetof(struct lorie_shared_server_state, cursor),
        offsetof(struct lorie_shared_server_state, rootWindowTextureID),
        offsetof(struct lorie_shared_server_state, rootGeometry),
        offsetof(struct lorie_shared_server_state, rootSnapshot),
        sizeof(LorieGpuCopyEntry), offsetof(LorieGpuCopyEntry, sourceEncoding),
        offsetof(LorieGpuCopyEntry, rects), LORIE_GPU_COPY_QUEUE_CAPACITY,
        offsetof(lorieEvent, screenSize.keycode_format), offsetof(lorieEvent, stylus.proximity) };
    uint64_t hash = UINT64_C(14695981039346656037);
    for (size_t i = 0; i < sizeof(fields) / sizeof(fields[0]); ++i) {
        hash ^= fields[i]; hash *= UINT64_C(1099511628211);
    }
    return hash;
}
static inline LorieProtocolHello lorieProtocolHello(uint32_t role, uint32_t caps) {
    return (LorieProtocolHello) { LORIE_PROTOCOL_MAGIC, LORIE_PROTOCOL_VERSION,
        sizeof(LorieProtocolHello), sizeof(struct lorie_shared_server_state),
        sizeof(lorieEvent), lorieProtocolLayout(), role, caps };
}
static inline bool lorieProtocolCompatible(const LorieProtocolHello *hello) {
    return hello->magic == LORIE_PROTOCOL_MAGIC && hello->version == LORIE_PROTOCOL_VERSION &&
        hello->headerSize == sizeof(*hello) && hello->stateSize == sizeof(struct lorie_shared_server_state) &&
        hello->eventSize == sizeof(lorieEvent) && hello->layout == lorieProtocolLayout() &&
        (hello->role == LORIE_ROLE_RENDER_CLIENT || hello->role == LORIE_ROLE_XSERVER);
}

/* Dedicated SOCK_SEQPACKET channel. AHB native handles follow CREATE replies
 * on this channel only; no renderer/input bytes can be mistaken for handles. */
#define LORIE_WINDOW_RPC_MAGIC UINT32_C(0x5753584c)
#define LORIE_WINDOW_RPC_VERSION 1u
#define LORIE_WINDOW_RPC_TIMEOUT_MS 5000
#define LORIE_WINDOW_RPC_MAX_BUFFERS 64u
#define LORIE_WINDOW_RPC_MAX_BYTES (256u * 1024u * 1024u)
enum { LORIE_WINDOW_PROBE = 1, LORIE_WINDOW_SIZE, LORIE_WINDOW_CREATE,
       LORIE_WINDOW_PRESENT, LORIE_WINDOW_RELEASE };
typedef struct {
    uint32_t magic;
    uint16_t version, operation;
    uint64_t session, requestId, bufferId;
    uint32_t windowId, width, height, format;
    int32_t status;
    uint32_t reserved[3];
} LorieWindowPacket;
#ifdef __cplusplus
static_assert(sizeof(LorieWindowPacket) == 64, "window packet wire size");
#else
_Static_assert(sizeof(LorieWindowPacket) == 64, "window packet wire size");
#endif
static inline bool lorieWindowPacketValid(const LorieWindowPacket *packet) {
    return packet->magic == LORIE_WINDOW_RPC_MAGIC &&
           packet->version == LORIE_WINDOW_RPC_VERSION && packet->session &&
           packet->requestId && packet->operation >= LORIE_WINDOW_PROBE &&
           packet->operation <= LORIE_WINDOW_RELEASE;
}
