/* A geometry/focus companion for the IDE's private display. No reparenting, decorations,
 * desktop or WM redirect ownership. Only windows on this Run's display are observed. */
#define _POSIX_C_SOURCE 200809L
#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <errno.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include <unistd.h>

#define LIMIT 4096
static volatile sig_atomic_t running = 1;
static void stop(int sig) { (void)sig; running = 0; }
/* Windows may disappear between QueryTree and a geometry/focus request. */
static int ignore_gone(Display *d, XErrorEvent *e) { (void)d; (void)e; return 0; }
static int cap(int value) { return value < 1 ? 1 : value > LIMIT ? LIMIT : value; }
static int outer_width(const XWindowAttributes *a) { return a->width + 2 * a->border_width; }
static int outer_height(const XWindowAttributes *a) { return a->height + 2 * a->border_width; }
static int clamp(int value, int max) { return value < 0 ? 0 : value > max ? max : value; }
static int visible(Display *d, Window w, XWindowAttributes *a) {
    return XGetWindowAttributes(d, w, a) && a->map_state == IsViewable && a->class == InputOutput;
}
static int publish(const char *path, int width, int height) {
    char tmp[4096];
    if (snprintf(tmp, sizeof tmp, "%s.tmp", path) >= (int)sizeof tmp) return 0;
    FILE *out = fopen(tmp, "w");
    if (!out) return 0;
    int ok = fprintf(out, "%dx%d\n", width, height) > 0;
    if (fclose(out)) ok = 0;
    if (ok && !rename(tmp, path)) return 1;
    unlink(tmp); return 0;
}

int main(int argc, char **argv) {
    if (argc != 2) return 64;
    Display *d = XOpenDisplay(NULL);
    if (!d) { fprintf(stderr, "Cannot connect Linux window adapter to its display\n"); return 70; }
    XSetErrorHandler(ignore_gone);
    signal(SIGTERM, stop); signal(SIGINT, stop); signal(SIGHUP, stop);
    Window root = DefaultRootWindow(d), primary = None, focused = None;
    Window known[1024]; unsigned int known_count = 0;
    int last_w = 0, last_h = 0;
    XSelectInput(d, root, SubstructureNotifyMask | StructureNotifyMask);
    /* The launcher waits for readiness before starting the application. */
    char ready[4096];
    if (snprintf(ready, sizeof ready, "%s.ready", argv[1]) >= (int)sizeof ready) return 74;
    FILE *marker = fopen(ready, "w");
    if (!marker) { XCloseDisplay(d); return 74; }
    fclose(marker);
    while (running) {
        while (XPending(d)) { XEvent event; XNextEvent(d, &event); }
        Window returned_root, parent, *children = NULL;
        unsigned int count = 0;
        if (!XQueryTree(d, root, &returned_root, &parent, &children, &count)) break;
        XWindowAttributes main_attr;
        if (!primary || !visible(d, primary, &main_attr)) primary = None;
        if (!primary) {
            for (unsigned int i = 0; i < count; i++) {
                XWindowAttributes a; Window transient = None;
                if (!visible(d, children[i], &a) || a.override_redirect) continue;
                if (XGetTransientForHint(d, children[i], &transient) && transient != None) continue;
                primary = children[i]; main_attr = a; break;
            }
        }
        int width = primary ? cap(outer_width(&main_attr)) : last_w;
        int height = primary ? cap(outer_height(&main_attr)) : last_h;
        if (primary && (main_attr.x || main_attr.y)) XMoveWindow(d, primary, 0, 0);
        Window current[1024]; unsigned int current_count = 0;
        Window new_focus = None;
        /* Include all visible transient/menu sizes before positioning; an oversized dialog
         * expands the canvas instead of being cropped to the main window's rectangle. */
        for (unsigned int i = 0; i < count; i++) {
            XWindowAttributes a;
            if (!visible(d, children[i], &a)) continue;
            if (outer_width(&a) > LIMIT || outer_height(&a) > LIMIT) {
                fprintf(stderr, "Linux window exceeds the supported %dx%d display limit\n", LIMIT, LIMIT);
                if (children) XFree(children);
                XCloseDisplay(d); return 65;
            }
            if (outer_width(&a) > width) width = outer_width(&a);
            if (outer_height(&a) > height) height = outer_height(&a);
        }
        for (unsigned int i = 0; i < count; i++) {
            Window w = children[i]; XWindowAttributes a;
            if (!visible(d, w, &a)) continue;
            int fresh = 1;
            for (unsigned int j = 0; j < known_count; j++) if (known[j] == w) { fresh = 0; break; }
            if (current_count < 1024) current[current_count++] = w;
            if (w != primary) {
                Window transient = None;
                int dialog = XGetTransientForHint(d, w, &transient) && transient != None && !a.override_redirect;
                int w_outer = outer_width(&a), h_outer = outer_height(&a);
                int x = dialog && fresh ? (width - w_outer) / 2 : a.x;
                int y = dialog && fresh ? (height - h_outer) / 2 : a.y;
                x = clamp(x, width > w_outer ? width - w_outer : 0);
                y = clamp(y, height > h_outer ? height - h_outer : 0);
                if (x != a.x || y != a.y) XMoveWindow(d, w, x, y);
            }
            if (fresh && !a.override_redirect) new_focus = w;
        }
        memcpy(known, current, current_count * sizeof(Window)); known_count = current_count;
        /* Do not steal keyboard focus from override-redirect toolkit menus or popups. */
        XWindowAttributes focus_attr;
        if (new_focus) { XSetInputFocus(d, new_focus, RevertToParent, CurrentTime); focused = new_focus; }
        else if (primary && focused && !visible(d, focused, &focus_attr)) {
            XSetInputFocus(d, primary, RevertToParent, CurrentTime); focused = primary;
        }
        if (children) XFree(children);
        XSync(d, False);
        if (width && height && (width != last_w || height != last_h)) {
            if (!publish(argv[1], width, height)) { perror("Linux window geometry"); XCloseDisplay(d); return 74; }
            last_w = width; last_h = height;
        }
        XFlush(d);
        struct timespec delay = {0, 100000000};
        while (running && nanosleep(&delay, &delay) && errno == EINTR) { }
    }
    XCloseDisplay(d);
    return 0;
}
