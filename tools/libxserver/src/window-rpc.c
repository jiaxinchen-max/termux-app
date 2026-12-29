#ifdef HAVE_DIX_CONFIG_H
#include <dix-config.h>
#endif
#include "lorie.h"
#include "dix.h"
#include "resource.h"
#include "windowstr.h"
#include "gcstruct.h"
#include "scrnintstr.h"
#include "pixmapstr.h"
#include "os.h"
#include "servermd.h"
#include <termux/render/xserver_io.h>
/* Use the server's existing log sink; Xlorie does not link Android liblog. */
#define LORIE_PERF_LOG(...) do { ErrorF("VortekPerf: " __VA_ARGS__); ErrorF("\n"); } while (0)
#include <termux/render/vortek_perf.h>
#include <android/hardware_buffer.h>
#include <sys/socket.h>
#include <unistd.h>
#ifdef LORIE_HAVE_GLAMOR
#include "lorie-egl.h"
#include "lorie-glamor.h"
#include <glamor.h>
#include <glamor_priv.h>
#endif
#ifndef AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM
#define AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM 5
#endif

typedef struct WindowBuffer {
    struct WindowBuffer *next;
    uint64_t id;
    uint32_t window, width, height, format;
    AHardwareBuffer *ahb; /* Borrowed from source, never released separately. */
    LorieBuffer *source;
    unsigned char *pixels;
    bool uploadFailureReported;
#ifdef LORIE_HAVE_GLAMOR
    EGLImageKHR image;
    PixmapPtr pixmap;
#endif
} WindowBuffer;
static WindowBuffer *buffers;
static int rpcFd = -1;
static uint64_t session, lastRequest, nextBuffer, allocatedBytes;
static unsigned bufferCount;
static Bool resourceCallbackAdded;
static int observedFd = -1;

static ScreenPtr screen(void) {
    return screenInfo.numScreens ? screenInfo.screens[0] : NULL;
}
static WindowPtr lookupWindow(uint32_t id) {
    WindowPtr window = NULL;
    if (!screen() || dixLookupResourceByType((void **)&window, id, RT_WINDOW,
            serverClient, DixReadAccess) != Success || !window ||
        window->drawable.pScreen != screen() || window->drawable.depth != screen()->rootDepth)
        return NULL;
    return window;
}
static void destroyBuffer(WindowBuffer *record) {
#ifdef LORIE_HAVE_GLAMOR
    if (record->pixmap) record->pixmap->drawable.pScreen->DestroyPixmap(record->pixmap);
    if (record->image) lorieEglDestroyImage(record->image);
#endif
    LorieBuffer_release(record->source);
    free(record->pixels);
    allocatedBytes -= (uint64_t)record->width * record->height * 4;
    bufferCount--;
    free(record);
}
static void resourceChanged(CallbackListPtr *list, void *closure, void *data) {
    (void)list; (void)closure;
    ResourceStateInfoRec *info = data;
    if (info->state != ResourceStateFreeing || info->type != RT_WINDOW) return;
    WindowBuffer **cursor = &buffers;
    while (*cursor) {
        WindowBuffer *record = *cursor;
        if (record->window == info->id) { *cursor = record->next; destroyBuffer(record); }
        else cursor = &record->next;
    }
}
static WindowBuffer *allocateBuffer(uint32_t width, uint32_t height, uint32_t format) {
    uint64_t bytes = (uint64_t)width * height * 4;
    if (!width || !height || width > 8192 || height > 8192 ||
        bufferCount >= LORIE_WINDOW_RPC_MAX_BUFFERS ||
        bytes > LORIE_WINDOW_RPC_MAX_BYTES - allocatedBytes ||
        (format != AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM &&
         format != AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM)) return NULL;
    WindowBuffer *record = calloc(1, sizeof(*record));
    if (!record) return NULL;
    record->source = LorieBuffer_allocate(width, height, format, LORIEBUFFER_AHARDWAREBUFFER);
    if (!record->source) { free(record); return NULL; }
    record->ahb = LorieBuffer_description(record->source)->buffer;
    if (!record->ahb) { LorieBuffer_release(record->source); free(record); return NULL; }
    record->width = width; record->height = height; record->format = format;
    record->id = ++nextBuffer;
    allocatedBytes += bytes; bufferCount++;
    return record;
}

