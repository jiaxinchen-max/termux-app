// Real production queue + buffer registry/import + original shaders + drawRegion.
// No replacement queue consumer, color formula or software renderer.
#define EGL_EGLEXT_PROTOTYPES
#define GL_GLEXT_PROTOTYPES
#include <pthread.h>
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <GLES2/gl2ext.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "list.h"
#include "lorie.h"

extern uint64_t rendererApplyPendingGpuCopiesLocked(void);
extern void drawRegion(GLuint, float, float, float, float, float, float, float, float, uint8_t);
extern volatile struct lorie_shared_server_state *state;
extern volatile struct xorg_list buffers, addedBuffers;
extern pthread_spinlock_t bufferLock;
extern GLuint gpuCopyFbo, g_texture_program, g_texture_program_bgra;
extern GLuint gv_pos, gv_coords, gv_pos_bgra, gv_coords_bgra;
extern const char vertexShaderSrc[], fragmentShaderSrc[], fragmentShaderBgraSrc[];
bool lorieDebugEnabled = false;
static int ahbs, images, textures, framebuffers, failures, cases, unsupported;
#define REAL(name) extern __typeof__(name) __real_##name
REAL(AHardwareBuffer_allocate);
int __wrap_AHardwareBuffer_allocate(const AHardwareBuffer_Desc *d, AHardwareBuffer **b) {
    int r = __real_AHardwareBuffer_allocate(d, b);
    if (!r && *b) ahbs++;
    return r;
}
REAL(AHardwareBuffer_release);
void __wrap_AHardwareBuffer_release(AHardwareBuffer *b) { ahbs--; __real_AHardwareBuffer_release(b); }
REAL(eglCreateImageKHR);
EGLImageKHR __wrap_eglCreateImageKHR(EGLDisplay d, EGLContext c, EGLenum t,
                                    EGLClientBuffer b, const EGLint *a) {
    EGLImageKHR image = __real_eglCreateImageKHR(d, c, t, b, a);
    if (image != EGL_NO_IMAGE_KHR) images++;
    return image;
}
REAL(eglDestroyImageKHR);
EGLBoolean __wrap_eglDestroyImageKHR(EGLDisplay d, EGLImageKHR i) {
    EGLBoolean r = __real_eglDestroyImageKHR(d, i);
    if (r) images--;
    return r;
}
#define GL_OBJECT_COUNTER(Generate, Delete, counter) \
    REAL(Generate); REAL(Delete); \
    void __wrap_##Generate(GLsizei n, GLuint *ids) { \
        __real_##Generate(n, ids); for (int i = 0; i < n; i++) if (ids[i]) counter++; \
    } \
    void __wrap_##Delete(GLsizei n, const GLuint *ids) { \
        __real_##Delete(n, ids); for (int i = 0; i < n; i++) if (ids[i]) counter--; \
    }
GL_OBJECT_COUNTER(glGenTextures, glDeleteTextures, textures)
GL_OBJECT_COUNTER(glGenFramebuffers, glDeleteFramebuffers, framebuffers)

