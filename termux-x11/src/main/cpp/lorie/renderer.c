#pragma clang diagnostic ignored "-Wunknown-pragmas"
#pragma ide diagnostic ignored "UnusedParameter"
#pragma ide diagnostic ignored "DanglingPointer"
#pragma ide diagnostic ignored "ConstantConditionsOC"
#pragma ide diagnostic ignored "OCUnusedGlobalDeclarationInspection"
#pragma ide diagnostic ignored "UnreachableCode"
#pragma ide diagnostic ignored "OCUnusedMacroInspection"
#pragma ide diagnostic ignored "misc-no-recursion"
#pragma clang diagnostic ignored "-Wincompatible-pointer-types-discards-qualifiers"
#define EGL_EGLEXT_PROTOTYPES
#define GL_GLEXT_PROTOTYPES
#define CVT_H_GRANULARITY 8

#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <media/NdkImageReader.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <dlfcn.h>
#include <math.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>
#include "list.h"
#include "lorie.h"
#include "../../../../../termux-render/src/main/cpp/include/root_capture.h"

#define log(...) __android_log_print(ANDROID_LOG_DEBUG, "gles-renderer", __VA_ARGS__)
#define loge(...) __android_log_print(ANDROID_LOG_ERROR, "gles-renderer", __VA_ARGS__)

static GLuint createProgram(const char* p_vertex_source, const char* p_fragment_source);

static int printEglError(char* msg, int line) {
    char descBuf[32] = {0};
    char* desc;
    int err = eglGetError();
    switch(err) {
#define E(code, text) case code: desc = (char*) text; break
        case EGL_SUCCESS: desc = NULL; // "No error"
        E(EGL_NOT_INITIALIZED, "EGL not initialized or failed to initialize");
        E(EGL_BAD_ACCESS, "Resource inaccessible");
        E(EGL_BAD_ALLOC, "Cannot allocate resources");
        E(EGL_BAD_ATTRIBUTE, "Unrecognized attribute or attribute value");
        E(EGL_BAD_CONTEXT, "Invalid EGL context");
        E(EGL_BAD_CONFIG, "Invalid EGL frame buffer configuration");
        E(EGL_BAD_CURRENT_SURFACE, "Current surface is no longer valid");
        E(EGL_BAD_DISPLAY, "Invalid EGL display");
        E(EGL_BAD_SURFACE, "Invalid surface");
        E(EGL_BAD_MATCH, "Inconsistent arguments");
        E(EGL_BAD_PARAMETER, "Invalid argument");
        E(EGL_BAD_NATIVE_PIXMAP, "Invalid native pixmap");
        E(EGL_BAD_NATIVE_WINDOW, "Invalid native window");
        E(EGL_CONTEXT_LOST, "Context lost");
#undef E
        default:
            snprintf(descBuf, sizeof(descBuf) - 1, "Unknown error (%d)", err);
            desc = descBuf;
    }

    if (desc)
        log("renderer: %s: %s (%s:%d)\n", msg, desc, __FILE__, line);

    return 0;
}

static inline __always_inline void vprintEglError(char* msg, int line) {
    printEglError(msg, line);
}

static void checkGlError(int line) {
    GLenum error;
    char *desc = NULL;
    for (error = glGetError(); error; error = glGetError()) {
        switch (error) {
#define E(code) case code: desc = (char*)#code; break
            E(GL_INVALID_ENUM);
            E(GL_INVALID_VALUE);
            E(GL_INVALID_OPERATION);
            E(GL_STACK_OVERFLOW_KHR);
            E(GL_STACK_UNDERFLOW_KHR);
            E(GL_OUT_OF_MEMORY);
            E(GL_INVALID_FRAMEBUFFER_OPERATION);
            E(GL_CONTEXT_LOST_KHR);
            default:
                continue;
#undef E
        }
        log("Xlorie: GLES %d ERROR: %s.\n", line, desc);
        return;
    }
}

#define checkGlError() checkGlError(__LINE__)

static const char vertexShaderSrc[] =
    "attribute vec4 position;\n"
    "attribute vec2 texCoords;"
    "varying vec2 outTexCoords;\n"
    "void main(void) {\n"
    "   outTexCoords = texCoords;\n"
    "   gl_Position = position;\n"
    "}\n";

#define FRAGMENT_SHADER(texture) \
    "precision mediump float;\n" \
    "varying vec2 outTexCoords;\n" \
    "uniform sampler2D texture;\n" \
    "void main(void) {\n" \
    "   gl_FragColor = texture2D(texture, outTexCoords)" texture ";\n" \
    "}\n"

static const char fragmentShaderSrc[] = FRAGMENT_SHADER();
static const char fragmentShaderBgraSrc[] = FRAGMENT_SHADER(".bgra");

static EGLDisplay egl_display = EGL_NO_DISPLAY;
static EGLContext ctx = EGL_NO_CONTEXT;
static EGLSurface defaultSfc = EGL_NO_SURFACE, sfc = EGL_NO_SURFACE;
static EGLConfig cfg = 0;
static ANativeWindow *defaultWin = NULL, *win = NULL;
volatile jint filtering = GL_NEAREST;
static volatile struct xorg_list addedBuffers, buffers, removedBuffers;

static volatile bool stateChanged = false, windowChanged = false;
static volatile bool externalBufferMode = false;
static volatile struct lorie_shared_server_state* pendingState = NULL;
static volatile ANativeWindow* pendingWin = NULL;
static volatile int viewportX = 0, viewportY = 0, viewportW = 0, viewportH = 0, expectedW = 0, expectedH = 0;
static uint64_t externalGeometryGeneration = 1;
static volatile int zoomPercent = 100;
static float zoomSourceLeft = 0.f, zoomSourceTop = 0.f;
static JNIEnv* rendererEnv = NULL;
static jclass lorieViewClass = NULL;
static jmethodID setRendererViewportMethod = NULL;
static jmethodID onRendererFramePresentedMethod = NULL;
static bool firstFrameReported = true;
// Cumulative number of frames the renderer thread successfully handed to the output surface
// (eglSwapBuffers). Never reset: the Java side differences it once per second to get a real
// presented-frame rate (see LorieView.getRenderedFrameCount).
static volatile uint64_t presentedFrameCount = 0;
static int reportedViewportX = -1, reportedViewportY = -1, reportedViewportW = -1, reportedViewportH = -1;
static float reportedSourceLeft = -1.f, reportedSourceTop = -1.f, reportedSourceWidth = -1.f, reportedSourceHeight = -1.f;

static pthread_mutex_t stateLock;
// Shared with the X server so it can signal us directly. Only this thread ever waits on it, so stateLock
// (the companion mutex) doesn't need to be shared too.
static pthread_cond_t* stateCond;
static pthread_cond_t stateChangeFinishCond;
static pthread_spinlock_t bufferLock;
static int stateCondFd = -1;
static volatile struct lorie_shared_server_state* state = NULL;
static struct {
    GLuint id;
    bool cursorChanged;
} cursor;

// FBO used to blit deferred Present "copy" entries (see lorieTryScheduleGpuCopy) into the root texture.
static GLuint gpuCopyFbo = 0;
static uint64_t gpuCopyFailures;

// The renderer's end of activity.c's socket to the X server; used to notify it immediately when a
// GPU copy batch finishes instead of it waiting for the next vblank-tick poll.
extern volatile int conn_fd;

static void notifyGpuCopyDone(void) {
    if (conn_fd != -1) {
        lorieEvent e = { .type = EVENT_GPU_COPY_DONE };
        (void)lorieSendEventToActiveConnection(&e, NULL, 0);
    }
}

GLuint g_texture_program = 0, gv_pos = 0, gv_coords = 0;
GLuint g_texture_program_bgra = 0, gv_pos_bgra = 0, gv_coords_bgra = 0;

static void* rendererThread(void);

static inline __always_inline void bindTexture(GLuint id) {
    glBindTexture(GL_TEXTURE_2D, id);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filtering);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filtering);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
}

static void reportRendererViewport(int dstX, int dstY, int dstW, int dstH, float left, float top, float width, float height) {
    JNIEnv* env = rendererEnv;
    if (!env || !lorieViewClass || !setRendererViewportMethod)
        return;

    if (reportedViewportX == dstX && reportedViewportY == dstY &&
        reportedViewportW == dstW && reportedViewportH == dstH &&
        reportedSourceLeft == left && reportedSourceTop == top &&
        reportedSourceWidth == width && reportedSourceHeight == height)
        return;

    (*env)->CallStaticVoidMethod(env, lorieViewClass, setRendererViewportMethod, dstX, dstY, dstW, dstH, left, top, width, height);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionDescribe(env);
        (*env)->ExceptionClear(env);
    } else {
        reportedViewportX = dstX;
        reportedViewportY = dstY;
        reportedViewportW = dstW;
        reportedViewportH = dstH;
        reportedSourceLeft = left;
        reportedSourceTop = top;
        reportedSourceWidth = width;
        reportedSourceHeight = height;
    }
}

