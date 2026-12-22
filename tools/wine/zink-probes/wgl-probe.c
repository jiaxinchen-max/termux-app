/* A real Windows WGL context, presentation and clean exit; build as PE32 and PE64. */
#include <windows.h>
#include <GL/gl.h>
#include <stdio.h>
#include <string.h>

static int fail(const char *stage) {
    fprintf(stderr, "WGL_PROBE_FAILED stage=%s error=%lu\n", stage, GetLastError());
    return 1;
}
int main(void) {
    const char *class_name = "TermuxZinkWglProbe";
    WNDCLASSA wc = {0};
    wc.style = CS_OWNDC; wc.lpfnWndProc = DefWindowProcA;
    wc.hInstance = GetModuleHandleA(NULL); wc.lpszClassName = class_name;
    if (!RegisterClassA(&wc)) return fail("register_window");
    HWND window = CreateWindowA(class_name, "Zink WGL probe", WS_OVERLAPPEDWINDOW,
        50, 50, 480, 320, NULL, NULL, wc.hInstance, NULL);
    if (!window) return fail("create_window");
    HDC dc = GetDC(window);
    PIXELFORMATDESCRIPTOR pf = {0}; pf.nSize = sizeof(pf); pf.nVersion = 1;
    pf.dwFlags = PFD_DRAW_TO_WINDOW | PFD_SUPPORT_OPENGL | PFD_DOUBLEBUFFER;
    pf.iPixelType = PFD_TYPE_RGBA; pf.cColorBits = 24; pf.cDepthBits = 24;
    int format = ChoosePixelFormat(dc, &pf);
    if (!format || !SetPixelFormat(dc, format, &pf)) return fail("pixel_format");
    HGLRC context = wglCreateContext(dc);
    if (!context || !wglMakeCurrent(dc, context)) return fail("create_context");
    const char *vendor = (const char *)glGetString(GL_VENDOR);
    const char *renderer = (const char *)glGetString(GL_RENDERER);
    const char *version = (const char *)glGetString(GL_VERSION);
    if (!vendor || !renderer || !version) return fail("gl_strings");
    printf("WGL vendor=%s\nWGL renderer=%s\nWGL version=%s\n", vendor, renderer, version);
    fflush(stdout);
    ShowWindow(window, SW_SHOW); UpdateWindow(window);
    for (int i = 0; i < 12; ++i) {
        MSG message;
        while (PeekMessageA(&message, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&message); DispatchMessageA(&message);
        }
        glViewport(0, 0, 400, 240); glClearColor(0.1f, 0.6f, 0.2f, 1.0f);
        glClear(GL_COLOR_BUFFER_BIT); glFinish();
        if (glGetError() != GL_NO_ERROR || !SwapBuffers(dc)) return fail("present");
        Sleep(30);
    }
    wglMakeCurrent(NULL, NULL); wglDeleteContext(context);
    ReleaseDC(window, dc); DestroyWindow(window); UnregisterClassA(class_name, wc.hInstance);
    puts("WGL_PROBE_PASSED frames=12 clean_exit=1");
    return 0;
}
