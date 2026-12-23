// Exercise the production renderer object against Android EGL/GLES/AHardwareBuffer.
// Linker wrappers inject one failure at a time; no replacement pixel implementation.
#define EGL_EGLEXT_PROTOTYPES
#define GL_GLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <android/hardware_buffer.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/wait.h>
#include <unistd.h>

void rendererTestCapabilities(int *legacy);
static const char *test;
static int ahbs, locks, images, contexts, surfaces, textures, framebuffers;
static int bindCalls, makeCurrentCalls, unlockCalls, readCalls;
static GLenum injectedGlError;
#define IS(name) (!strcmp(test, name))
#define REAL(name) extern __typeof__(name) __real_##name

REAL(eglGetDisplay);
EGLDisplay __wrap_eglGetDisplay(EGLNativeDisplayType display) {
    return IS("display") ? EGL_NO_DISPLAY : __real_eglGetDisplay(display);
}
REAL(eglInitialize);
EGLBoolean __wrap_eglInitialize(EGLDisplay display, EGLint *major, EGLint *minor) {
    return IS("initialize") ? EGL_FALSE : __real_eglInitialize(display, major, minor);
}
REAL(eglBindAPI);
EGLBoolean __wrap_eglBindAPI(EGLenum api) {
    bindCalls++;
    if ((IS("bind-api") && bindCalls == 1) || (IS("restore-api") && bindCalls == 2))
        return EGL_FALSE;
    return __real_eglBindAPI(api);
}
REAL(AHardwareBuffer_allocate);
int __wrap_AHardwareBuffer_allocate(const AHardwareBuffer_Desc *desc, AHardwareBuffer **buffer) {
    if (IS("allocate")) return -1;
    if (IS("allocate-null")) { *buffer = NULL; return 0; }
    int result = __real_AHardwareBuffer_allocate(desc, buffer);
    if (result == 0 && *buffer) ahbs++;
    return result;
}
REAL(AHardwareBuffer_release);
void __wrap_AHardwareBuffer_release(AHardwareBuffer *buffer) {
    ahbs--;
    __real_AHardwareBuffer_release(buffer);
}
REAL(AHardwareBuffer_describe);
void __wrap_AHardwareBuffer_describe(const AHardwareBuffer *buffer, AHardwareBuffer_Desc *desc) {
    __real_AHardwareBuffer_describe(buffer, desc);
    if (IS("description-format")) desc->format = AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM;
    if (IS("description-stride")) desc->stride = 1;
    if (IS("description-size")) desc->height = 1;
}
REAL(AHardwareBuffer_lock);
int __wrap_AHardwareBuffer_lock(AHardwareBuffer *buffer, uint64_t usage, int32_t fence,
                               const ARect *rect, void **pixels) {
    if (IS("lock")) return -1;
    int result = __real_AHardwareBuffer_lock(buffer, usage, fence, rect, pixels);
    if (result == 0) locks++;
    if (IS("lock-null")) *pixels = NULL;
    return result;
}
REAL(AHardwareBuffer_unlock);
int __wrap_AHardwareBuffer_unlock(AHardwareBuffer *buffer, int32_t *fence) {
    if (IS("unlock") && ++unlockCalls == 1) return -1;
    int result = __real_AHardwareBuffer_unlock(buffer, fence);
    if (result == 0) locks--;
    return result;
}
REAL(eglGetNativeClientBufferANDROID);
EGLClientBuffer __wrap_eglGetNativeClientBufferANDROID(const AHardwareBuffer *buffer) {
    return IS("native-buffer") ? NULL : __real_eglGetNativeClientBufferANDROID(buffer);
}
REAL(eglCreateImageKHR);
EGLImageKHR __wrap_eglCreateImageKHR(EGLDisplay display, EGLContext context, EGLenum target,
                                   EGLClientBuffer buffer, const EGLint *attributes) {
    if (IS("image")) return EGL_NO_IMAGE_KHR;
    EGLImageKHR image = __real_eglCreateImageKHR(display, context, target, buffer, attributes);
    if (image != EGL_NO_IMAGE_KHR) images++;
    return image;
}
REAL(eglDestroyImageKHR);
EGLBoolean __wrap_eglDestroyImageKHR(EGLDisplay display, EGLImageKHR image) {
    EGLBoolean result = __real_eglDestroyImageKHR(display, image);
    if (result) images--;
    return result;
}
REAL(eglChooseConfig);
EGLBoolean __wrap_eglChooseConfig(EGLDisplay display, const EGLint *attributes,
                                 EGLConfig *configs, EGLint size, EGLint *count) {
    if (IS("choose-config")) return EGL_FALSE;
    if (IS("no-config")) { *count = 0; return EGL_TRUE; }
    return __real_eglChooseConfig(display, attributes, configs, size, count);
}
REAL(eglCreateContext);
EGLContext __wrap_eglCreateContext(EGLDisplay display, EGLConfig config, EGLContext shared,
                                 const EGLint *attributes) {
    if (IS("context")) return EGL_NO_CONTEXT;
    EGLContext context = __real_eglCreateContext(display, config, shared, attributes);
    if (context != EGL_NO_CONTEXT) contexts++;
    return context;
}
REAL(eglDestroyContext);
EGLBoolean __wrap_eglDestroyContext(EGLDisplay display, EGLContext context) {
    EGLBoolean result = __real_eglDestroyContext(display, context);
    if (result) contexts--;
    return result;
}
REAL(eglCreatePbufferSurface);
EGLSurface __wrap_eglCreatePbufferSurface(EGLDisplay display, EGLConfig config,
                                        const EGLint *attributes) {
    if (IS("surface")) return EGL_NO_SURFACE;
    EGLSurface surface = __real_eglCreatePbufferSurface(display, config, attributes);
    if (surface != EGL_NO_SURFACE) surfaces++;
    return surface;
}
REAL(eglDestroySurface);
EGLBoolean __wrap_eglDestroySurface(EGLDisplay display, EGLSurface surface) {
    EGLBoolean result = __real_eglDestroySurface(display, surface);
    if (result) surfaces--;
    return result;
}
REAL(eglMakeCurrent);
EGLBoolean __wrap_eglMakeCurrent(EGLDisplay display, EGLSurface draw, EGLSurface read,
                                EGLContext context) {
    makeCurrentCalls++;
    if ((IS("make-current") && makeCurrentCalls == 1) ||
        (IS("restore-context") && makeCurrentCalls == 2)) return EGL_FALSE;
    return __real_eglMakeCurrent(display, draw, read, context);
}
REAL(glGenTextures);
void __wrap_glGenTextures(GLsizei count, GLuint *ids) {
    if (IS("texture")) { memset(ids, 0, count * sizeof(*ids)); return; }
    __real_glGenTextures(count, ids);
    for (int i = 0; i < count; i++) if (ids[i]) textures++;
}
REAL(glDeleteTextures);
void __wrap_glDeleteTextures(GLsizei count, const GLuint *ids) {
    __real_glDeleteTextures(count, ids);
    for (int i = 0; i < count; i++) if (ids[i]) textures--;
}
REAL(glEGLImageTargetTexture2DOES);
void __wrap_glEGLImageTargetTexture2DOES(GLenum target, GLeglImageOES image) {
    if (IS("texture-import")) { injectedGlError = GL_INVALID_OPERATION; return; }
    __real_glEGLImageTargetTexture2DOES(target, image);
}
REAL(glGenFramebuffers);
void __wrap_glGenFramebuffers(GLsizei count, GLuint *ids) {
    if (IS("framebuffer")) { memset(ids, 0, count * sizeof(*ids)); return; }
    __real_glGenFramebuffers(count, ids);
    for (int i = 0; i < count; i++) if (ids[i]) framebuffers++;
}
REAL(glDeleteFramebuffers);
void __wrap_glDeleteFramebuffers(GLsizei count, const GLuint *ids) {
    __real_glDeleteFramebuffers(count, ids);
    for (int i = 0; i < count; i++) if (ids[i]) framebuffers--;
}
REAL(glCheckFramebufferStatus);
GLenum __wrap_glCheckFramebufferStatus(GLenum target) {
    return IS("incomplete-framebuffer") ? GL_FRAMEBUFFER_UNSUPPORTED : __real_glCheckFramebufferStatus(target);
}
REAL(glGetError);
GLenum __wrap_glGetError(void) {
    if (injectedGlError) { GLenum error = injectedGlError; injectedGlError = 0; return error; }
    return __real_glGetError();
}
REAL(glReadPixels);
void __wrap_glReadPixels(GLint x, GLint y, GLsizei width, GLsizei height, GLenum format,
                         GLenum type, void *pixels) {
    __real_glReadPixels(x, y, width, height, format, type, pixels);
    readCalls++;
    if ((IS("wrong-rgb") && readCalls == 1) || (IS("second-pixel") && readCalls == 2))
        ((unsigned char *) pixels)[0] ^= 0xFF;
    if (IS("wrong-alpha")) ((unsigned char *) pixels)[3] = 0;
    if (IS("read-error")) injectedGlError = GL_INVALID_OPERATION;
}