static EGLint configAttribs[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8,
        EGL_GREEN_SIZE, 8,
        EGL_BLUE_SIZE, 8,
        EGL_ALPHA_SIZE, 0,
        EGL_NONE
};

const EGLint ctxattribs[] = {
        EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE
};

static void onImageAvailable(void* context, AImageReader* reader) {
    AImage* image = NULL;
    if (AImageReader_acquireLatestImage(reader, &image) == AMEDIA_OK && image)
        AImage_delete(image);
}

int rendererInitThread(void* cookie) {
    JavaVM* vm = cookie;
    if ((*vm)->AttachCurrentThread(vm, &rendererEnv, NULL) != JNI_OK) {
        log("Failed to attach renderer thread to JVM");
        return 0;
    }

    EGLint major, minor;
    EGLint numConfigs;
    EGLint *const alphaAttrib = &configAttribs[11];
    AImageReader* reader = NULL;

    pthread_setname_np(pthread_self(), "LorieRendererThread");

    xorg_list_init(&addedBuffers);
    xorg_list_init(&buffers);
    xorg_list_init(&removedBuffers);

    egl_display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (egl_display == EGL_NO_DISPLAY)
        return printEglError("Got no EGL display", __LINE__);

    if (eglInitialize(egl_display, &major, &minor) != EGL_TRUE)
        return printEglError("Unable to initialize EGL", __LINE__);

    log("Xlorie: Initialized EGL version %d.%d\n", major, minor);
    eglBindAPI(EGL_OPENGL_ES_API);

    if (eglChooseConfig(egl_display, configAttribs, &cfg, 1, &numConfigs) != EGL_TRUE &&
        (*alphaAttrib = 8) &&
        eglChooseConfig(egl_display, configAttribs, &cfg, 1, &numConfigs) != EGL_TRUE)
        return printEglError("eglChooseConfig failed", __LINE__);

    ctx = eglCreateContext(egl_display, cfg, NULL, ctxattribs);
    if (ctx == EGL_NO_CONTEXT)
        return printEglError("eglCreateContext failed", __LINE__);

    if (AImageReader_new(1, 1, AIMAGE_FORMAT_RGBA_8888, 2, &reader) != AMEDIA_OK) {
        log("Failed to initialise ImageReader");
        return 1;
    }

    if (AImageReader_setImageListener(reader, &(AImageReader_ImageListener) { .context = NULL, .onImageAvailable = onImageAvailable }) != AMEDIA_OK) {
        log("Failed to set ImageReader listener");
        AImageReader_delete(reader);
        return 1;
    }

    if (AImageReader_getWindow(reader, &defaultWin) != AMEDIA_OK) {
        log("Failed to obtain ImageReader native window");
        AImageReader_delete(reader);
        return 1;
    }

    win = defaultWin;
    ANativeWindow_acquire(defaultWin);

    sfc = defaultSfc = eglCreateWindowSurface(egl_display, cfg, win, NULL);

    eglMakeCurrent(egl_display, sfc, sfc, ctx);
    eglSwapInterval(egl_display, 0);

    g_texture_program = createProgram(vertexShaderSrc, fragmentShaderSrc);
    if (!g_texture_program)
        log("Xlorie: GLESv2: Unable to create shader program.\n");

    g_texture_program_bgra = createProgram(vertexShaderSrc, fragmentShaderBgraSrc);
    if (!g_texture_program_bgra)
        log("Xlorie: GLESv2: Unable to create bgra shader program.\n");

    gv_pos = (GLuint) glGetAttribLocation(g_texture_program, "position");
    gv_coords = (GLuint) glGetAttribLocation(g_texture_program, "texCoords");

    gv_pos_bgra = (GLuint) glGetAttribLocation(g_texture_program_bgra, "position");
    gv_coords_bgra = (GLuint) glGetAttribLocation(g_texture_program_bgra, "texCoords");

    glActiveTexture(GL_TEXTURE0);
    glGenTextures(1, &cursor.id);

    rendererThread();
    return 1;
}

void rendererInit(JNIEnv* env) {
    pthread_t t;
    JavaVM* vm;

    if (ctx)
        return;

    (*env)->GetJavaVM(env, &vm);
    jclass clazz = (*env)->FindClass(env, "com/termux/x11/LorieView");
    lorieViewClass = (*env)->NewGlobalRef(env, clazz);
    setRendererViewportMethod = (*env)->GetStaticMethodID(env, lorieViewClass, "setRendererViewport", "(IIIIFFFF)V");
    onRendererFramePresentedMethod = (*env)->GetStaticMethodID(env, lorieViewClass, "onRendererFramePresented", "()V");

    pthread_mutex_init(&stateLock, NULL);

    // Created once, never recreated; only the fd is (re)sent to the X server whenever it (re)connects.
    pthread_condattr_t cond_attr;
    pthread_condattr_init(&cond_attr);
    pthread_condattr_setpshared(&cond_attr, PTHREAD_PROCESS_SHARED);
    stateCondFd = LorieBuffer_createRegion("renderer-cond", sizeof(pthread_cond_t));
    stateCond = stateCondFd == -1 ? MAP_FAILED : mmap(NULL, sizeof(pthread_cond_t), PROT_READ|PROT_WRITE, MAP_SHARED, stateCondFd, 0);
    if (stateCond == MAP_FAILED) {
        loge("Failed to allocate renderer wakeup cond var, aborting");
        abort();
    }
    pthread_cond_init(stateCond, &cond_attr);

    pthread_cond_init(&stateChangeFinishCond, NULL);
    pthread_spin_init(&bufferLock, false);

    pthread_create(&t, NULL, (void*(*)(void*)) rendererInitThread, vm);
}

int rendererGetWakeupCondFd(void) {
    return stateCondFd;
}

void rendererSetFiltering(__unused JNIEnv* env, __unused jobject self, jint f) {
    filtering = f;
}

void rendererSetExternalBufferMode(bool enabled) {
    pthread_mutex_lock(&stateLock);
    externalBufferMode = enabled;
    pthread_cond_signal(stateCond);
    pthread_mutex_unlock(&stateLock);
}

