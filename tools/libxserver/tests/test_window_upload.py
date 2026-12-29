"""Exercise production GPU/CPU upload boundaries without an Android driver."""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]

class WindowUploadTest(unittest.TestCase):
    def test_gpu_reuse_failure_and_explicit_software_upload(self):
        source = (ROOT / 'tools/libxserver/src/window-rpc.c').read_text()
        record = source[source.index('typedef struct WindowBuffer'):source.index('static WindowBuffer *buffers;')]
        upload = source[source.index('#ifdef LORIE_HAVE_GLAMOR\n/* Import once'):source.index('/* Exercise the actual selected screen')]
        destroy = source[source.index('static void destroyBuffer('):source.index('static void resourceChanged(')]
        harness = r'''
#define _POSIX_C_SOURCE 200809L
#define LORIE_HAVE_GLAMOR 1
#include <assert.h>
#include <stdint.h>
#include <stdbool.h>
#include <stdlib.h>
#include <string.h>
#include <errno.h>
#include <stdio.h>
#define GL_TEXTURE0 0
#define GL_TEXTURE_2D 1
#define GL_ACTIVE_TEXTURE 2
#define GL_TEXTURE_BINDING_2D 3
#define GL_TEXTURE_SWIZZLE_A 4
#define GL_ONE 1
#define GL_NO_ERROR 0
#define EGL_NO_IMAGE_KHR NULL
#define LSBFirst 0
#define DRAWABLE_PIXMAP 1
#define ZPixmap 2
#define AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM 1
#define AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM 5
#define AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN 2
#define BitsPerPixel(depth) 32
#define LORIE_PERF_LOG(...) ((void)0)
#include "vortek_perf.h"
typedef int GLint;
typedef unsigned GLuint;
typedef void *EGLImageKHR;
typedef struct Screen *ScreenPtr;
typedef struct Drawable { int type,depth; ScreenPtr pScreen; } Drawable, *DrawablePtr;
typedef struct Pixmap { Drawable drawable; bool fbo; int type; } Pixmap, *PixmapPtr;
typedef struct Window { Drawable drawable; } Window, *WindowPtr;
typedef void *RegionPtr;
typedef struct { unsigned stride; unsigned char data[24]; } AHardwareBuffer;
typedef struct { unsigned stride; } AHardwareBuffer_Desc;
typedef struct { int dummy; } LorieBuffer;
typedef struct GC *GCPtr;
struct Screen { int (*DestroyPixmap)(PixmapPtr); PixmapPtr (*GetWindowPixmap)(WindowPtr); };
struct Ops {
 RegionPtr (*CopyArea)(DrawablePtr,DrawablePtr,GCPtr,int,int,unsigned,unsigned,int,int);
 void (*PutImage)(DrawablePtr,GCPtr,int,int,int,unsigned,unsigned,int,int,char *);
};
struct GC { struct Ops *ops; };
static struct { int imageByteOrder; } screenInfo;
static bool gpuMode=true, importFailed, gcFailed, destinationFailed, swizzleFailed, pixmapFailed;
static unsigned errors;
static void ErrorF(const char *format,...) { (void)format; errors++; }
static unsigned imports, finishes, cpuLocks, copies, uploads, imagesFreed, pixmapsFreed, sourcesFreed;
static Pixmap destination;
static struct Screen screen;
static unsigned char uploaded[16];
static bool lorieEglActive(void) { return gpuMode; }
static bool lorieEglMakeCurrentOk(void) { return true; }
static void glGetIntegerv(int name,GLint *v) { (void)name;*v=0; }
static void glActiveTexture(int v) { (void)v; }
static GLuint lorieGlamorImportTexture(LorieBuffer *b,EGLImageKHR *image) {
 assert(b);imports++;*image=(void*)1;return importFailed?0:7;
}
static void glTexParameteri(int target,int name,int value) {
 assert(target==GL_TEXTURE_2D && name==GL_TEXTURE_SWIZZLE_A && value==GL_ONE);
}
static int glGetError(void) { return swizzleFailed ? 1280 : GL_NO_ERROR; }
static PixmapPtr lorieGlamorCreateTexturedPixmap(ScreenPtr s,unsigned w,unsigned h,int depth,GLuint t) {
 assert(w==2 && h==2 && t==7);if(pixmapFailed)return NULL;PixmapPtr p=calloc(1,sizeof(*p));assert(p);p->drawable=(Drawable){DRAWABLE_PIXMAP,depth,s};return p;
}
static void glDeleteTextures(int n,GLuint *texture) { assert(n==1 && *texture==7); }
static void glBindTexture(int target,int texture) { (void)target;(void)texture; }
static void lorieEglDestroyImage(EGLImageKHR image) { assert(image);imagesFreed++; }
/* Same public API restriction as pinned upstream: DRM root is excluded. */
static GLuint glamor_get_pixmap_texture(PixmapPtr p) { assert(p);return p->type==3?1:0; }
static bool glamor_pixmap_has_fbo(PixmapPtr p) { assert(p);return p->fbo && !destinationFailed; }
static RegionPtr copyArea(DrawablePtr src,DrawablePtr dst,GCPtr gc,int x,int y,unsigned w,unsigned h,int dx,int dy) {
 assert(src && dst && gc && !x && !y && w==2 && h==2 && !dx && !dy);copies++;return NULL;
}
static void putImage(DrawablePtr dst,GCPtr gc,int depth,int x,int y,unsigned w,unsigned h,int pad,int format,char *pixels) {
 assert(dst && gc && depth==24 && !x && !y && w==2 && h==2 && !pad && format==ZPixmap);uploads++;memcpy(uploaded,pixels,16);
}
static struct Ops ops={copyArea,putImage};static struct GC gc={&ops};
static GCPtr GetScratchGC(int depth,ScreenPtr s) { assert(depth==24 && s);return gcFailed?NULL:&gc; }
static void ValidateGC(DrawablePtr d,GCPtr g) { assert(d && g); }
static void FreeScratchGC(GCPtr g) { assert(g); }
static void RegionDestroy(RegionPtr p) { assert(p); }
static void lorieGlamorFinishFrame(ScreenPtr s) { assert(s);finishes++; }
static void AHardwareBuffer_describe(AHardwareBuffer *b,AHardwareBuffer_Desc *d) { d->stride=b->stride; }
static int AHardwareBuffer_lock(AHardwareBuffer *b,int usage,int fence,void *rect,void **mapped) {
 assert(usage==AHARDWAREBUFFER_USAGE_CPU_READ_OFTEN && fence==-1 && !rect);cpuLocks++;*mapped=b->data;return 0;
}
static int AHardwareBuffer_unlock(AHardwareBuffer *b,void *fence) { assert(b && !fence);return 0; }
static int destroyPixmap(PixmapPtr p) { pixmapsFreed++;free(p);return 1; }
static PixmapPtr getWindowPixmap(WindowPtr w) { assert(w);return &destination; }
static void LorieBuffer_release(LorieBuffer *b) { assert(b);sourcesFreed++; }
static uint64_t allocatedBytes;
static unsigned bufferCount;
''' + record + upload + destroy + r'''
static WindowBuffer *newRecord(AHardwareBuffer *ahb,LorieBuffer *source,unsigned format) {
 WindowBuffer *b=calloc(1,sizeof(*b));assert(b);b->width=b->height=2;b->ahb=ahb;b->source=source;b->format=format;
 allocatedBytes+=16;bufferCount++;return b;
}
int main(void) {
 unsetenv("VORTEK_PERF");screen=(struct Screen){destroyPixmap,getWindowPixmap};
 destination.drawable=(Drawable){DRAWABLE_PIXMAP,24,&screen};destination.fbo=true;destination.type=1;
 assert(!glamor_get_pixmap_texture(&destination)); /* Valid imported root. */
 Drawable target={0,24,&screen};
 AHardwareBuffer ahb={.stride=3,.data={0x91,0x52,0x13,0, 0x81,0x42,0x23,0, 9,9,9,9, 0x71,0x32,0x33,0, 0x61,0x22,0x43,0}};
 LorieBuffer source={0};WindowBuffer *b=newRecord(&ahb,&source,1);
 assert(!uploadBuffer(b,&target) && !uploadBuffer(b,&target));
 assert(imports==1 && copies==2 && finishes==2 && !cpuLocks && !b->pixels);
 gcFailed=true;assert(uploadBuffer(b,&target)==-ENOMEM);gcFailed=false;
 destinationFailed=true;assert(uploadBuffer(b,&target)==-ENOTSUP);
 unsigned logged=errors;assert(uploadBuffer(b,&target)==-ENOTSUP && errors==logged);
 destinationFailed=false;assert(!uploadBuffer(b,&target));
 destroyBuffer(b);assert(pixmapsFreed==1 && imagesFreed==1 && sourcesFreed==1 && !bufferCount && !allocatedBytes);
 b=newRecord(&ahb,&source,1);importFailed=true;
 assert(uploadBuffer(b,&target)==-ENOTSUP && !cpuLocks && imagesFreed==2);importFailed=false;destroyBuffer(b);
 swizzleFailed=true;b=newRecord(&ahb,&source,1);
 assert(uploadBuffer(b,&target)==-ENOTSUP && !b->pixmap && !b->image && !cpuLocks);
 swizzleFailed=false;destroyBuffer(b);
 pixmapFailed=true;b=newRecord(&ahb,&source,1);
 assert(uploadBuffer(b,&target)==-ENOTSUP && !b->pixmap && !b->image && !cpuLocks);
 pixmapFailed=false;destroyBuffer(b);
 gpuMode=false;b=newRecord(&ahb,&source,1);
 assert(!uploadBuffer(b,&target));unsigned char *pixels=b->pixels;assert(pixels);
 assert(!uploadBuffer(b,&target) && pixels==b->pixels && cpuLocks==2 && uploads==2);
 const unsigned char expected[]={0x13,0x52,0x91,255,0x23,0x42,0x81,255,0x33,0x32,0x71,255,0x43,0x22,0x61,255};
 assert(!memcmp(uploaded,expected,16));destroyBuffer(b);
 b=newRecord(&ahb,&source,5);assert(!uploadBuffer(b,&target));
 assert(uploaded[0]==0x91 && uploaded[2]==0x13 && uploaded[3]==255);destroyBuffer(b);
 assert(!bufferCount && !allocatedBytes);return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            src = Path(directory) / 'upload.c'
            src.write_text(harness)
            binary = Path(directory) / 'upload'
            subprocess.run([os.environ.get('CC', 'cc'), '-std=gnu11', '-Wall', '-Wextra', '-Werror',
                            *shlex.split(os.environ.get('TEST_SANITIZERS', '')),
                            '-I' + str(ROOT / 'termux-render/src/main/cpp/include'),
                            str(src), '-o', str(binary)], check=True)
            subprocess.run([str(binary)], check=True)

if __name__ == '__main__':
    unittest.main()
