/* Real Win32 test program: logs argv, window/input events and creates descendants. */
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <stdio.h>
#include <stdint.h>
#include <stdarg.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>

static const wchar_t *log_path, *stop_path, *mode;
static int recreating;
static HWND make_window(void);

static void event(const char *format, ...) {
    char line[4096];
    DWORD written;
    va_list args;
    HANDLE file;
    va_start(args, format);
    int size = vsnprintf(line, sizeof(line) - 2, format, args);
    va_end(args);
    if (size < 0 || size > (int)sizeof(line) - 2) ExitProcess(90);
    line[size++] = '\n';
    file = CreateFileW(log_path, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE,
                        NULL, OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (file == INVALID_HANDLE_VALUE) ExitProcess(91);
    if (!WriteFile(file, line, (DWORD)size, &written, NULL) || written != (DWORD)size) ExitProcess(92);
    CloseHandle(file);
}

static void wide_event(const char *name, const wchar_t *value) {
    char utf8[3072];
    if (!WideCharToMultiByte(CP_UTF8, 0, value, -1, utf8, sizeof(utf8), NULL, NULL)) ExitProcess(93);
    event("%s=%s", name, utf8);
}

static int spawn(const wchar_t *mode) {
    wchar_t executable[1024], command[4096];
    STARTUPINFOW startup = {0};
    PROCESS_INFORMATION process = {0};
    GetModuleFileNameW(NULL, executable, 1024);
    swprintf(command, 4096, L"\"%ls\" \"%ls\" \"%ls\" %ls", executable, log_path, stop_path, mode);
    startup.cb = sizeof(startup);
    if (!CreateProcessW(executable, command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &process)) return 94;
    event("spawn=%lu", process.dwProcessId);
    CloseHandle(process.hThread); CloseHandle(process.hProcess);
    return 0;
}

static void geometry(HWND window, const char *name) {
    RECT client;
    POINT origin = {0};
    GetClientRect(window, &client); ClientToScreen(window, &origin);
    event("%s=%lu,%llu,%ld,%ld,%ld,%ld,%llu,%llu,%d", name, GetCurrentProcessId(),
        (unsigned long long)(uintptr_t)window, origin.x, origin.y, client.right, client.bottom,
        (unsigned long long)GetWindowLongPtrW(window, GWL_STYLE),
        (unsigned long long)GetWindowLongPtrW(window, GWL_EXSTYLE), GetMenu(window) != NULL);
}

static int action(const wchar_t *suffix) {
    wchar_t path[2048];
    swprintf(path, 2048, L"%ls.%ls", stop_path, suffix);
    return DeleteFileW(path);
}

static LRESULT CALLBACK window_proc(HWND window, UINT message, WPARAM wparam, LPARAM lparam) {
    switch (message) {
    case WM_TIMER: {
        static RECT previous;
        static HWND last_window;
        static LONG_PTR last_style;
        RECT actual;
        GetWindowRect(window, &actual);
        LONG_PTR style = GetWindowLongPtrW(window, GWL_STYLE);
        if (window != last_window || memcmp(&actual, &previous, sizeof(actual)) || style != last_style) {
            geometry(window, "geometry");
            previous = actual; last_window = window; last_style = style;
        }
        if (action(L"dialog")) {
            HWND dialog = CreateWindowExW(WS_EX_DLGMODALFRAME, L"#32770", L"Probe modal dialog",
                WS_POPUP | WS_CAPTION | WS_SYSMENU, 300, 200, 300, 180, window, NULL, GetModuleHandleW(NULL), NULL);
            ShowWindow(dialog, SW_SHOW); geometry(dialog, "dialog-geometry");
        }
        if (action(L"resize")) SetWindowPos(window, NULL, 100, 120, 530, 410, SWP_NOZORDER);
        if (action(L"handoff")) { ShowWindow(window, SW_HIDE); spawn(L"child"); }
        if (action(L"recreate")) {
            recreating = 1; DestroyWindow(window); recreating = 0;
            make_window(); return 0;
        }
        if (GetFileAttributesW(stop_path) != INVALID_FILE_ATTRIBUTES) DestroyWindow(window);
        return 0;
    }
    case WM_WINDOWPOSCHANGING:
        if (mode && !wcscmp(mode, L"fixed")) {
            WINDOWPOS *position = (WINDOWPOS *)lparam;
            if (!(position->flags & SWP_NOSIZE)) { position->cx = 500; position->cy = 350; }
        }
        break;
    case WM_KEYDOWN: event("key-down=%lu", (DWORD)wparam); break;
    case WM_KEYUP: event("key-up=%lu", (DWORD)wparam); break;
    case WM_SETFOCUS: event("focused=%llu", (unsigned long long)(uintptr_t)window); break;
    case WM_KILLFOCUS: event("unfocused=%llu", (unsigned long long)(uintptr_t)window); break;
    case WM_LBUTTONDOWN:
        event("mouse-down"); event("mouse-position=%d,%d", (short)LOWORD(lparam), (short)HIWORD(lparam));
        event("mouse-foreground=%d", GetForegroundWindow() == window);
        break;
    case WM_LBUTTONUP: event("mouse-up"); break;
    case WM_MOUSEWHEEL: event("wheel=%d", (short)HIWORD(wparam)); break;
    case WM_SIZE: event("size=%lu", (DWORD)wparam); break;
    case WM_DESTROY:
        event("closed=%lu", GetCurrentProcessId());
        if (!recreating) PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(window, message, wparam, lparam);
}

static HWND make_window(void) {
    HMENU menu = CreateMenu();
    AppendMenuW(menu, MF_STRING, 1, L"File");
    HWND window = CreateWindowW(L"WineBridgeProbe", L"wine-bridge probe", WS_OVERLAPPEDWINDOW,
                                100, 100, 500, 350, NULL, menu, GetModuleHandleW(NULL), NULL);
    if (!window) ExitProcess(97);
    event("hwnd=%llu", (unsigned long long)(uintptr_t)window);
    ShowWindow(window, !wcscmp(mode, L"window") ? SW_SHOWMINIMIZED :
        (!wcscmp(mode, L"inactive") ? SW_SHOWNOACTIVATE : SW_SHOWNORMAL));
    SetTimer(window, 1, 50, NULL);
    return window;
}

int wmain(int argc, wchar_t **argv) {
    wchar_t directory[1024];
    if (argc < 4) return 95;
    log_path = argv[1]; stop_path = argv[2]; mode = argv[3];
    event("pid=%lu", GetCurrentProcessId());
    DWORD_PTR affinity, system_affinity;
    if (!GetProcessAffinityMask(GetCurrentProcess(), &affinity, &system_affinity)) return 98;
    event("affinity=%llu", (unsigned long long)affinity);
    for (int i = 3; i < argc; ++i) {
        char key[32]; snprintf(key, sizeof(key), "arg%d", i - 3); wide_event(key, argv[i]);
    }
    if (!wcscmp(mode, L"inspect") && argc == 5) {
        geometry((HWND)(uintptr_t)wcstoull(argv[4], NULL, 10), "inspect");
        event("foreground=%llu", (unsigned long long)(uintptr_t)GetForegroundWindow());
        return 0;
    }
    if (GetCurrentDirectoryW(1024, directory)) wide_event("cwd", directory);
    if (!wcscmp(argv[3], L"check-gone") && argc == 5) {
        DWORD pid = (DWORD)wcstoul(argv[4], NULL, 10);
        HANDLE process = OpenProcess(SYNCHRONIZE, FALSE, pid);
        if (!process) return GetLastError() == ERROR_INVALID_PARAMETER ? 0 : 99;
        DWORD state = WaitForSingleObject(process, 0);
        CloseHandle(process);
        return state == WAIT_OBJECT_0 ? 0 : 99;
    }
    if (!wcscmp(mode, L"process-path") && argc == 5) {
        wchar_t image[32768]; DWORD size = 32768;
        HANDLE process = OpenProcess(PROCESS_QUERY_INFORMATION | SYNCHRONIZE, FALSE, (DWORD)wcstoul(argv[4], NULL, 10));
        if (!process) return 99;
        if (QueryFullProcessImageNameW(process, 0, image, &size)) wide_event("image", image);
        else event("image-error=%lu", GetLastError());
        DWORD code = 0;
        GetExitCodeProcess(process, &code);
        event("process-state=%lu,%lu", WaitForSingleObject(process, 0), code);
        CloseHandle(process);
        return 0;
    }
    if (!wcscmp(argv[3], L"launcher")) return spawn(L"relay");
    if (!wcscmp(argv[3], L"relay")) return spawn(L"child");
    if (!wcscmp(argv[3], L"exit47")) return 47;
    if (!wcscmp(mode, L"helper-exit47")) {
        wchar_t path[MAX_PATH], command[MAX_PATH + 128];
        STARTUPINFOW startup = {0};
        PROCESS_INFORMATION helper = {0};
        if (!GetSystemDirectoryW(path, MAX_PATH)) return 94;
        wcscat(path, L"\\explorer.exe");
        swprintf(command, MAX_PATH + 128, L"\"%ls\" /desktop=WineBridgeExitTest,1024x768", path);
        startup.cb = sizeof(startup);
        if (!CreateProcessW(path, command, NULL, NULL, FALSE, 0, NULL, NULL, &startup, &helper)) return 94;
        event("helper=%lu", helper.dwProcessId);
        CloseHandle(helper.hThread); CloseHandle(helper.hProcess);
        Sleep(1500);
        event("root-exiting=47");
        return 47;
    }
    if (!wcscmp(mode, L"headless-launcher")) return spawn(L"headless");
    if (!wcscmp(mode, L"headless")) {
        while (GetFileAttributesW(stop_path) == INVALID_FILE_ATTRIBUTES) Sleep(50);
        return 0;
    }
    WNDCLASSW type = {0};
    MSG message;
    type.lpfnWndProc = window_proc; type.hInstance = GetModuleHandleW(NULL);
    type.lpszClassName = L"WineBridgeProbe";
    if (!RegisterClassW(&type)) return 96;
    make_window();
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message); DispatchMessageW(&message);
    }
    return 0;
}