void rendererTestCapabilities(int* legacy_drawing) {
    const bool legacyRequested = *legacy_drawing != 0;
    const EGLint imageAttributes[] = {EGL_IMAGE_PRESERVED_KHR, EGL_TRUE, EGL_NONE};
    const EGLint pbufferAttributes[] = {EGL_WIDTH, 64, EGL_HEIGHT, 64, EGL_NONE};
    const uint32_t points[][2] = {{0, 0}, {17, 31}};
    const uint8_t colors[][4] = {{0xDD, 0xCC, 0xBB, 0xAA}, {0x78, 0x56, 0x34, 0x12}};
    AHardwareBuffer_Desc description = {
        .width = 64, .height = 64, .layers = 1,
        .usage = AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE |
                 AHARDWAREBUFFER_USAGE_GPU_FRAMEBUFFER |
                 AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN |
                 AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN,
        .format = AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM,
    };
    AHardwareBuffer *hardwareBuffer = NULL;
    EGLImageKHR image = EGL_NO_IMAGE_KHR;
    EGLContext testContext = EGL_NO_CONTEXT;
    EGLSurface testSurface = EGL_NO_SURFACE;
    EGLDisplay previousDisplay = eglGetCurrentDisplay();
    EGLContext previousContext = eglGetCurrentContext();
    EGLSurface previousDraw = eglGetCurrentSurface(EGL_DRAW);
    EGLSurface previousRead = eglGetCurrentSurface(EGL_READ);
    EGLenum previousApi = eglQueryAPI();
    EGLint attributes[sizeof(configAttribs) / sizeof(configAttribs[0])];
    EGLConfig testConfig = NULL;
    EGLint numConfigs = 0, major, minor;
    GLuint framebuffer = 0, texture = 0;
    void *pixels = NULL;
    bool locked = false, current = false, apiBound = false, passed = false;
    const char *stage = "eglGetDisplay";
    int status = 0;

    // Fail closed. RGBX stores RGB bytes unchanged and always reads alpha as 1,
    // regardless of the X byte written by the CPU. It is not a BGRA buffer.
    *legacy_drawing = 1;
    if (egl_display == EGL_NO_DISPLAY)
        egl_display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (egl_display == EGL_NO_DISPLAY)
        goto cleanup;
    stage = "eglInitialize";
    if (eglInitialize(egl_display, &major, &minor) != EGL_TRUE)
        goto cleanup;
    stage = "eglBindAPI";
    if (eglBindAPI(EGL_OPENGL_ES_API) != EGL_TRUE)
        goto cleanup;
    apiBound = true;

    stage = "AHardwareBuffer_allocate";
    status = AHardwareBuffer_allocate(&description, &hardwareBuffer);
    if (status != 0 || !hardwareBuffer)
        goto cleanup;
    AHardwareBuffer_describe(hardwareBuffer, &description);
    stage = "AHardwareBuffer_description";
    if (description.width != 64 || description.height != 64 || description.layers != 1 ||
        description.stride < description.width ||
        description.format != AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM)
        goto cleanup;
    stage = "AHardwareBuffer_lock";
    status = AHardwareBuffer_lock(hardwareBuffer, AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN |
                                 AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN, -1, NULL, &pixels);
    if (status != 0)
        goto cleanup;
    locked = true;
    if (!pixels)
        goto cleanup;
    for (unsigned i = 0; i < 2; i++)
        memcpy((uint8_t *) pixels + 4 * (points[i][1] * description.stride + points[i][0]),
               colors[i], sizeof(colors[i]));
    stage = "AHardwareBuffer_unlock";
    status = AHardwareBuffer_unlock(hardwareBuffer, NULL);
    if (status != 0)
        goto cleanup;
    locked = false;

    stage = "eglGetNativeClientBufferANDROID";
    EGLClientBuffer clientBuffer = eglGetNativeClientBufferANDROID(hardwareBuffer);
    if (!clientBuffer)
        goto cleanup;
    stage = "eglCreateImageKHR";
    image = eglCreateImageKHR(egl_display, EGL_NO_CONTEXT, EGL_NATIVE_BUFFER_ANDROID,
                              clientBuffer, imageAttributes);
    if (image == EGL_NO_IMAGE_KHR)
        goto cleanup;
    // Do not change the window renderer's shared EGL configuration.
    memcpy(attributes, configAttribs, sizeof(attributes));
    attributes[1] = EGL_PBUFFER_BIT;
    stage = "eglChooseConfig";
    if (eglChooseConfig(egl_display, attributes, &testConfig, 1, &numConfigs) != EGL_TRUE ||
        numConfigs < 1)
        goto cleanup;
    stage = "eglCreateContext";
    testContext = eglCreateContext(egl_display, testConfig, EGL_NO_CONTEXT, ctxattribs);
    if (testContext == EGL_NO_CONTEXT)
        goto cleanup;
    stage = "eglCreatePbufferSurface";
    testSurface = eglCreatePbufferSurface(egl_display, testConfig, pbufferAttributes);
    if (testSurface == EGL_NO_SURFACE)
        goto cleanup;
    stage = "eglMakeCurrent";
    if (eglMakeCurrent(egl_display, testSurface, testSurface, testContext) != EGL_TRUE)
        goto cleanup;
    current = true;

    stage = "GL texture import";
    glActiveTexture(GL_TEXTURE0);
    glGenTextures(1, &texture);
    bindTexture(texture);
    glEGLImageTargetTexture2DOES(GL_TEXTURE_2D, image);
    if (!texture || glGetError() != GL_NO_ERROR)
        goto cleanup;
    stage = "GL framebuffer";
    glGenFramebuffers(1, &framebuffer);
    glBindFramebuffer(GL_FRAMEBUFFER, framebuffer);
    glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
    if (!framebuffer || glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE ||
        glGetError() != GL_NO_ERROR)
        goto cleanup;
    stage = "RGBX pixel readback";
    for (unsigned i = 0; i < 2; i++) {
        uint8_t pixel[4] = {0};
        glReadPixels(points[i][0], points[i][1], 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
        if (glGetError() != GL_NO_ERROR || memcmp(pixel, colors[i], 3) != 0 || pixel[3] != 0xFF) {
            log("Xlorie: RGBX probe pixel (%u,%u) received %02X%02X%02X%02X, expected %02X%02X%02XFF\n",
                points[i][0], points[i][1], pixel[0], pixel[1], pixel[2], pixel[3],
                colors[i][0], colors[i][1], colors[i][2]);
            goto cleanup;
        }
    }
    passed = true;

cleanup:
    if (!passed)
        loge("Xlorie: RGBX AHardwareBuffer probe failed at %s (status=%d EGL=0x%x); using legacy drawing\n",
             stage, status, eglGetError());
    if (current) {
        if (framebuffer) glDeleteFramebuffers(1, &framebuffer);
        if (texture) glDeleteTextures(1, &texture);
    }
    if (apiBound && eglBindAPI(previousApi) != EGL_TRUE) {
        loge("Xlorie: Unable to restore EGL API after RGBX probe\n");
        passed = false;
    }
    if (current) {
        EGLBoolean restored = previousContext != EGL_NO_CONTEXT
            ? eglMakeCurrent(previousDisplay, previousDraw, previousRead, previousContext)
            : eglMakeCurrent(egl_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        if (restored != EGL_TRUE) {
            loge("Xlorie: Unable to restore EGL context after RGBX probe\n");
            eglMakeCurrent(egl_display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
            passed = false;
        }
    }
    if (testSurface != EGL_NO_SURFACE) eglDestroySurface(egl_display, testSurface);
    if (testContext != EGL_NO_CONTEXT) eglDestroyContext(egl_display, testContext);
    if (image != EGL_NO_IMAGE_KHR) eglDestroyImageKHR(egl_display, image);
    if (locked) AHardwareBuffer_unlock(hardwareBuffer, NULL);
    if (hardwareBuffer) AHardwareBuffer_release(hardwareBuffer);
    if (passed) {
        log("Xlorie: RGBX AHardwareBuffer probe passed (format=%u stride=%u legacy=%d)\n",
            description.format, description.stride, legacyRequested);
        *legacy_drawing = legacyRequested;
    }
}

__unused void rendererSetSharedState(struct lorie_shared_server_state* newState) {
    pthread_mutex_lock(&stateLock);
    pendingState = newState;
    stateChanged = true;
    pthread_cond_signal(stateCond);

    while(stateChanged)
        pthread_cond_wait(&stateChangeFinishCond, &stateLock);

    pthread_mutex_unlock(&stateLock);
}

void rendererAddBuffer(LorieBuffer* buf) {
    pthread_spin_lock(&bufferLock);
    LorieBuffer_addToList(buf, &addedBuffers);
    pthread_cond_signal(stateCond);
    pthread_spin_unlock(&bufferLock);
}

void rendererRemoveBuffer(uint64_t id) {
    pthread_spin_lock(&bufferLock);
    LorieBuffer* buf = LorieBufferList_findById(&addedBuffers, id);
    if (buf) {
        // Buffer was not attached to GL yet, it is safe to release it now.
        LorieBuffer_removeFromList(buf);
        LorieBuffer_release(buf);
    }
    else {
        buf = LorieBufferList_findById(&buffers, id);
        if (buf) {
            // The buffer is attached to GL so we should release it from renderer thread.
            LorieBuffer_removeFromList(buf);
            LorieBuffer_addToList(buf, &removedBuffers);
        }
    }
    pthread_spin_unlock(&bufferLock);
}

void rendererRemoveAllBuffers(void) {
    LorieBuffer *buf = NULL;

    pthread_spin_lock(&bufferLock);
    while ((buf = LorieBufferList_first(&addedBuffers))) {
        // These buffers are not yet attached to GL, it is safe to release them
        LorieBuffer_removeFromList(buf);
        LorieBuffer_release(buf);
    }
    while ((buf = LorieBufferList_first(&buffers))) {
        // These buffers are attached to GL, we must release them from renderer thread.
        LorieBuffer_removeFromList(buf);
        LorieBuffer_addToList(buf, &removedBuffers);
    }
    pthread_spin_unlock(&bufferLock);
}

void rendererSetWindow(JNIEnv *env, __unused jobject thiz, jobject jsfc) {
    ANativeWindow* newWin = jsfc ? ANativeWindow_fromSurface(env, jsfc) : NULL;
    // fromSurface already acquires one reference. Transfer that reference to pendingWin,
    // then win; replacement/teardown releases it exactly once in releaseWinAndSurface.

    pthread_mutex_lock(&stateLock);
    if (newWin && pendingWin == newWin) {
        ANativeWindow_release(newWin);
        pthread_mutex_unlock(&stateLock);
        return;
    }

    if (pendingWin)
        ANativeWindow_release(pendingWin);

    pendingWin = newWin;
    windowChanged = TRUE;
    /*
     * The Java view owns the logical X11 viewport.  A Surface recreation is
     * common while the embedded server reconnects, and does not necessarily
     * result in another viewport callback.  Keep the last known size so a
     * newly connected server allocates its root buffer for the same drawable
     * area instead of the full Surface (which includes the terminal toolbar).
     */

    pthread_cond_signal(stateCond);

    // We should wait until renderer destroys EGLSurface before SurfaceCallback::surfaceDestroyed finishes
    // Otherwise we will have weird errors like
    // `freeAllBuffers: 1 buffers were freed while being dequeued!`
    // or
    // `query: BufferQueue has been abandoned`
    while(windowChanged)
        pthread_cond_wait(&stateChangeFinishCond, &stateLock);

    pthread_mutex_unlock(&stateLock);
}

static inline __always_inline void releaseWinAndSurface(ANativeWindow** anw, EGLSurface *esfc) {
    if (esfc && *esfc && *esfc != defaultSfc) {
        // Requeue the dequeued buffer, causes flickering during window reconfiguring
        eglSwapBuffers(egl_display, *esfc);
        if (eglMakeCurrent(egl_display, defaultSfc, defaultSfc, ctx) != EGL_TRUE)
            return vprintEglError("eglMakeCurrent failed (EGL_NO_SURFACE)", __LINE__);
        if (eglDestroySurface(egl_display, *esfc) != EGL_TRUE)
            return vprintEglError("eglDestoySurface failed", __LINE__);
        *esfc = defaultSfc;
    }

    if (anw && *anw && *anw != defaultWin) {
        ANativeWindow_release(*anw);
        *anw = defaultWin;
    }
}

void rendererSetViewport(__unused JNIEnv *env, __unused jclass clazz, int x, int y, int w, int h, int ew, int eh) {
    pthread_mutex_lock(&stateLock);
    viewportX = x;
    viewportY = y;
    viewportW = w;
    viewportH = h;
    if (expectedW != ew || expectedH != eh)
        externalGeometryGeneration++;
    expectedW = ew;
    expectedH = eh;
    reportedViewportX = reportedViewportY = reportedViewportW = reportedViewportH = -1;
    reportedSourceLeft = reportedSourceTop = reportedSourceWidth = reportedSourceHeight = -1.f;
    if (state)
        state->drawRequested = true;
    pthread_cond_signal(stateCond);
    pthread_mutex_unlock(&stateLock);
}

jlong rendererGetPresentedFrameCount(__unused JNIEnv *env, __unused jclass clazz) {
    return (jlong) __atomic_load_n(&presentedFrameCount, __ATOMIC_RELAXED);
}

void rendererSetZoom(__unused JNIEnv *env, __unused jclass clazz, int percent) {
    pthread_mutex_lock(&stateLock);
    zoomPercent = percent < 100 ? 100 : (percent > 400 ? 400 : percent);
    reportedViewportX = reportedViewportY = reportedViewportW = reportedViewportH = -1;
    reportedSourceLeft = reportedSourceTop = reportedSourceWidth = reportedSourceHeight = -1.f;
    if (zoomPercent == 100)
        zoomSourceLeft = zoomSourceTop = 0.f;
    if (state)
        state->drawRequested = true;
    pthread_cond_signal(stateCond);
    pthread_mutex_unlock(&stateLock);
}

void rendererGetExpectedSize(int *width, int *height) {
    pthread_mutex_lock(&stateLock);
    if (width)
        *width = expectedW;
    if (height)
        *height = expectedH;
    pthread_mutex_unlock(&stateLock);
}

void rendererRefreshContext(void) {
    int width = pendingWin ? ANativeWindow_getWidth(pendingWin) : 0;
    int height = pendingWin ? ANativeWindow_getHeight(pendingWin) : 0;
    log("rendererSetWindow %p %d %d", pendingWin, width, height);

    releaseWinAndSurface(&win, &sfc);

    if (pendingWin && (width <= 0 || height <= 0)) {
        log("Xlorie: We've got invalid surface. Probably it became invalid before we started working with it.\n");
        releaseWinAndSurface(&pendingWin, NULL);
    }

    win = pendingWin;
    pendingWin = NULL;
    windowChanged = FALSE;

    if (!win) {
        firstFrameReported = true;
        win = defaultWin;
        eglMakeCurrent(egl_display, defaultSfc, defaultSfc, ctx);
        if (state)
            state->surfaceAvailable = false;
        return;
    }

    sfc = eglCreateWindowSurface(egl_display, cfg, win, NULL);
    if (sfc == EGL_NO_SURFACE)
        return vprintEglError("eglCreateWindowSurface failed", __LINE__);

    if (eglMakeCurrent(egl_display, sfc, sfc, ctx) != EGL_TRUE) {
        if (state)
            state->surfaceAvailable = false;
        return vprintEglError("eglMakeCurrent failed", __LINE__);
    }

    eglSwapInterval(egl_display, 0);
    firstFrameReported = false;

    // We should redraw image at least once right after surface change
    if (state) {
        state->surfaceAvailable = state->drawRequested = state->cursor.updated = win != defaultWin;
        // The previous Surface's frame has already been presented. Its producer may be
        // idle, so repaint the cached buffer on this Surface without waiting for a new frame.
        state->waitForNextFrame = false;
    }

    glViewport(0, 0, ANativeWindow_getWidth(win), ANativeWindow_getHeight(win));
    log("Xlorie: new surface applied: %p\n", sfc);
}

static void drawRegion(GLuint id, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, uint8_t flip);
static void drawCursor(float displayWidth, float displayHeight, float sourceLeft, float sourceTop);

// Drains the deferred GPU copy queue (filled by present_execute_copy) into the root texture via
// an FBO. Assumes the caller holds state->lock and will flush/fence before unlocking - returns
// the highest drained serial WITHOUT publishing it to completedSerial, since the caller must only
// do that after the fence confirms the GPU actually finished (not just submitted) the draws;
// publishing early would let the client's next write race our still-in-flight read.
// Looks up a registered buffer by id, waiting briefly (bounded) if it hasn't arrived over the
// async registration socket yet instead of busy-spinning the outer loop.
static LorieBuffer *rendererFindBufferWithRetry(uint64_t id) {
    LorieBuffer *buf;
    int attempt;

    pthread_spin_lock(&bufferLock);
    buf = LorieBufferList_findById(&buffers, id);
    if (!buf && (buf = LorieBufferList_findById(&addedBuffers, id))) {
        LorieBuffer_attachToGL(buf);
        LorieBuffer_addToList(buf, &buffers);
    }
    pthread_spin_unlock(&bufferLock);

    for (attempt = 0; attempt < 20 && !buf; attempt++) {
        usleep(5000);
        pthread_spin_lock(&bufferLock);
        buf = LorieBufferList_findById(&buffers, id);
        if (!buf && (buf = LorieBufferList_findById(&addedBuffers, id))) {
            LorieBuffer_attachToGL(buf);
            LorieBuffer_addToList(buf, &buffers);
        }
        pthread_spin_unlock(&bufferLock);
    }
    return buf;
}

static uint64_t rendererApplyPendingGpuCopiesLocked(void) {
    bool fboSetUp = false;
    uint64_t lastSerial = 0;
    uint64_t boundDstId = 0;
    GLint prevViewport[4];

    if (!state || state->gpuCopyQueue.readIndex == state->gpuCopyQueue.writeIndex)
        return 0;

    while (state->gpuCopyQueue.readIndex != state->gpuCopyQueue.writeIndex) {
        LorieGpuCopyEntry entry = state->gpuCopyQueue.entries[state->gpuCopyQueue.readIndex % LORIE_GPU_COPY_QUEUE_CAPACITY];
        LorieBuffer *src = rendererFindBufferWithRetry(entry.srcBufferId);
        LorieBuffer *dst = rendererFindBufferWithRetry(entry.dstBufferId);

        if (!src)
            log("rendererApplyPendingGpuCopies: source buffer %llu not found after waiting, skipping\n", (unsigned long long) entry.srcBufferId);
        if (!dst)
            log("rendererApplyPendingGpuCopies: destination buffer %llu not found after waiting, skipping\n", (unsigned long long) entry.dstBufferId);

        if (!src || !dst) gpuCopyFailures++;
        if (src && dst) {
            const LorieBuffer_Desc *srcDesc = LorieBuffer_description(src);
            const LorieBuffer_Desc *dstDesc = LorieBuffer_description(dst);
            int i;

            if (!fboSetUp) {
                glGetIntegerv(GL_VIEWPORT, prevViewport);
                if (!gpuCopyFbo)
                    glGenFramebuffers(1, &gpuCopyFbo);
                glBindFramebuffer(GL_FRAMEBUFFER, gpuCopyFbo);
                fboSetUp = true;
            }
            // Different entries can target different pixmaps (root, or a Composite-redirected
            // window's own backing pixmap); only rebind the FBO's attachment when it changes.
            if (boundDstId != entry.dstBufferId) {
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, LorieBuffer_getGLTextureId(dst), 0);
                glViewport(0, 0, dstDesc->width, dstDesc->height);
                boundDstId = entry.dstBufferId;

                // Diagnostic: GLES2 has no glGetTexLevelParameteriv, so ask the AHardwareBuffer
                // itself what it was actually allocated as, instead of trusting our own desc.
                {
                    static uint64_t dstSizeLogCount = 0;
                    if (lorieDebugEnabled && (dstSizeLogCount++ & 15) == 0 && dstDesc->buffer) {
                        AHardwareBuffer_Desc realDstDesc;
                        AHardwareBuffer_describe(dstDesc->buffer, &realDstDesc);
                        loge("gpucopy dst texId=%u real AHB size %ux%u stride=%u vs LorieBuffer desc %dx%d\n",
                             LorieBuffer_getGLTextureId(dst), realDstDesc.width, realDstDesc.height,
                             realDstDesc.stride, dstDesc->width, dstDesc->height);
                    }
                }
            }

            LorieBuffer_bindTexture(src);
            {
                static uint64_t srcSizeLogCount = 0;
                if (lorieDebugEnabled && (srcSizeLogCount++ & 15) == 0 && srcDesc->buffer) {
                    AHardwareBuffer_Desc realSrcDesc;
                    AHardwareBuffer_describe(srcDesc->buffer, &realSrcDesc);
                    loge("gpucopy src texId=%u real AHB size %ux%u stride=%u vs LorieBuffer desc %dx%d (stride=%d)\n",
                         LorieBuffer_getGLTextureId(src), realSrcDesc.width, realSrcDesc.height,
                         realSrcDesc.stride, srcDesc->width, srcDesc->height, srcDesc->stride);
                }
            }
            for (i = 0; i < entry.numRects; i++) {
                LorieGpuCopyRect r = entry.rects[i];
                float x0 = 2.f * (float) (r.x1 + entry.xOff) / (float) dstDesc->width - 1.f;
                float x1 = 2.f * (float) (r.x2 + entry.xOff) / (float) dstDesc->width - 1.f;
                // FBO writes and on-screen draws use opposite y conventions here, unlike x.
                float y0 = 1.f - 2.f * (float) (r.y1 + entry.yOff) / (float) dstDesc->height;
                float y1 = 1.f - 2.f * (float) (r.y2 + entry.yOff) / (float) dstDesc->height;
                // EGLImage-backed textures sample by logical width regardless of row stride;
                // only our own CPU-uploaded LORIEBUFFER_FD texture is stride-wide.
                float srcUvDivisor = srcDesc->type == LORIEBUFFER_FD ? (float) srcDesc->stride : (float) srcDesc->width;
                float u0 = (float) r.x1 / srcUvDivisor;
                float u1 = (float) r.x2 / srcUvDivisor;
                float v0 = (float) r.y1 / (float) srcDesc->height;
                float v1 = (float) r.y2 / (float) srcDesc->height;
                // Vulkan textures sample canonical RGBA, including BGRA EGLImages.
                // Encode those colors for Xorg's BGR content in an RGBA/RGBX target;
                // the existing final display swizzle will then recover the colors.
                // Ordinary Xorg copies already carry that content convention.
                uint8_t needsSwizzle = entry.sourceEncoding == LORIE_GPU_COPY_VULKAN_COLORS
                    ? LorieBuffer_isRgba(dst)
                    : LorieBuffer_isRgba(src) != LorieBuffer_isRgba(dst);
                if (lorieDebugEnabled) log("rendererApplyPendingGpuCopies: rect (%d,%d)-(%d,%d) off=(%d,%d) -> ndc=(%.3f,%.3f)-(%.3f,%.3f) uv=(%.3f,%.3f)-(%.3f,%.3f) srcTex=%u dstTex=%u sourceEncoding=%u swizzle=%d\n",
                    r.x1, r.y1, r.x2, r.y2, entry.xOff, entry.yOff, x0, y0, x1, y1, u0, v0, u1, v1,
                    LorieBuffer_getGLTextureId(src), LorieBuffer_getGLTextureId(dst), entry.sourceEncoding, needsSwizzle);
                drawRegion(0, x0, y0, x1, y1, u0, v0, u1, v1, needsSwizzle);
            }
        }

        lastSerial = entry.serial;
        state->gpuCopyQueue.readIndex++;
    }

    if (fboSetUp) {
        glBindFramebuffer(GL_FRAMEBUFFER, 0);
        glViewport(prevViewport[0], prevViewport[1], prevViewport[2], prevViewport[3]);
    }
    return lastSerial;
}

// Standalone entry point used by the renderer thread's main loop. Used when no redraw is going to
// happen on this tick (rare for GPU copies in practice, since scheduling one also marks damage
// non-empty - see lorieTryScheduleGpuCopy), so it has to take the lock and fence/unlock itself.
static void rendererApplyPendingGpuCopies(void) {
    uint64_t serial;
    if (!state || state->gpuCopyQueue.readIndex == state->gpuCopyQueue.writeIndex)
        return;
    lorie_mutex_lock(&state->lock, &state->lockingPid);
    serial = rendererApplyPendingGpuCopiesLocked();
    if (serial) {
        EGLSync fence = eglCreateSyncKHR(egl_display, EGL_SYNC_FENCE_KHR, NULL);
        glFlush();
        eglClientWaitSyncKHR(egl_display, fence, 0, EGL_FOREVER);
        eglDestroySyncKHR(egl_display, fence);
        // Only now that the GPU has actually finished (not just been told to start) is it safe to
        // let present_execute_copy release/idle the source pixmap back to the client.
        state->gpuCopyQueue.completedSerial = serial;
        notifyGpuCopyDone();
    }
    lorie_mutex_unlock(&state->lock, &state->lockingPid);
}

void rendererRedrawLocked(bool* waitingForBuffers) {
    float xfactor = 1.f;
    LorieBuffer_Desc *desc = NULL;
    EGLSync fence;
    // The buffer will not be released until this function ends, but main thread can modify buffer list
    pthread_spin_lock(&bufferLock);
    LorieBuffer *buffer = LorieBufferList_findById(&buffers, state->rootWindowTextureID);
    // Probably X server requested us to draw removed buffer and immediately requested to remove it. Let's display it one last time.
    if (!buffer)
        buffer = LorieBufferList_findById(&removedBuffers, state->rootWindowTextureID);
    if (!buffer)
        *waitingForBuffers = true;
    pthread_spin_unlock(&bufferLock);
    if (!buffer) {
        log("Buffer %llu not found", (unsigned long long) state->rootWindowTextureID);
        return;
    }

    desc = LorieBuffer_description(buffer);

    int alignedExpectedW = expectedW - (expectedW % CVT_H_GRANULARITY);

    if (!externalBufferMode && (!expectedW || !expectedH || desc->height != expectedH ||
        (desc->width != alignedExpectedW && desc->width != expectedW))) {
        log("Buffer %llu is not of expected size, expecting %dx%d or %dx%d, got %dx%d",
            (unsigned long long) state->rootWindowTextureID, alignedExpectedW, expectedH, expectedW, expectedH,
            desc->width, desc->height);
        // Otherwise rendererShouldWait sees drawRequested still set and busy-spins retrying this
        // same mismatch instead of waiting for the next real trigger (e.g. the pending resize).
        state->drawRequested = FALSE;
        return;
    }

    int surfaceW = ANativeWindow_getWidth(win);
    int surfaceH = ANativeWindow_getHeight(win);
    int renderViewportX = viewportX, renderViewportY = viewportY, renderViewportW = viewportW, renderViewportH = viewportH;
    float destinationScaleX = 1.f, destinationScaleY = 1.f;
    if (zoomPercent > 100 && viewportW > 0 && viewportH > 0) {
        float requestedScale = (float) zoomPercent / 100.f;
        float centerX = (float) viewportX + (float) viewportW / 2.f;
        float centerY = (float) viewportY + (float) viewportH / 2.f;
        float maxW = 2.f * fminf(centerX, (float) surfaceW - centerX);
        float maxH = 2.f * fminf(centerY, (float) surfaceH - centerY);
        destinationScaleX = fminf(requestedScale, maxW / (float) viewportW);
        destinationScaleY = fminf(requestedScale, maxH / (float) viewportH);
        if (destinationScaleX < 1.f)
            destinationScaleX = 1.f;
        if (destinationScaleY < 1.f)
            destinationScaleY = 1.f;

        renderViewportW = (int) ((float) viewportW * destinationScaleX + 0.5f);
        renderViewportH = (int) ((float) viewportH * destinationScaleY + 0.5f);
        renderViewportX = (int) (centerX - (float) renderViewportW / 2.f + 0.5f);
        renderViewportY = (int) (centerY - (float) renderViewportH / 2.f + 0.5f);
    }

    glDisable(GL_SCISSOR_TEST);
    glViewport(0, 0, surfaceW, surfaceH);
    glClearColor(0.f, 0.f, 0.f, 1.f);
    glClear(GL_COLOR_BUFFER_BIT);
    glViewport(renderViewportX, surfaceH - renderViewportY - renderViewportH, renderViewportW, renderViewportH);
    float sourceLeft = 0.f, sourceTop = 0.f;
    float sourceWidth = (float) desc->width, sourceHeight = (float) desc->height;
    float logicalSourceWidth = (float) expectedW, logicalSourceHeight = (float) expectedH;
    if (zoomPercent > 100) {
        float requestedScale = (float) zoomPercent / 100.f;
        sourceWidth = (float) expectedW * destinationScaleX / requestedScale;
        sourceHeight = (float) expectedH * destinationScaleY / requestedScale;
        logicalSourceWidth = sourceWidth;
        logicalSourceHeight = sourceHeight;
        // Keep the zoomed region stable while the cursor stays inside the central 90%.
        // Only pan when the cursor enters this 5% edge band near any side.
        float edgeX = sourceWidth * 0.05f;
        float edgeY = sourceHeight * 0.05f;
        float cursorX = (float) state->cursor.x;
        float cursorY = (float) state->cursor.y;

        if (cursorX < zoomSourceLeft + edgeX)
            zoomSourceLeft = cursorX - edgeX;
        else if (cursorX > zoomSourceLeft + sourceWidth - edgeX)
            zoomSourceLeft = cursorX - sourceWidth + edgeX;

        if (cursorY < zoomSourceTop + edgeY)
            zoomSourceTop = cursorY - edgeY;
        else if (cursorY > zoomSourceTop + sourceHeight - edgeY)
            zoomSourceTop = cursorY - sourceHeight + edgeY;

        if (zoomSourceLeft < 0.f)
            zoomSourceLeft = 0.f;
        else if (zoomSourceLeft + sourceWidth > (float) expectedW)
            zoomSourceLeft = (float) expectedW - sourceWidth;

        if (zoomSourceTop < 0.f)
            zoomSourceTop = 0.f;
        else if (zoomSourceTop + sourceHeight > (float) expectedH)
            zoomSourceTop = (float) expectedH - sourceHeight;

        sourceLeft = zoomSourceLeft;
        sourceTop = zoomSourceTop;
    } else
        zoomSourceLeft = zoomSourceTop = 0.f;

    reportRendererViewport(renderViewportX, renderViewportY, renderViewportW, renderViewportH,
                           sourceLeft, sourceTop, logicalSourceWidth, logicalSourceHeight);

    // We should signal X server to not use root window while we actively copy it
    lorie_mutex_lock(&state->lock, &state->lockingPid);
    // Share this draw's flush+fence below instead of a separate round trip per frame.
    uint64_t gpuCopySerial = rendererApplyPendingGpuCopiesLocked();
    state->drawRequested = FALSE;

    LorieBuffer_bindTexture(buffer);
    if (desc->type == LORIEBUFFER_FD)
        xfactor = (float) desc->width/(float) desc->stride;
    drawRegion(0, -1.f, -1.f, 1.f, 1.f,
               sourceLeft / (float) desc->width * xfactor, sourceTop / (float) desc->height,
               (sourceLeft + sourceWidth) / (float) desc->width * xfactor,
               (sourceTop + sourceHeight) / (float) desc->height,
               LorieBuffer_isRgba(buffer));
    fence = eglCreateSyncKHR(egl_display, EGL_SYNC_FENCE_KHR, NULL);
    glFlush();

    if (state->cursor.updated) {
        log("Xlorie: updating cursor\n");
        lorie_mutex_lock(&state->cursor.lock, &state->cursor.lockingPid);
        state->cursor.updated = false;
        bindTexture(cursor.id);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, (GLsizei) state->cursor.width, (GLsizei) state->cursor.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, state->cursor.bits);
        lorie_mutex_unlock(&state->cursor.lock, &state->cursor.lockingPid);
    }

    state->cursor.moved = FALSE;
    drawCursor(sourceWidth, sourceHeight, sourceLeft, sourceTop);
    glFlush();

    // Wait until root window drawing is finished before giving control back to X server
    eglClientWaitSyncKHR(egl_display, fence, 0, EGL_FOREVER);
    eglDestroySyncKHR(egl_display, fence);
    state->waitForNextFrame = true;
    lorie_mutex_unlock(&state->lock, &state->lockingPid);

    if (eglSwapBuffers(egl_display, sfc) != EGL_TRUE)
        printEglError("Failed to swap buffers", __LINE__);
    else if (__atomic_add_fetch(&presentedFrameCount, 1, __ATOMIC_RELAXED) && !firstFrameReported && rendererEnv && lorieViewClass && onRendererFramePresentedMethod) {
        firstFrameReported = true;
        (*rendererEnv)->CallStaticVoidMethod(rendererEnv, lorieViewClass, onRendererFramePresentedMethod);
        if ((*rendererEnv)->ExceptionCheck(rendererEnv)) {
            (*rendererEnv)->ExceptionDescribe(rendererEnv);
            (*rendererEnv)->ExceptionClear(rendererEnv);
        }
    }
    // Perform a little drawing operation to make sure the next buffer is ready on the next invocation of drawing
    glEnable(GL_SCISSOR_TEST);
    glScissor(0, 0, 1, 1);
    glClearColor(0, 0, 0, 0);
    glClear(GL_COLOR_BUFFER_BIT);
    glDisable(GL_SCISSOR_TEST);
    fence = eglCreateSyncKHR(egl_display, EGL_SYNC_FENCE_KHR, NULL);
    eglClientWaitSyncKHR(egl_display, fence, EGL_SYNC_FLUSH_COMMANDS_BIT_KHR, EGL_FOREVER);
    eglDestroySyncKHR(egl_display, fence);

    state->renderedFrames++;
}

/* On-demand root capture. Request/response waiters never wait on the renderer's
 * shared wakeup condition, and own no GL objects. All readback stays on GL thread. */
typedef struct {
    uint64_t serial, connection;
    int maxEdge, width, height, rootWidth, rootHeight;
    uint64_t geometry;
    uint32_t *pixels;
    bool done, compositor;
} RootCapture;
static RootCapture *rootCapture;
static pthread_cond_t rootCaptureFinished = PTHREAD_COND_INITIALIZER;

static void rootCaptureError(JNIEnv *env, const char *message) {
    jclass error = (*env)->FindClass(env, "java/io/IOException");
    if (error) (*env)->ThrowNew(env, error, message);
}

/* The compositor uses the renderer's configured output dimensions for absolute input.
 * Only publish a mapping when the active buffer has exactly those dimensions. */
static bool externalRootGeometry(int64_t values[3]) {
    uint64_t id = __atomic_load_n(&state->rootWindowTextureID, __ATOMIC_ACQUIRE);
    pthread_spin_lock(&bufferLock);
    LorieBuffer *buffer = LorieBufferList_findById(&buffers, id);
    const LorieBuffer_Desc *desc = buffer ? LorieBuffer_description(buffer) : NULL;
    bool valid = desc && desc->width == expectedW && desc->height == expectedH &&
        id == __atomic_load_n(&state->rootWindowTextureID, __ATOMIC_ACQUIRE);
    if (valid) {
        values[0] = expectedW;
        values[1] = expectedH;
        values[2] = externalGeometryGeneration;
    }
    pthread_spin_unlock(&bufferLock);
    return valid;
}

jlongArray rendererRootGeometry(JNIEnv *env, __unused jclass cls, jboolean compositor) {
    int64_t values[3];
    pthread_mutex_lock(&stateLock);
    bool x11 = state && !stateChanged && lorieRootGeometryRead((struct lorie_shared_server_state*)state, values);
    bool valid = compositor ? state && !stateChanged && externalBufferMode && !x11 && externalRootGeometry(values) : x11;
    pthread_mutex_unlock(&stateLock);
    if (!valid) return NULL;
    jlongArray result = (*env)->NewLongArray(env, 3);
    if (result) (*env)->SetLongArrayRegion(env, result, 0, 3, (const jlong*)values);
    return result;
}

jintArray rendererCaptureRoot(JNIEnv *env, __unused jclass cls, jint maxEdge, jlong serial, jlong connection, jboolean allowCompositor, jobject cancellation) {
    RootCapture capture = { .serial = (uint64_t)serial, .connection = (uint64_t)connection, .maxEdge = maxEdge };
    if (maxEdge < 256 || maxEdge > 1600 || serial <= 0) {
        rootCaptureError(env, "Invalid root capture request"); return NULL;
    }
    jclass cancellationClass = cancellation ? (*env)->GetObjectClass(env, cancellation) : NULL;
    jmethodID isCancelled = cancellationClass ? (*env)->GetMethodID(env, cancellationClass, "get", "()Z") : NULL;
    if (!isCancelled || (*env)->CallBooleanMethod(env, cancellation, isCancelled)) return NULL;
    pthread_mutex_lock(&stateLock);
    int64_t geometry[3];
    bool needsCompositor = externalBufferMode && state &&
        !lorieRootGeometryRead((struct lorie_shared_server_state*)state, geometry);
    if (rootCapture || !state || stateChanged || (needsCompositor && !allowCompositor) ||
        capture.connection != lorieEventGeneration()) {
        pthread_mutex_unlock(&stateLock);
        rootCaptureError(env, "X11 root capture unavailable or busy"); return NULL;
    }
    rootCapture = &capture;
    capture.compositor = needsCompositor;
    lorieEvent event = { .rootSnapshot = { .t = EVENT_ROOT_SNAPSHOT, .serial = capture.serial } };
    // Compositors publish the active output directly under the shared state lock.
    bool sent = capture.compositor || lorieSendEventToActiveConnection(&event, NULL, 0);
    struct timespec deadline;
    clock_gettime(CLOCK_REALTIME, &deadline);
    deadline.tv_sec += 6;
    // Timed wakeups also check cancellation/connection without sharing or stealing stateCond.
    while (sent && !capture.done && capture.connection == lorieEventGeneration() &&
           !(*env)->CallBooleanMethod(env, cancellation, isCancelled)) {
        struct timespec now, wake;
        clock_gettime(CLOCK_REALTIME, &now);
        if (now.tv_sec > deadline.tv_sec || (now.tv_sec == deadline.tv_sec && now.tv_nsec >= deadline.tv_nsec)) break;
        wake = now; wake.tv_nsec += 100000000;
        if (wake.tv_nsec >= 1000000000) { wake.tv_sec++; wake.tv_nsec -= 1000000000; }
        pthread_cond_signal(stateCond);
        pthread_cond_timedwait(&rootCaptureFinished, &stateLock, &wake);
    }
    if (state && !capture.compositor && capture.connection == lorieEventGeneration())
        __atomic_store_n(&state->rootSnapshot.completedSerial, capture.serial, __ATOMIC_RELEASE);
    rootCapture = NULL;
    bool valid = capture.done && capture.pixels && !stateChanged &&
        capture.connection == lorieEventGeneration() &&
        !(*env)->CallBooleanMethod(env, cancellation, isCancelled);
    pthread_mutex_unlock(&stateLock);
    jintArray result = NULL;
    if (valid) {
        // Single object carries atomic pixels + geometry; int ARGB values are endian independent.
        jint header[9] = {capture.width, capture.height, capture.rootWidth, capture.rootHeight,
            (jint)capture.geometry, (jint)(capture.geometry >> 32), (jint)capture.serial, (jint)(capture.serial >> 32),
            capture.compositor};
        result = (*env)->NewIntArray(env, capture.width * capture.height + 9);
        if (result) {
            (*env)->SetIntArrayRegion(env, result, 0, 9, header);
            (*env)->SetIntArrayRegion(env, result, 9, capture.width * capture.height, (jint*)capture.pixels);
        }
    } else rootCaptureError(env, "X11 root capture cancelled, changed or timed out; request a fresh frame");
    free(capture.pixels);
    return result;
}

/* stateLock and state->lock held. Buffer membership is pinned through the entire
 * draw/readback; ordinary same-size buffer swaps do not change root geometry. */
static void rendererCaptureRootLocked(void) {
    RootCapture *capture = rootCapture;
    if (!capture || capture->done || !state) return;
    if (capture->connection != lorieEventGeneration() || (capture->compositor && !externalBufferMode)) {
        capture->done = true; pthread_cond_signal(&rootCaptureFinished); return;
    }
    if (!capture->compositor &&
        __atomic_load_n(&state->rootSnapshot.serial, __ATOMIC_ACQUIRE) != capture->serial) return;
    lorie_mutex_lock(&state->lock, &state->lockingPid);
    LorieBuffer *buffer = NULL;
    if (capture->compositor && state->renderedFrames) {
        pthread_spin_lock(&bufferLock);
        buffer = LorieBufferList_findById(&buffers, state->rootWindowTextureID);
        LorieBuffer_acquire(buffer);
        pthread_spin_unlock(&bufferLock);
    } else if (!capture->compositor && state->rootSnapshot.generation == state->rootGeometry.generation &&
        state->rootSnapshot.width == state->rootGeometry.width && state->rootSnapshot.height == state->rootGeometry.height) {
        // Buffer registration travels on an asynchronous FD channel. Give it a bounded
        // chance to arrive; absence is a failed capture, never an old-frame fallback.
        for (int attempt = 0; attempt < 20 && !buffer; attempt++) {
            pthread_spin_lock(&bufferLock);
            buffer = LorieBufferList_findById(&buffers, state->rootSnapshot.bufferId);
            if (!buffer) buffer = LorieBufferList_findById(&removedBuffers, state->rootSnapshot.bufferId);
            if (!buffer && (buffer = LorieBufferList_findById(&addedBuffers, state->rootSnapshot.bufferId))) {
                LorieBuffer_attachToGL(buffer);
                LorieBuffer_addToList(buffer, &buffers);
            }
            LorieBuffer_acquire(buffer);
            pthread_spin_unlock(&bufferLock);
            if (!buffer) usleep(5000);
        }
    }
    if (buffer) {
        const LorieBuffer_Desc *desc = LorieBuffer_description(buffer);
        capture->rootWidth = capture->compositor ? expectedW : state->rootSnapshot.width;
        capture->rootHeight = capture->compositor ? expectedH : state->rootSnapshot.height;
        capture->geometry = capture->compositor ? externalGeometryGeneration : state->rootSnapshot.generation;
        if (desc->width == capture->rootWidth && desc->height == capture->rootHeight) {
            double scale = fmin(1., (double)capture->maxEdge / fmax(desc->width, desc->height));
            capture->width = fmax(1., floor(desc->width * scale + .5));
            capture->height = fmax(1., floor(desc->height * scale + .5));
            size_t size = (size_t)capture->width * capture->height * 4;
            uint8_t *rgba = malloc(size);
            capture->pixels = malloc(size);
            GLint oldFbo, oldTexture, oldActive, oldProgram, oldViewport[4], oldPack;
            GLboolean scissor = glIsEnabled(GL_SCISSOR_TEST), blend = glIsEnabled(GL_BLEND);
            glGetIntegerv(GL_FRAMEBUFFER_BINDING, &oldFbo); glGetIntegerv(GL_VIEWPORT, oldViewport);
            glGetIntegerv(GL_ACTIVE_TEXTURE, &oldActive); glActiveTexture(GL_TEXTURE0);
            glGetIntegerv(GL_TEXTURE_BINDING_2D, &oldTexture); glGetIntegerv(GL_CURRENT_PROGRAM, &oldProgram);
            glGetIntegerv(GL_PACK_ALIGNMENT, &oldPack);
            glDisable(GL_SCISSOR_TEST); glDisable(GL_BLEND);
            // Finish pending Present copies before sampling, while retaining the shared lock.
            uint64_t failuresBefore = gpuCopyFailures;
            uint64_t copySerial = rendererApplyPendingGpuCopiesLocked();
            GLuint texture = 0, fbo = 0;
            if (rgba && capture->pixels) {
                glGenTextures(1, &texture); glBindTexture(GL_TEXTURE_2D, texture);
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, capture->width, capture->height, 0, GL_RGBA, GL_UNSIGNED_BYTE, NULL);
                glGenFramebuffers(1, &fbo); glBindFramebuffer(GL_FRAMEBUFFER, fbo);
                glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, texture, 0);
                if (glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) {
                    glViewport(0, 0, capture->width, capture->height);
                    LorieBuffer_bindTexture(buffer);
                    float u = desc->type == LORIEBUFFER_FD ? (float)desc->width / desc->stride : 1.f;
                    drawRegion(0, -1.f, -1.f, 1.f, 1.f, 0.f, 0.f, u, 1.f, LorieBuffer_isRgba(buffer));
                    glPixelStorei(GL_PACK_ALIGNMENT, 1);
                    glReadPixels(0, 0, capture->width, capture->height, GL_RGBA, GL_UNSIGNED_BYTE, rgba);
                    if (glGetError() == GL_NO_ERROR && failuresBefore == gpuCopyFailures) {
                        for (int y = 0; y < capture->height; y++) for (int x = 0; x < capture->width; x++) {
                            uint8_t *p = rgba + ((capture->height - 1 - y) * capture->width + x) * 4;
                            capture->pixels[y * capture->width + x] = 0xff000000u | ((uint32_t)p[0]<<16) | ((uint32_t)p[1]<<8) | p[2];
                        }
                    } else { free(capture->pixels); capture->pixels = NULL; }
                } else { free(capture->pixels); capture->pixels = NULL; }
            } else { free(capture->pixels); capture->pixels = NULL; }
            // Readback normally synchronizes. Fence also covers copies on all failure paths.
            EGLSync fence = eglCreateSyncKHR(egl_display, EGL_SYNC_FENCE_KHR, NULL);
            glFlush();
            EGLint waited = fence != EGL_NO_SYNC_KHR ? eglClientWaitSyncKHR(egl_display, fence, EGL_SYNC_FLUSH_COMMANDS_BIT_KHR, EGL_FOREVER_KHR) : EGL_FALSE;
            if (fence != EGL_NO_SYNC_KHR) eglDestroySyncKHR(egl_display, fence);
            if (waited != EGL_CONDITION_SATISFIED_KHR) {
                glFinish(); free(capture->pixels); capture->pixels = NULL;
            }
            if (copySerial) { state->gpuCopyQueue.completedSerial = copySerial; notifyGpuCopyDone(); }
            glBindFramebuffer(GL_FRAMEBUFFER, oldFbo); glDeleteFramebuffers(1, &fbo); glDeleteTextures(1, &texture);
            glBindTexture(GL_TEXTURE_2D, oldTexture); glActiveTexture(oldActive); glUseProgram(oldProgram);
            glViewport(oldViewport[0], oldViewport[1], oldViewport[2], oldViewport[3]);
            glPixelStorei(GL_PACK_ALIGNMENT, oldPack);
            if (scissor) glEnable(GL_SCISSOR_TEST); if (blend) glEnable(GL_BLEND);
            free(rgba);
        }
        LorieBuffer_release(buffer);
    }
    lorie_mutex_unlock(&state->lock, &state->lockingPid);
    if (!capture->compositor)
        __atomic_store_n(&state->rootSnapshot.completedSerial, capture->serial, __ATOMIC_RELEASE);
    capture->done = true;
    pthread_cond_signal(&rootCaptureFinished);
}

