"""Run production readback on host EGL/GLES or an isolated Android EGL context."""
from pathlib import Path
import os
import subprocess
import sys
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


def function(source, signature):
    start = source.index(signature)
    brace = source.index('{', start)
    while ';' in source[start:brace]:
        start = source.index(signature, start+len(signature))
        brace = source.index('{', start)
    depth = 1
    end = brace + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


class RootCaptureTest(unittest.TestCase):
    def test_real_gl_readback_colors_stride_flip_freshness_and_cleanup(self):
        production = (ROOT / 'termux-x11/src/main/cpp/lorie/renderer.c').read_text()
        capture_struct = production[production.index('typedef struct {\n    uint64_t serial, connection;'):production.index('static RootCapture *rootCapture;')]
        shaders = production[production.index('static const char vertexShaderSrc[]'):production.index('static EGLDisplay egl_display')]
        source = r'''
#define EGL_EGLEXT_PROTOTYPES
#include <EGL/egl.h>
#include <EGL/eglext.h>
#include <GLES2/gl2.h>
#include <assert.h>
#include <math.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include "root_capture.h"
static EGLDisplay egl_display;
static struct lorie_shared_server_state storage, *state=&storage;
static pthread_cond_t rootCaptureFinished=PTHREAD_COND_INITIALIZER;
static pthread_spinlock_t bufferLock;
static int buffers, removedBuffers, addedBuffers;
static int expectedW, expectedH;
static uint64_t externalGeometryGeneration=7;
static bool externalBufferMode;
static int filtering=GL_NEAREST;
static GLuint g_texture_program, gv_pos, gv_coords, g_texture_program_bgra, gv_pos_bgra, gv_coords_bgra;
#define LORIEBUFFER_FD 2
#define checkGlError() ((void)0)
#define log(...) ((void)0)
static uint64_t lorieEventGeneration(void){return 9;}
static void lorie_mutex_lock(pthread_mutex_t *lock,pid_t *pid){(void)pid;pthread_mutex_lock(lock);}
static void lorie_mutex_unlock(pthread_mutex_t *lock,pid_t *pid){(void)pid;pthread_mutex_unlock(lock);}
typedef struct {int width,height,stride,type;} LorieBuffer_Desc;
typedef struct {LorieBuffer_Desc desc;GLuint texture;int refs,swizzle;} LorieBuffer;
static LorieBuffer root;
static bool missing;
static unsigned copies,notifications;
static uint64_t gpuCopyFailures;
static LorieBuffer *LorieBufferList_findById(void *list,uint64_t id){(void)list;return !missing&&id==50?&root:NULL;}
static void LorieBuffer_acquire(LorieBuffer *b){if(b)b->refs++;}
static void LorieBuffer_attachToGL(LorieBuffer *b){(void)b;assert(0);}
static void LorieBuffer_addToList(LorieBuffer *b,void *list){(void)b;(void)list;assert(0);}
static void LorieBuffer_release(LorieBuffer *b){assert(b->refs==2);b->refs--;}
static const LorieBuffer_Desc *LorieBuffer_description(LorieBuffer *b){return &b->desc;}
static void LorieBuffer_bindTexture(LorieBuffer *b){glBindTexture(GL_TEXTURE_2D,b->texture);}
static bool LorieBuffer_isRgba(LorieBuffer *b){return b->swizzle;}
static uint64_t rendererApplyPendingGpuCopiesLocked(void){copies++;return 77;}
static void notifyGpuCopyDone(void){notifications++;}
''' + capture_struct + '\nstatic RootCapture *rootCapture;\n' + shaders
        source += '\n' + function(production, 'static GLuint loadShader(GLenum')
        # First occurrence is a forward declaration; find the actual definition.
        source += '\n' + function(production[production.index('static GLuint loadShader(GLenum'):], 'static GLuint createProgram(const char*')
        source += '\n' + function(production, 'static void drawRegion(GLuint')
        source += '\n' + function(production, 'static bool externalRootGeometry(int64_t')
        source += '\n' + function(production, 'static void rendererCaptureRootLocked(void)')
        source += r'''
static void verify(int w,int h,int stride,int swizzle,int edge,int variant,bool compositor){
 root.desc=(LorieBuffer_Desc){w,h,stride,LORIEBUFFER_FD};root.swizzle=swizzle;root.refs=1;
 uint8_t *bytes=calloc((size_t)stride*h,4);assert(bytes);
 for(int y=0;y<h;y++)for(int x=0;x<stride;x++){
  uint8_t *p=bytes+((size_t)y*stride+x)*4;
  uint8_t r=y<h/2?255:0,b=y<h/2?0:255,g=(uint8_t)(x<w/2?variant:200);
  p[0]=swizzle?b:r;p[1]=g;p[2]=swizzle?r:b;p[3]=255;
 }
 glGenTextures(1,&root.texture);glBindTexture(GL_TEXTURE_2D,root.texture);
 glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
 glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA,stride,h,0,GL_RGBA,GL_UNSIGNED_BYTE,bytes);free(bytes);
 RootCapture capture={.serial=100,.connection=9,.maxEdge=edge,.compositor=compositor};rootCapture=&capture;
 externalBufferMode=compositor;expectedW=w;expectedH=h;
 state->rootWindowTextureID=50;state->renderedFrames=1;
 state->rootSnapshot.completedSerial=0;
 state->rootSnapshot.serial=compositor?0:100;state->rootSnapshot.bufferId=50;state->rootSnapshot.generation=4;
 state->rootSnapshot.width=w;state->rootSnapshot.height=h;
 state->rootGeometry.width=w;state->rootGeometry.height=h;state->rootGeometry.generation=4;
 glViewport(3,4,19,21);glEnable(GL_BLEND);glEnable(GL_SCISSOR_TEST);glScissor(0,0,1,1);glPixelStorei(GL_PACK_ALIGNMENT,8);
 rendererCaptureRootLocked();assert(capture.done&&capture.pixels&&root.refs==1);
 assert(capture.rootWidth==w&&capture.rootHeight==h&&capture.geometry==(compositor?7:4));
 assert(capture.width<=edge&&capture.height<=edge);
 assert(capture.pixels[0]==(0xffff0000u|((uint32_t)variant<<8)));
 assert(capture.pixels[capture.width-1]==0xffffc800u);
 assert(capture.pixels[(capture.height-1)*capture.width]==(0xff0000ffu|((uint32_t)variant<<8)));
 assert(capture.pixels[capture.width*capture.height-1]==0xff00c8ffu);
 assert(state->rootSnapshot.completedSerial==(compositor?0:100)&&state->gpuCopyQueue.completedSerial==77);
 if(compositor) {
  int64_t geometry[3];
  assert(externalRootGeometry(geometry));
  assert(geometry[0]==w&&geometry[1]==h&&geometry[2]==7);
  expectedW++;
  assert(!externalRootGeometry(geometry));
  RootCapture wrongSize={.serial=101,.connection=9,.maxEdge=edge,.compositor=true};rootCapture=&wrongSize;
  rendererCaptureRootLocked();assert(wrongSize.done&&!wrongSize.pixels&&root.refs==1);
  externalBufferMode=false;
 }
 GLint vp[4],pack;glGetIntegerv(GL_VIEWPORT,vp);glGetIntegerv(GL_PACK_ALIGNMENT,&pack);
 assert(vp[0]==3&&vp[1]==4&&vp[2]==19&&vp[3]==21&&pack==8);
 assert(glIsEnabled(GL_BLEND)&&glIsEnabled(GL_SCISSOR_TEST));
 free(capture.pixels);glDeleteTextures(1,&root.texture);
}
int main(void){
 setenv("EGL_PLATFORM","surfaceless",1);setenv("LIBGL_ALWAYS_SOFTWARE","1",1);
 egl_display=eglGetDisplay(EGL_DEFAULT_DISPLAY);EGLint major,minor;
 assert(eglInitialize(egl_display,&major,&minor));assert(eglBindAPI(EGL_OPENGL_ES_API));
 EGLConfig cfg;EGLint n;const EGLint attrs[]={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES2_BIT,EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_NONE};
 assert(eglChooseConfig(egl_display,attrs,&cfg,1,&n)&&n);
 EGLint ctxattrs[]={EGL_CONTEXT_CLIENT_VERSION,2,EGL_NONE},pattrs[]={EGL_WIDTH,1,EGL_HEIGHT,1,EGL_NONE};
 EGLContext ctx=eglCreateContext(egl_display,cfg,EGL_NO_CONTEXT,ctxattrs);assert(ctx!=EGL_NO_CONTEXT);
 EGLSurface surface=eglCreatePbufferSurface(egl_display,cfg,pattrs);assert(surface!=EGL_NO_SURFACE);
 assert(eglMakeCurrent(egl_display,surface,surface,ctx));
 g_texture_program=createProgram(vertexShaderSrc,fragmentShaderSrc);g_texture_program_bgra=createProgram(vertexShaderSrc,fragmentShaderBgraSrc);
 gv_pos=glGetAttribLocation(g_texture_program,"position");gv_coords=glGetAttribLocation(g_texture_program,"texCoords");
 gv_pos_bgra=glGetAttribLocation(g_texture_program_bgra,"position");gv_coords_bgra=glGetAttribLocation(g_texture_program_bgra,"texCoords");
 pthread_mutex_init(&state->lock,NULL);pthread_spin_init(&bufferLock,0);
 verify(8,6,12,0,256,20,true);verify(8,6,12,0,256,20,false);
 verify(8,6,12,1,256,40,false);verify(1024,512,1040,1,256,60,false);
 RootCapture invalid={.serial=100,.connection=9,.maxEdge=256};rootCapture=&invalid;
 state->rootGeometry.generation++;rendererCaptureRootLocked();assert(invalid.done&&!invalid.pixels&&root.refs==1);
 invalid=(RootCapture){.serial=100,.connection=8,.maxEdge=256};rendererCaptureRootLocked();assert(invalid.done&&!invalid.pixels);
 invalid=(RootCapture){.serial=100,.connection=9,.maxEdge=256};state->rootGeometry.generation--;missing=true;
 rendererCaptureRootLocked();assert(invalid.done&&!invalid.pixels&&root.refs==1);
 assert(copies==4&&notifications==4);
 puts("production X11 and compositor readback: RGB/BGRA, stride, Y flip, scaling, geometry, GL state and cleanup PASS");
 eglMakeCurrent(egl_display,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);eglDestroySurface(egl_display,surface);eglDestroyContext(egl_display,ctx);eglTerminate(egl_display);
 return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / 'test.c').write_text(source)
            android = os.environ.get('ROOT_CAPTURE_ANDROID_SERIAL')
            compiler = os.environ.get('ROOT_CAPTURE_CC', 'cc')
            compiled = subprocess.run([compiler, '-std=gnu11', '-pthread', '-I'+str(ROOT/'termux-render/src/main/cpp/include'), str(path/'test.c'), '-o', str(path/'test'), '-lEGL', '-lGLESv2', '-lm'], capture_output=True, text=True)
            if compiled.returncode and not android and ("cannot find -lEGL" in compiled.stderr or "cannot find -lGLESv2" in compiled.stderr):
                self.skipTest("Host-architecture EGL/GLES libraries unavailable; use ROOT_CAPTURE_ANDROID_SERIAL and ROOT_CAPTURE_CC for Android")
            self.assertEqual(compiled.returncode, 0, compiled.stderr)
            if android:
                adb = [sys.executable, str(ROOT/'tools/ide/adb-run.py'), '--adb',
                       os.environ.get('ROOT_CAPTURE_ADB', 'adb'), '--serial', android]
                remote = '/data/local/tmp/ide-root-capture-'+path.name
                try:
                    subprocess.run(adb+['push', str(path/'test'), remote], check=True, capture_output=True, timeout=20)
                    result = subprocess.run(adb+['shell', 'sh', '-c', 'chmod 700 '+remote+' && '+remote], capture_output=True, text=True, timeout=35)
                finally:
                    subprocess.run(adb+['--timeout', '10', 'shell', 'rm', '-f', remote], check=True, capture_output=True, timeout=15)
            else:
                result = subprocess.run([str(path/'test')], capture_output=True, text=True, timeout=30, env={**os.environ,'EGL_PLATFORM':'surfaceless','LIBGL_ALWAYS_SOFTWARE':'1'})
            self.assertEqual(result.returncode, 0, result.stdout+result.stderr)
            print(result.stdout.strip())


if __name__ == '__main__':
    unittest.main()