#ifdef LORIE_HAVE_GLAMOR
/* Import once per swapchain buffer. EGLImage samples canonical RGBA for both
 * AHB storage formats, just like Glamor's normal BGRA X-pixel uploads. CopyArea
 * retains Xorg clip, Composite redirection and Damage processing. */
static int gpuUploadFailure(WindowBuffer *record, const char *stage, int status) {
    if (!record->uploadFailureReported) {
        ErrorF("Vortek GPU upload failed: window=%u buffer=%llu stage=%s status=%d\n",
            record->window, (unsigned long long)record->id, stage, status);
        record->uploadFailureReported = true;
    }
    return status;
}
static int uploadGpu(WindowBuffer *record, DrawablePtr drawable) {
    if (!lorieEglMakeCurrentOk()) return gpuUploadFailure(record, "make-current", -EIO);
    if (!record->pixmap) {
        GLint active, bound;
        glGetIntegerv(GL_ACTIVE_TEXTURE, &active);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &bound);
        GLuint texture = lorieGlamorImportTexture(record->source, &record->image);
        int result = -ENOTSUP;
        const char *stage = "import-ahb";
        if (texture) {
            /* X depth 24 is opaque even when a game's Vulkan alpha is zero. */
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_SWIZZLE_A, GL_ONE);
            stage = "opaque-alpha";
            if (glGetError() == GL_NO_ERROR) {
                stage = "create-source-pixmap";
                record->pixmap = lorieGlamorCreateTexturedPixmap(drawable->pScreen,
                    record->width, record->height, drawable->depth, texture);
                if (record->pixmap) result = 0; /* Pixmap now owns the texture. */
            }
            if (result) glDeleteTextures(1, &texture);
        }
        glBindTexture(GL_TEXTURE_2D, bound);
        glActiveTexture(active);
        if (result) {
            if (record->image) { lorieEglDestroyImage(record->image); record->image = EGL_NO_IMAGE_KHR; }
            return gpuUploadFailure(record, stage, result); /* No CPU fallback. */
        }
    }
    PixmapPtr destination = drawable->type == DRAWABLE_PIXMAP ? (PixmapPtr)drawable
        : drawable->pScreen->GetWindowPixmap((WindowPtr)drawable);
    /* glamor_get_pixmap_texture deliberately excludes TEXTURE_DRM, including
     * our AHB-backed root. Both normal and imported GPU pixmaps have an FBO. */
    if (!destination || !glamor_pixmap_has_fbo(destination))
        return gpuUploadFailure(record, "destination-fbo", -ENOTSUP);
    GCPtr gc = GetScratchGC(drawable->depth, drawable->pScreen);
    if (!gc) return gpuUploadFailure(record, "scratch-gc", -ENOMEM);
    ValidateGC(drawable, gc);
    RegionPtr exposed = gc->ops->CopyArea(&record->pixmap->drawable, drawable, gc,
        0, 0, record->width, record->height, 0, 0);
    if (exposed) RegionDestroy(exposed);
    FreeScratchGC(gc);
    /* ACK is a consumption-complete fence, not merely a queued-frame ACK. */
    lorieGlamorFinishFrame(drawable->pScreen);
    if (glGetError() != GL_NO_ERROR) return gpuUploadFailure(record, "copy-finish", -EIO);
    record->uploadFailureReported = false;
    return 0;
}
#endif