static inline __always_inline bool rendererShouldWait(bool *waitingForBuffers) {
    static uint64_t lastRequestedBufferId = 0;
    bool buffersChanged, gpuCopyPending;
    pthread_spin_lock(&bufferLock);
    buffersChanged = !xorg_list_is_empty(&addedBuffers) || !xorg_list_is_empty(&removedBuffers);
    pthread_spin_unlock(&bufferLock);
    gpuCopyPending = state && state->gpuCopyQueue.readIndex != state->gpuCopyQueue.writeIndex;
    bool snapshotReady = rootCapture && !rootCapture->done && state &&
        (rootCapture->compositor || __atomic_load_n(&state->rootSnapshot.serial, __ATOMIC_ACQUIRE) == rootCapture->serial);
    if (stateChanged || windowChanged || buffersChanged || gpuCopyPending || snapshotReady)
        // If there are pending changes we should process them immediately.
        return false;

    if (state) {
        if (lastRequestedBufferId != state->rootWindowTextureID)
            *waitingForBuffers = false;
        lastRequestedBufferId = state->rootWindowTextureID;
    }

    if (!state || !state->surfaceAvailable || state->waitForNextFrame || *waitingForBuffers){
        // Even in the case if there are pending changes, we can not draw it without rendering surface
        return true;
    }

    if (state->drawRequested || state->cursor.moved || state->cursor.updated)
        // X server reported drawing or cursor changes, no need to wait.
        return false;

    // Probably spurious wake, no changes we can work with.
    return true;
}

