#include <X11/Xlib.h>
#include <X11/Xatom.h>
#include <X11/Xutil.h>
#include <stdio.h>
#include <stdlib.h>
#include <unistd.h>

static int wait_for_window_manager(Display *display, Window root) {
    Atom check = XInternAtom(display, "_NET_SUPPORTING_WM_CHECK", False);
    for (int i = 0; i < 100; i++) {
        Atom type;
        int format;
        unsigned long count, after;
        unsigned char *value = NULL;
        int status = XGetWindowProperty(display, root, check, 0, 1, False, XA_WINDOW,
            &type, &format, &count, &after, &value);
        if (value) XFree(value);
        if (status == Success && type == XA_WINDOW && count == 1) return 1;
        usleep(50000);
    }
    return 0;
}

int main(void) {
    Display *display = XOpenDisplay(NULL);
    if (!display) return 1;
    int screen = DefaultScreen(display);
    int width = DisplayWidth(display, screen), height = DisplayHeight(display, screen);
    Window root = RootWindow(display, screen);
    int managed = getenv("UI_AGENT_FIXTURE_WM") != NULL;
    if (managed && !wait_for_window_manager(display, root)) {
        fputs("XFCE window manager not ready\n", stderr);
        return 2;
    }
    unsigned long background = 0x203050;
    XSetWindowAttributes attributes = {
        .override_redirect = !managed,
        .background_pixel = background,
        .event_mask = ButtonPressMask | ButtonReleaseMask | KeyPressMask |
            ExposureMask | VisibilityChangeMask | StructureNotifyMask
    };
    Window window = XCreateWindow(display, root,
        0, 0, width, height, 0, CopyFromParent, InputOutput, CopyFromParent,
        CWOverrideRedirect | CWBackPixel | CWEventMask, &attributes);
    if (managed) {
        Atom state = XInternAtom(display, "_NET_WM_STATE", False);
        Atom fullscreen = XInternAtom(display, "_NET_WM_STATE_FULLSCREEN", False);
        XChangeProperty(display, window, state, XA_ATOM, 32, PropModeReplace, (unsigned char *)&fullscreen, 1);
        XStoreName(display, window, "Termux Agent input fixture");
    }
    GC gc = XCreateGC(display, window, 0, NULL);
    XMapRaised(display, window);
    if (managed) {
        XEvent mapped;
        do { XWindowEvent(display, window, StructureNotifyMask, &mapped); }
        while (mapped.type != MapNotify);
    }
    XSetInputFocus(display, window, RevertToParent, CurrentTime);
    XSetForeground(display, gc, background);
    XFillRectangle(display, window, gc, 0, 0, width, height);
    XSync(display, False);
    puts("READY");
    fflush(stdout);

    int start_x = 0, start_y = 0;
    for (;;) {
        XEvent event;
        XNextEvent(display, &event);
        switch (event.type) {
        case ButtonPress:
            start_x = event.xbutton.x_root;
            start_y = event.xbutton.y_root;
            continue;
        case ButtonRelease:
            printf("BUTTON %u %d %d %d %d\n", event.xbutton.button, start_x, start_y,
                event.xbutton.x_root, event.xbutton.y_root);
            background = start_x == event.xbutton.x_root && start_y == event.xbutton.y_root ? 0x305030 : 0x903010;
            break;
        case MappingNotify:
            XRefreshKeyboardMapping(&event.xmapping);
            continue;
        case KeyPress: {
            char text[16];
            int length = XLookupString(&event.xkey, text, sizeof(text), NULL, NULL);
            if (length == 0) continue;
            printf("TEXT %.*s\n", length, text);
            background = text[0] == 'A' ? 0x805080 : 0x205090;
            break;
        }
        case VisibilityNotify:
            if (!managed && event.xvisibility.state == VisibilityFullyObscured) XRaiseWindow(display, window);
            break;
        case Expose:
            break;
        default:
            continue;
        }
        XSetForeground(display, gc, background);
        XFillRectangle(display, window, gc, 0, 0, width, height);
        XFlush(display);
        fflush(stdout);
    }
}
