"""Exercise the production JNI window ownership functions with counted NDK/EGL boundaries.
This is a host regression test; it does not measure Android driver/fence resources.
Run: python3 termux-x11/src/test/python/test_renderer_window_refs.py
"""
from pathlib import Path
import subprocess
import tempfile
import unittest

SOURCE = Path(__file__).resolve().parents[2] / 'main/cpp/lorie/renderer.c'


def function(source, signature):
    start = source.index(signature)
    body = source.index('{', start)
    depth = 1
    end = body + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


class WindowReferenceTest(unittest.TestCase):
    def test_window_replacement_releases_each_from_surface_reference(self):
        source = SOURCE.read_text()
        setter = function(source, 'void rendererSetWindow(')
        release = function(source, 'static inline __always_inline void releaseWinAndSurface(')
        harness = r'''
#include <assert.h>
#include <stddef.h>
#define __unused __attribute__((unused))
#define TRUE 1
#define EGL_TRUE 1
typedef struct { int refs; } ANativeWindow;
typedef ANativeWindow* jobject;
typedef void JNIEnv;
typedef int EGLSurface;
static ANativeWindow fallback = {1}, a = {0}, b = {0};
static ANativeWindow *defaultWin = &fallback, *win = &fallback, *pendingWin;
static int defaultSfc=1, sfc=1, egl_display, ctx, stateLock, cond, stateChangeFinishCond, windowChanged;
static int* stateCond=&cond;
static void releaseWinAndSurface(ANativeWindow**, EGLSurface*);
static ANativeWindow* ANativeWindow_fromSurface(JNIEnv* env, jobject surface) { (void)env; surface->refs++; return surface; }
static void ANativeWindow_release(ANativeWindow* w) { assert(w->refs>0); w->refs--; }
static void __attribute__((unused)) ANativeWindow_acquire(ANativeWindow* w) { w->refs++; }
static int eglSwapBuffers(int d,int s) { (void)d;(void)s;return 1; }
static int eglMakeCurrent(int d,int s,int t,int c) { (void)d;(void)s;(void)t;(void)c;return 1; }
static int eglDestroySurface(int d,int s) { (void)d;(void)s;return 1; }
static void vprintEglError(const char* text,int line) { (void)text;(void)line;assert(0); }
static void pthread_mutex_lock(int* lock) { (void)lock; }
static void pthread_mutex_unlock(int* lock) { (void)lock; }
static void pthread_cond_signal(int* condition) { (void)condition; }
static void pthread_cond_wait(int* condition,int* lock) {
    (void)condition;(void)lock;
    /* Deterministically execute the renderer thread's ownership transfer. */
    releaseWinAndSurface(&win,&sfc); win=pendingWin?pendingWin:defaultWin;
    pendingWin=NULL; sfc=win==defaultWin?defaultSfc:2; windowChanged=0;
}
'''
        # Inline attributes are irrelevant to ownership and conflict with the forward stub.
        release = release.replace('static inline __always_inline void', 'static void')
        harness += release + '\n' + setter + r'''
int main(void) {
    for (int i=0;i<100;i++) {
        rendererSetWindow(NULL,NULL,&a); assert(a.refs==1 && b.refs==0);
        rendererSetWindow(NULL,NULL,&a); assert(a.refs==1);
        rendererSetWindow(NULL,NULL,&b); assert(a.refs==0 && b.refs==1);
        rendererSetWindow(NULL,NULL,NULL); assert(a.refs==0 && b.refs==0);
    }
    pendingWin=ANativeWindow_fromSurface(NULL,&a);
    rendererSetWindow(NULL,NULL,&a); assert(a.refs==1 && pendingWin==&a);
    rendererSetWindow(NULL,NULL,&b); assert(a.refs==0 && b.refs==1);
    rendererSetWindow(NULL,NULL,NULL); assert(b.refs==0 && fallback.refs==1);
    return 0;
}
'''
        with tempfile.TemporaryDirectory(prefix='renderer-window-test-') as temp:
            cfile = Path(temp) / 'test.c'
            binary = Path(temp) / 'test'
            cfile.write_text(harness)
            subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror', str(cfile), '-o', str(binary)], check=True)
            subprocess.run([str(binary)], check=True)


if __name__ == '__main__':
    unittest.main()