__noreturn static void* rendererThread(void) {
    LorieBuffer* buf;
    bool waitingForBuffers = false;
    while (true) {
        while (rendererShouldWait(&waitingForBuffers)){
            pthread_cond_wait(stateCond, &stateLock);
        }

        if (stateChanged) {
            struct lorie_shared_server_state* oldState = NULL;
            if (state && pendingState != state)
                oldState = state;

            state = pendingState;
            pendingState = NULL;
            stateChanged = false;
            waitingForBuffers = false;

            if (state) {
                state->surfaceAvailable = win != defaultWin;
                if (state->surfaceAvailable) {
                    state->drawRequested = state->cursor.updated = true;
                    state->waitForNextFrame = false;
                }
            } else if (win != defaultWin) {
                glClearColor(0, 0, 0, 0);
                glClear(GL_COLOR_BUFFER_BIT);
                eglSwapBuffers(egl_display, sfc);
            }

            if (oldState)
                munmap(oldState, sizeof(*oldState));
        }

        if (windowChanged)
            rendererRefreshContext();

        // Attach all pending buffers to GL.
        pthread_spin_lock(&bufferLock);
        while((buf = LorieBufferList_first(&addedBuffers))) {
            LorieBuffer_attachToGL(buf);
            LorieBuffer_addToList(buf, &buffers);
            waitingForBuffers = false;
        }
        pthread_spin_unlock(&bufferLock);

        rendererCaptureRootLocked();
        pthread_cond_signal(&stateChangeFinishCond);
        pthread_mutex_unlock(&stateLock);

        // Prefer a full redraw over the standalone apply below so a pending GPU copy shares one
        // lock+fence with the root/cursor draw, instead of two GPU round trips per frame.
        bool gpuCopyPending = state && state->gpuCopyQueue.readIndex != state->gpuCopyQueue.writeIndex;
        if (state && state->surfaceAvailable && !state->waitForNextFrame &&
            (state->drawRequested || state->cursor.moved || state->cursor.updated || gpuCopyPending))
            rendererRedrawLocked(&waitingForBuffers);
        else if (gpuCopyPending)
            rendererApplyPendingGpuCopies();

        pthread_spin_lock(&bufferLock);
        // Remove all buffers which were attached to GL.
        while((buf = LorieBufferList_first(&removedBuffers))) {
            LorieBuffer_removeFromList(buf);
            LorieBuffer_release(buf);
        }
        pthread_spin_unlock(&bufferLock);
        pthread_mutex_lock(&stateLock);
    }
}