static int uploadCpu(WindowBuffer *record, DrawablePtr drawable) {
    size_t bytes = (size_t)record->width * record->height * 4;
    if (!record->pixels) record->pixels = malloc(bytes);
    if (!record->pixels) return -ENOMEM;
    void *mapped = NULL;
    AHardwareBuffer_Desc desc;
    AHardwareBuffer_describe(record->ahb, &desc);
    int result = AHardwareBuffer_lock(record->ahb, AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, NULL, &mapped);
    if (result != 0 || !mapped) return -EIO;
    for (uint32_t y = 0; y < record->height; ++y) {
        const unsigned char *source = (const unsigned char *)mapped + (size_t)y * desc.stride * 4;
        unsigned char *dest = record->pixels + (size_t)y * record->width * 4;
        for (uint32_t col = 0; col < record->width; ++col) {
            dest[col*4] = source[col*4 + (record->format == AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM ? 2 : 0)];
            dest[col*4+1] = source[col*4+1];
            dest[col*4+2] = source[col*4 + (record->format == AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM ? 0 : 2)];
            dest[col*4+3] = 255;
        }
    }
    if (AHardwareBuffer_unlock(record->ahb, NULL) != 0) return -EIO;
    GCPtr gc = GetScratchGC(drawable->depth, drawable->pScreen);
    if (!gc) return -ENOMEM;
    ValidateGC(drawable, gc);
    gc->ops->PutImage(drawable, gc, drawable->depth, 0, 0,
        record->width, record->height, 0, ZPixmap, (char *)record->pixels);
    FreeScratchGC(gc);
    return 0;
}

static int uploadBuffer(WindowBuffer *record, DrawablePtr drawable) {
    if (screenInfo.imageByteOrder != LSBFirst || BitsPerPixel(drawable->depth) != 32) return -ENOTSUP;
    static LoriePerf cpu = { .stage = "xserver-cpu-upload" };
#ifdef LORIE_HAVE_GLAMOR
    static LoriePerf gpu = { .stage = "xserver-gpu-copy" };
    if (lorieEglActive()) {
        uint64_t start = loriePerfBegin(&gpu);
        int result = uploadGpu(record, drawable);
        loriePerfEnd(&gpu, start, result != 0);
        return result;
    }
#endif
    uint64_t start = loriePerfBegin(&cpu);
    int result = uploadCpu(record, drawable);
    loriePerfEnd(&cpu, start, result != 0);
    return result;
}

/* Exercise the actual selected screen upload and readback, with asymmetric R/B
 * values, before allowing a broker to be advertised. Also tests both WSI formats. */
static int probe(void) {
    ScreenPtr s = screen();
    if (!s || s->rootDepth != 24 || screenInfo.imageByteOrder != LSBFirst) return -ENOTSUP;
    const uint32_t formats[] = { AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,
                                AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM };
    for (unsigned f = 0; f < 2; ++f) {
        WindowBuffer *record = allocateBuffer(16, 16, formats[f]);
        PixmapPtr pixmap = s->CreatePixmap(s, 16, 16, s->rootDepth, 0);
        int result = -EIO;
        void *mapped = NULL;
        if (record && pixmap && AHardwareBuffer_lock(record->ahb,
                AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN, -1, NULL, &mapped) == 0 && mapped) {
            AHardwareBuffer_Desc desc;
            AHardwareBuffer_describe(record->ahb, &desc);
            for (unsigned y = 0; y < 16; ++y) for (unsigned col = 0; col < 16; ++col) {
                unsigned char *p = (unsigned char *)mapped + ((size_t)y * desc.stride + col) * 4;
                unsigned char red = 0x80 + col * 3, green = 0x20 + y * 5, blue = 0x11 + col + y;
                p[0] = f ? blue : red; p[1] = green; p[2] = f ? red : blue;
                p[3] = 0; /* The output must still be opaque X depth 24. */
            }
            AHardwareBuffer_unlock(record->ahb, NULL);
            result = uploadBuffer(record, &pixmap->drawable);
            if (!result) {
                uint32_t pixels[16 * 16] = {0};
                s->GetImage(&pixmap->drawable, 0, 0, 16, 16, ZPixmap, ~0UL, (char *)pixels);
                for (unsigned y = 0; y < 16; ++y) for (unsigned x = 0; x < 16; ++x) {
                    uint32_t expected = ((0x80 + x * 3) << 16) | ((0x20 + y * 5) << 8) | (0x11 + x + y);
                    if ((pixels[y * 16 + x] & 0xffffff) != expected) result = -EILSEQ;
                }
            }
        }
        if (pixmap) s->DestroyPixmap(pixmap);
        if (record) destroyBuffer(record);
        if (result) return result;
    }
    return 0;
}