static void require(int ok, const char *where) {
    if (!ok) { fprintf(stderr, "FATAL %s egl=%x gl=%x\n", where, eglGetError(), glGetError()); exit(2); }
}
static GLuint shader(GLenum type, const char *source) {
    GLuint id = glCreateShader(type); GLint ok;
    glShaderSource(id, 1, &source, NULL); glCompileShader(id);
    glGetShaderiv(id, GL_COMPILE_STATUS, &ok); require(ok, "production shader compile"); return id;
}
static GLuint program(const char *fragment) {
    GLuint v = shader(GL_VERTEX_SHADER, vertexShaderSrc), f = shader(GL_FRAGMENT_SHADER, fragment);
    GLuint p = glCreateProgram(); GLint ok;
    glAttachShader(p, v); glAttachShader(p, f); glLinkProgram(p);
    glGetProgramiv(p, GL_LINK_STATUS, &ok); require(ok, "production shader link");
    glDeleteShader(v); glDeleteShader(f); return p;
}
static LorieBuffer *make(int format, int w, int h) {
    AHardwareBuffer_Desc d = {.width=w, .height=h, .layers=1, .format=format,
        .usage=AHARDWAREBUFFER_USAGE_GPU_SAMPLED_IMAGE | AHARDWAREBUFFER_USAGE_GPU_FRAMEBUFFER |
               AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN | AHARDWAREBUFFER_USAGE_CPU_WRITE_OFTEN};
    AHardwareBuffer *b = NULL;
    if (AHardwareBuffer_allocate(&d, &b)) { unsupported++; return NULL; }
    LorieBuffer *result = LorieBuffer_wrapAHardwareBuffer(b);
    require(result != NULL, "production wrap AHB");
    // Let the production consumer find/import/move it out of addedBuffers.
    LorieBuffer_addToList(result, (struct xorg_list *)&addedBuffers); return result;
}
static void color(int x, int y, int frame, unsigned char c[4]) {
    c[0] = (x * 47 + y * 19 + frame * 13 + 17) % 256;
    c[1] = (x * 11 + y * 31 + frame * 7 + 61) % 256;
    c[2] = (x * 23 + y * 53 + frame * 17 + 173) % 256;
    c[3] = 71 + (x * 7 + y * 13) % 120;
}
static const unsigned char background[] = {9, 33, 201, 255};
static void fill(LorieBuffer *b, int native, int frame, int clear) {
    AHardwareBuffer_Desc d; void *data = NULL;
    AHardwareBuffer_describe(LorieBuffer_description(b)->buffer, &d);
    require(LorieBuffer_lock(b, &data) == 0 && data, "production lock");
    for (unsigned y = 0; y < d.height; y++) for (unsigned x = 0; x < d.width; x++) {
        unsigned char c[4]; color(x, y, frame, c);
        if (clear) memcpy(c, background, 4);
        // Native samples canonical RGBA; ordinary Xorg stores BGR byte content.
        int swap = !native || d.format == AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM;
        unsigned char *p = (unsigned char *)data + (y * d.stride + x) * 4;
        p[0] = c[swap ? 2 : 0]; p[1] = c[1]; p[2] = c[swap ? 0 : 2]; p[3] = c[3];
    }
    require(LorieBuffer_unlock(b) == 0, "production unlock");
}
static uint64_t publish(LorieBuffer *src, LorieBuffer *dst, int native, int partial) {
    uint32_t index = state->gpuCopyQueue.writeIndex;
    LorieGpuCopyEntry *e = (LorieGpuCopyEntry *)&state->gpuCopyQueue.entries[index % LORIE_GPU_COPY_QUEUE_CAPACITY];
    // Retain reused slot contents until explicitly overwritten, as the producers do.
    e->serial = (uint64_t)index + 1;
    e->srcBufferId = LorieBuffer_description(src)->id;
    e->dstBufferId = LorieBuffer_description(dst)->id;
    e->sourceEncoding = native ? LORIE_GPU_COPY_VULKAN_COLORS : LORIE_GPU_COPY_XORG_PIXELS;
    e->xOff = 1; e->yOff = 1;
    e->numRects = partial ? 2 : 1;
    e->rects[0] = partial ? (LorieGpuCopyRect){1, 0, 3, 2} : (LorieGpuCopyRect){0, 0, 5, 3};
    if (partial) e->rects[1] = (LorieGpuCopyRect){4, 2, 5, 3};
    __sync_synchronize(); state->gpuCopyQueue.writeIndex = index + 1; return e->serial;
}
static void verify(LorieBuffer *dst, int srcFormat, int frame, int partial, const char *name) {
    unsigned char pixels[7 * 5 * 4];
    glBindFramebuffer(GL_FRAMEBUFFER, 0); glViewport(0, 0, 7, 5);
    LorieBuffer_bindTexture(dst);
    // Same final display shader and format choice as rendererRedrawLocked.
    drawRegion(0, -1, -1, 1, 1, 0, 0, 1, 1, LorieBuffer_isRgba(dst));
    glReadPixels(0, 0, 7, 5, GL_RGBA, GL_UNSIGNED_BYTE, pixels);
    require(glGetError() == GL_NO_ERROR, "real draw/readback");
    int bad = 0;
    for (int y=0; y<5; y++) for (int x=0; x<7; x++) {
        int sx=x-1, sy=y-1;
        int copied = partial ? ((sx>=1 && sx<3 && sy>=0 && sy<2) || (sx==4 && sy==2)) :
                               (sx>=0 && sx<5 && sy>=0 && sy<3);
        unsigned char expected[4]; memcpy(expected, background, 4);
        if (copied) color(sx, sy, frame, expected);
        if (LorieBuffer_description(dst)->format == AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM ||
            (copied && srcFormat == AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM)) expected[3]=255;
        const unsigned char *actual = pixels + ((4-y)*7+x)*4;
        if (memcmp(expected, actual, 4)) {
            if (!bad) printf("MISMATCH %s frame=%d partial=%d xy=%d,%d expected=%u,%u,%u,%u actual=%u,%u,%u,%u\n",
                name, frame, partial, x, y, expected[0], expected[1], expected[2], expected[3], actual[0], actual[1], actual[2], actual[3]);
            bad++;
        }
    }
    cases++; failures += bad != 0;
}
static void pair(int srcFormat, int dstFormat) {
    LorieBuffer *src=make(srcFormat, 5, 3), *dst=make(dstFormat, 7, 5);
    if (!src || !dst) {
        printf("UNSUPPORTED src=%d dst=%d\n",srcFormat,dstFormat);
        LorieBuffer_release(src); LorieBuffer_release(dst); return;
    }
    char name[64]; snprintf(name,sizeof(name),"src%d-dst%d",srcFormat,dstFormat);
    int before=failures;
    for(int frame=0; frame<32; frame++) {
        // Every ring slot changes origin on each wrap; both full and partial copies.
        int native=(frame/LORIE_GPU_COPY_QUEUE_CAPACITY)%2, partial=frame%2;
        // Xorg source RGBX or BGRA; RGBA also exercises the same Xorg byte encoding.
        fill(src,native,frame,0); fill(dst,0,0,1);
        GLint viewport[4]; glViewport(1,2,3,2); glGetIntegerv(GL_VIEWPORT,viewport);
        uint64_t serial=publish(src,dst,native,partial);
        uint64_t completed=state->gpuCopyQueue.completedSerial;
        require(rendererApplyPendingGpuCopiesLocked()==serial,"last serial");
        require(state->gpuCopyQueue.readIndex==state->gpuCopyQueue.writeIndex,"queue drained");
        require(state->gpuCopyQueue.completedSerial==completed,"consumer leaves completion to outer fence");
        GLint restored[4]; glGetIntegerv(GL_VIEWPORT,restored);
        require(!memcmp(viewport,restored,sizeof(viewport)),"viewport restored");
        glFinish(); // The test calls the locked consumer, not the outer completion fence.
        verify(dst,srcFormat,frame,partial,name);
        require(rendererApplyPendingGpuCopiesLocked()==0,"empty queue");
    }
    printf("PAIR %s cases=32 failures=%d\n",name,failures-before);
    LorieBuffer_release(src); LorieBuffer_release(dst);
}
static void batch(void) {
    LorieBuffer *native=make(AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,5,3);
    LorieBuffer *xorg=make(AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM,5,3);
    LorieBuffer *rgbx=make(AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM,7,5);
    LorieBuffer *bgra=make(AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM,7,5);
    require(native && xorg && rgbx && bgra,"batch buffers");
    fill(native,1,41,0);fill(xorg,0,41,0);fill(rgbx,0,0,1);fill(bgra,0,0,1);
    uint64_t last=0;
    for(int i=0;i<LORIE_GPU_COPY_QUEUE_CAPACITY;i++)
        last=publish(i%2?native:xorg,(i/2)%2?bgra:rgbx,i%2,0);
    require(rendererApplyPendingGpuCopiesLocked()==last,"batch last serial");
    require(state->gpuCopyQueue.readIndex==state->gpuCopyQueue.writeIndex,"batch drained");
    glFinish();
    verify(rgbx,AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,41,0,"mixed-batch-rgbx");
    verify(bgra,AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,41,0,"mixed-batch-bgra");
    LorieBuffer_release(native);LorieBuffer_release(xorg);LorieBuffer_release(rgbx);LorieBuffer_release(bgra);
}
int main(void) {
    EGLDisplay display=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    require(display!=EGL_NO_DISPLAY && eglInitialize(display,NULL,NULL),"EGL display");
    require(eglBindAPI(EGL_OPENGL_ES_API),"EGL API");
    EGLint attrs[]={EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLConfig config; EGLint count;
    require(eglChooseConfig(display,attrs,&config,1,&count) && count==1,"EGL config");
    EGLint ca[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE}, sa[]={EGL_WIDTH,7,EGL_HEIGHT,5,EGL_NONE};
    EGLContext context=eglCreateContext(display,config,EGL_NO_CONTEXT,ca);
    EGLSurface surface=eglCreatePbufferSurface(display,config,sa);
    require(context!=EGL_NO_CONTEXT && surface!=EGL_NO_SURFACE && eglMakeCurrent(display,surface,surface,context),"EGL current");
    g_texture_program=program(fragmentShaderSrc); g_texture_program_bgra=program(fragmentShaderBgraSrc);
    gv_pos=glGetAttribLocation(g_texture_program,"position"); gv_coords=glGetAttribLocation(g_texture_program,"texCoords");
    gv_pos_bgra=glGetAttribLocation(g_texture_program_bgra,"position"); gv_coords_bgra=glGetAttribLocation(g_texture_program_bgra,"texCoords");
    struct lorie_shared_server_state *shared=calloc(1,sizeof(*shared)); require(shared!=NULL,"state allocation"); state=shared;
    pthread_spin_init(&bufferLock,0); xorg_list_init((struct xorg_list *)&buffers); xorg_list_init((struct xorg_list *)&addedBuffers);
    const int sources[]={AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM,AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM,AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM};
    const int destinations[]={AHARDWAREBUFFER_FORMAT_R8G8B8X8_UNORM,AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM};
    for(unsigned s=0;s<3;s++)for(unsigned d=0;d<2;d++)pair(sources[s],destinations[d]);
    batch();
    require(xorg_list_is_empty((struct xorg_list *)&buffers) && xorg_list_is_empty((struct xorg_list *)&addedBuffers),"registry empty");
    if(gpuCopyFbo) { glDeleteFramebuffers(1,&gpuCopyFbo); gpuCopyFbo=0; }
    glDeleteProgram(g_texture_program);glDeleteProgram(g_texture_program_bgra);
    pthread_spin_destroy(&bufferLock);state=NULL;free(shared);
    require(!ahbs && !images && !textures && !framebuffers,"all owned AHB/EGLImage/textures/FBO released");
    require(eglMakeCurrent(display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT),"unbind");
    require(eglDestroySurface(display,surface) && eglDestroyContext(display,context) && eglTerminate(display),"EGL cleanup");
    printf("queue_color_cases=%d failures=%d unsupported_pairs=%d live_ahb=%d images=%d textures=%d fbos=%d\n",cases,failures,unsupported,ahbs,images,textures,framebuffers);
    return failures ? 1 : 0;
}