static GLuint loadShader(GLenum shaderType, const char* pSource) {
    GLint compiled = 0, infoLen = 0;
    GLuint shader = glCreateShader(shaderType);
    if (!shader)
        return 0;

    glShaderSource(shader, 1, &pSource, NULL);
    glCompileShader(shader);
    glGetShaderiv(shader, GL_COMPILE_STATUS, &compiled);
    if (compiled)
        return shader;

    glGetShaderiv(shader, GL_INFO_LOG_LENGTH, &infoLen);
    if (infoLen) {
        char buf[infoLen];
        glGetShaderInfoLog(shader, infoLen, NULL, buf);
        log("renderer: Could not compile shader %d:\n%s\n", shaderType, buf);
    }
    glDeleteShader(shader);

    return 0;
}

static GLuint createProgram(const char* p_vertex_source, const char* p_fragment_source) {
    GLuint program, vertexShader, pixelShader;
    GLint linkStatus = GL_FALSE, bufLength = 0;
    vertexShader = loadShader(GL_VERTEX_SHADER, p_vertex_source);
    pixelShader = loadShader(GL_FRAGMENT_SHADER, p_fragment_source);
    if (!pixelShader || !vertexShader) {
        return 0;
    }

    program = glCreateProgram();
    if (!program)
        return 0;

    glAttachShader(program, vertexShader);
    glAttachShader(program, pixelShader);
    glLinkProgram(program);
    glGetProgramiv(program, GL_LINK_STATUS, &linkStatus);
    if (linkStatus == GL_TRUE)
        return program;

    glGetProgramiv(program, GL_INFO_LOG_LENGTH, &bufLength);
    if (bufLength) {
        char buf[bufLength];
        glGetProgramInfoLog(program, bufLength, NULL, buf);
        log("renderer: Could not link program:\n%s\n", buf);
    }
    glDeleteProgram(program);

    return 0;
}