static int runCase(void) {
    int legacy = IS("explicit-legacy") ? 1 : 0;
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    if (IS("preserve-context")) {
        const EGLint attributes[] = {EGL_SURFACE_TYPE, EGL_PBUFFER_BIT,
            EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT, EGL_NONE};
        const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE};
        const EGLint surfaceAttributes[] = {EGL_WIDTH, 8, EGL_HEIGHT, 8, EGL_NONE};
        EGLConfig config;
        EGLint count;
        display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
        if (!eglInitialize(display, NULL, NULL) || !eglBindAPI(EGL_OPENGL_ES_API) ||
            !eglChooseConfig(display, attributes, &config, 1, &count) || count < 1)
            return 2;
        context = eglCreateContext(display, config, EGL_NO_CONTEXT, contextAttributes);
        surface = eglCreatePbufferSurface(display, config, surfaceAttributes);
        if (context == EGL_NO_CONTEXT || surface == EGL_NO_SURFACE ||
            !eglMakeCurrent(display, surface, surface, context)) return 2;
    }
    rendererTestCapabilities(&legacy);
    int expected = (IS("success") || IS("repeat") || IS("preserve-context")) ? 0 : 1;
    int failed = legacy != expected;
    if (IS("repeat")) {
        for (int i = 0; i < 3; i++) {
            legacy = 0;
            rendererTestCapabilities(&legacy);
            failed |= legacy != 0;
        }
    }
    if (IS("preserve-context")) {
        failed |= eglGetCurrentDisplay() != display || eglGetCurrentContext() != context ||
                  eglGetCurrentSurface(EGL_DRAW) != surface || eglGetCurrentSurface(EGL_READ) != surface;
        eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
        eglDestroySurface(display, surface);
        eglDestroyContext(display, context);
    } else {
        failed |= eglGetCurrentContext() != EGL_NO_CONTEXT;
    }
    failed |= ahbs || locks || images || contexts || surfaces || textures || framebuffers;
    printf("%s %s legacy=%d expected=%d remaining(ahb,lock,image,context,surface,texture,fbo)=%d,%d,%d,%d,%d,%d,%d\n",
           failed ? "FAIL" : "PASS", test, legacy, expected, ahbs, locks, images,
           contexts, surfaces, textures, framebuffers);
    return failed ? 1 : 0;
}

int main(int argc, char **argv) {
    const char *cases[] = {"success", "repeat", "explicit-legacy", "preserve-context", "display", "initialize",
        "bind-api", "allocate", "allocate-null", "description-format", "description-stride",
        "description-size", "lock", "lock-null", "unlock", "native-buffer", "image",
        "choose-config", "no-config", "context", "surface", "make-current", "texture",
        "texture-import", "framebuffer", "incomplete-framebuffer", "wrong-rgb", "wrong-alpha",
        "second-pixel", "read-error", "restore-api", "restore-context"};
    if (argc == 2) { test = argv[1]; return runCase(); }
    unsigned failures = 0;
    for (unsigned i = 0; i < sizeof(cases) / sizeof(cases[0]); i++) {
        pid_t child = fork();
        if (child == 0) { execl("/proc/self/exe", argv[0], cases[i], NULL); _exit(127); }
        int status;
        if (child < 0 || waitpid(child, &status, 0) != child ||
            !WIFEXITED(status) || WEXITSTATUS(status) != 0) failures++;
    }
    printf("%s %zu renderer capability cases (%u failed)\n", failures ? "FAIL" : "PASS",
           sizeof(cases) / sizeof(cases[0]), failures);
    return failures ? 1 : 0;
}