static void processRequest(LorieWindowPacket *p, WindowBuffer **exported) {
    *exported = NULL;
    WindowPtr window = NULL;
    if (p->operation == LORIE_WINDOW_PROBE) { p->status = probe(); return; }
    if (p->operation != LORIE_WINDOW_RELEASE) {
        window = lookupWindow(p->windowId);
        if (!window) { p->status = -ENOENT; return; }
    }
    if (p->operation == LORIE_WINDOW_SIZE) {
        p->width = window->drawable.width; p->height = window->drawable.height; return;
    }
    if (p->operation == LORIE_WINDOW_CREATE) {
        WindowBuffer *record = allocateBuffer(window->drawable.width, window->drawable.height, p->format);
        if (!record) { p->status = -ENOTSUP; return; }
        record->window = p->windowId;
        record->next = buffers; buffers = record;
        p->bufferId = record->id; p->width = record->width; p->height = record->height;
        *exported = record; return;
    }
    WindowBuffer **cursor = &buffers;
    while (*cursor && ((*cursor)->id != p->bufferId || (*cursor)->window != p->windowId)) cursor = &(*cursor)->next;
    if (!*cursor) { p->status = -ENOENT; return; }
    WindowBuffer *record = *cursor;
    if (p->operation == LORIE_WINDOW_RELEASE) {
        *cursor = record->next; destroyBuffer(record); return;
    }
    if (record->width != window->drawable.width || record->height != window->drawable.height) {
        p->status = -ESTALE; return;
    }
    if (!window->realized) { p->status = -EAGAIN; return; }
    p->status = uploadBuffer(record, &window->drawable);
}
static void notify(int fd, int ready, void *data) {
    (void)data;
    LorieWindowPacket p;
    struct iovec iov = { &p, sizeof(p) };
    struct msghdr msg = { .msg_iov = &iov, .msg_iovlen = 1 };
    ssize_t n = recvmsg(fd, &msg, MSG_DONTWAIT);
    if (n < 0 && (errno == EINTR || errno == EAGAIN)) return;
    if ((ready & X_NOTIFY_ERROR) || n != sizeof(p) ||
        msg.msg_flags & (MSG_TRUNC | MSG_CTRUNC) || !lorieWindowPacketValid(&p) ||
        (session && p.session != session) || p.requestId <= lastRequest ||
        (!session && p.operation != LORIE_WINDOW_PROBE)) {
        lorieWindowRpcClose(); return;
    }
    session = p.session; lastRequest = p.requestId; p.status = 0;
    WindowBuffer *exported;
    processRequest(&p, &exported);
    if (!lorieSocketTransfer(fd, &p, sizeof(p), true, LORIE_WINDOW_RPC_TIMEOUT_MS) ||
        (exported && AHardwareBuffer_sendHandleToUnixSocket(exported->ahb, fd) != 0))
        lorieWindowRpcClose();
}
void lorieWindowRpcRefresh(void) {
    int fd = get_window_rpc_fd();
    if (fd < 0 || fd == observedFd) return;
    lorieWindowRpcClose();
    struct timeval timeout = { .tv_sec = 5 };
    setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout));
    if (!SetNotifyFd(fd, notify, X_NOTIFY_READ, NULL)) { shutdown(fd, SHUT_RDWR); return; }
    observedFd = rpcFd = fd;
    if (!AddCallback(&ResourceStateCallback, resourceChanged, NULL)) { lorieWindowRpcClose(); return; }
    resourceCallbackAdded = TRUE;
}
void lorieWindowRpcClose(void) {
    if (resourceCallbackAdded) { DeleteCallback(&ResourceStateCallback, resourceChanged, NULL); resourceCallbackAdded = FALSE; }
    if (rpcFd >= 0) { RemoveNotifyFd(rpcFd); shutdown(rpcFd, SHUT_RDWR); rpcFd = -1; }
    while (buffers) { WindowBuffer *record = buffers; buffers = record->next; destroyBuffer(record); }
    session = lastRequest = 0;
}