static void drawRegion(GLuint id, float x0, float y0, float x1, float y1, float u0, float v0, float u1, float v1, uint8_t flip) {
    float coords[16] = {
        x0, -y0, u0, v0,
        x1, -y0, u1, v0,
        x0, -y1, u0, v1,
        x1, -y1, u1, v1,
    };

    GLuint p = flip ? gv_pos_bgra : gv_pos, c = flip ? gv_coords_bgra : gv_coords;

    glActiveTexture(GL_TEXTURE0);
    glUseProgram(flip ? g_texture_program_bgra : g_texture_program);
    if (id)
        glBindTexture(GL_TEXTURE_2D, id);

    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, filtering);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, filtering);
    glVertexAttribPointer(p, 2, GL_FLOAT, GL_FALSE, 16, coords);
    glVertexAttribPointer(c, 2, GL_FLOAT, GL_FALSE, 16, &coords[2]);
    glEnableVertexAttribArray(p);
    glEnableVertexAttribArray(c);
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4); checkGlError();
}

__unused static void drawCursor(float displayWidth, float displayHeight, float sourceLeft, float sourceTop) {
    float x, y, w, h;

    if (!state->cursor.width || !state->cursor.height)
        return;

    x = 2.f * ((float) state->cursor.x - sourceLeft - (float) state->cursor.xhot) / displayWidth - 1.f;
    y = 2.f * ((float) state->cursor.y - sourceTop - (float) state->cursor.yhot) / displayHeight - 1.f;
    w = 2.f * (float) state->cursor.width / displayWidth;
    h = 2.f * (float) state->cursor.height / displayHeight;
    glEnable(GL_BLEND);
    glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
    drawRegion(cursor.id, x, y, x + w, y + h, 0.f, 0.f, 1.f, 1.f, false);
    glDisable(GL_BLEND);
}
