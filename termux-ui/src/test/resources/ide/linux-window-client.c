#define _POSIX_C_SOURCE 200809L
#include <X11/Xlib.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

static void pause_tick(void) { struct timespec t = {0, 100000000}; nanosleep(&t, NULL); }
static int wait_size(const char *path, int width, int height) {
    for (int i = 0; i < 50; i++) {
        FILE *in = fopen(path, "r"); int w = 0, h = 0;
        if (in) { int count = fscanf(in, "%dx%d", &w, &h); fclose(in); if (count == 2 && w == width && h == height) return 1; }
        pause_tick();
    }
    fprintf(stderr, "Expected geometry %dx%d\n", width, height); return 0;
}
#define CHECK(test) do { if (!(test)) { fprintf(stderr, "Failed at line %d: %s\n", __LINE__, #test); return 1; } } while (0)
int main(int argc, char **argv) {
    CHECK(argc == 2 || argc == 3);
    Display *d = XOpenDisplay(NULL); CHECK(d);
    Window root = DefaultRootWindow(d);
    if (argc == 3 && !strcmp(argv[2], "oversized")) {
        Window huge = XCreateSimpleWindow(d, root, 0, 0, 4097, 450, 0, 0, 0);
        XMapWindow(d, huge); XSync(d, False);
        for (int i = 0; i < 10; i++) pause_tick();
        XCloseDisplay(d); return 0;
    }
    Window main = XCreateSimpleWindow(d, root, 150, 120, 900, 600, 0, 0, 0xffffff);
    XStoreName(d, main, "IDE geometry integration"); XMapWindow(d, main); XFlush(d);
    CHECK(wait_size(argv[1], 900, 600));
    XWindowAttributes a; XGetWindowAttributes(d, main, &a); CHECK(a.x == 0 && a.y == 0);
    XResizeWindow(d, main, 500, 400); XFlush(d); CHECK(wait_size(argv[1], 500, 400));
    XSetWindowBorderWidth(d, main, 2); XFlush(d); CHECK(wait_size(argv[1], 504, 404));
    XSetWindowBorderWidth(d, main, 0); XFlush(d); CHECK(wait_size(argv[1], 500, 400));
    Window dialog = XCreateSimpleWindow(d, root, 3000, 3000, 800, 500, 0, 0, 0xaaaaaa);
    XSetTransientForHint(d, dialog, main); XMapRaised(d, dialog); XFlush(d);
    CHECK(wait_size(argv[1], 800, 500));
    XGetWindowAttributes(d, dialog, &a); CHECK(a.x == 0 && a.y == 0);
    Window focus; int revert; XGetInputFocus(d, &focus, &revert); CHECK(focus == dialog);
    XSetWindowAttributes attrs; attrs.override_redirect = True;
    Window menu = XCreateWindow(d, root, 790, 490, 200, 120, 0, CopyFromParent, InputOutput, CopyFromParent, CWOverrideRedirect, &attrs);
    XMapRaised(d, menu); XSetInputFocus(d, menu, RevertToParent, CurrentTime); XFlush(d);
    for (int i = 0; i < 10; i++) pause_tick();
    XGetWindowAttributes(d, menu, &a); CHECK(a.x == 600 && a.y == 380);
    XGetInputFocus(d, &focus, &revert); CHECK(focus == menu);
    XDestroyWindow(d, menu); XDestroyWindow(d, dialog); XFlush(d);
    CHECK(wait_size(argv[1], 500, 400));
    XGetInputFocus(d, &focus, &revert); CHECK(focus == main);
    XResizeWindow(d, main, 4096, 450); XFlush(d); CHECK(wait_size(argv[1], 4096, 450));
    XGetWindowAttributes(d, main, &a); CHECK(a.width == 4096);
    XDestroyWindow(d, main); XCloseDisplay(d);
    puts("Passed: main geometry, resizing, oversized transient, menu bounds, popup focus, focus restoration, size cap");
    return 0;
}
