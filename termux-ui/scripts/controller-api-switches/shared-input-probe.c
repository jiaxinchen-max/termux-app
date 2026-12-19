/* Real-Wine shared DirectInput regression probe; never included in the APK. */
#define COBJMACROS
#define DIRECTINPUT_VERSION 0x0800
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <dinput.h>
#include <stdio.h>
#include <stdarg.h>

static const wchar_t *log_path, *stop_path;
static IDirectInput8W *di;
static IDirectInputDevice8W *mouse, *pad, *keyboard;
static HRESULT last_hr = 1;
static int last_button = -1, last_key = -1, last_pad = -1, exclusive;

static void report(const char *fmt, ...)
{
    char buf[512];
    va_list args;
    DWORD written;
    HANDLE file;
    int n;

    va_start(args, fmt);
    n = vsnprintf(buf, sizeof(buf) - 2, fmt, args);
    va_end(args);
    if (n < 0 || n > (int)sizeof(buf) - 2) return;
    buf[n++] = '\n';
    file = CreateFileW(log_path, FILE_APPEND_DATA, FILE_SHARE_READ | FILE_SHARE_WRITE,
                       NULL, OPEN_ALWAYS, 0, NULL);
    if (file != INVALID_HANDLE_VALUE)
    {
        WriteFile(file, buf, n, &written, NULL);
        CloseHandle(file);
    }
}

static LRESULT CALLBACK proc(HWND window, UINT msg, WPARAM wp, LPARAM lp)
{
    if (msg == WM_TIMER)
    {
        wchar_t again[MAX_PATH];
        if (GetFileAttributesW(stop_path) != INVALID_FILE_ATTRIBUTES)
        {
            DestroyWindow(window);
            return 0;
        }
        if (mouse)
        {
            DIMOUSESTATE2 state = {0};
            HRESULT hr = IDirectInputDevice8_GetDeviceState(mouse, sizeof(state), &state);
            if (FAILED(hr))
            {
                hr = IDirectInputDevice8_Acquire(mouse);
                if (last_hr != hr)
                {
                    report("acquire=%08lx foreground=%d", (unsigned long)hr, GetForegroundWindow() == window);
                    last_hr = hr;
                }
            }
            else if (last_button != state.rgbButtons[0])
            {
                report("left=%u foreground=%d dx=%ld dy=%ld", state.rgbButtons[0],
                       GetForegroundWindow() == window, state.lX, state.lY);
                last_button = state.rgbButtons[0];
            }
        }
        if (keyboard)
        {
            BYTE state[256] = {0};
            HRESULT hr = IDirectInputDevice8_GetDeviceState(keyboard, sizeof(state), state);
            if (FAILED(hr)) IDirectInputDevice8_Acquire(keyboard);
            else if (last_key != state[DIK_A])
            {
                report("key=%u", state[DIK_A]);
                last_key = state[DIK_A];
            }
        }
        if (pad)
        {
            DIJOYSTATE2 state = {0};
            HRESULT hr = IDirectInputDevice8_GetDeviceState(pad, sizeof(state), &state);
            if (SUCCEEDED(hr) && last_pad != state.rgbButtons[1])
            {
                report("pad=%u", state.rgbButtons[1]);
                last_pad = state.rgbButtons[1];
            }
        }
        swprintf(again, MAX_PATH, L"%ls.reacquire", stop_path);
        if (pad && GetFileAttributesW(again) != INVALID_FILE_ATTRIBUTES)
        {
            HRESULT hr;
            IDirectInputDevice8_Unacquire(pad);
            hr = IDirectInputDevice8_Acquire(pad);
            report("pad-reacquire=%08lx", (unsigned long)hr);
            DeleteFileW(again);
        }
        return 0;
    }
    if (msg == WM_LBUTTONDOWN) report("wm-down");
    if (msg == WM_LBUTTONUP) report("wm-up");
    if (msg == WM_DESTROY)
    {
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(window, msg, wp, lp);
}

int wmain(int argc, wchar_t **argv)
{
    typedef HRESULT (WINAPI *create_di)(HINSTANCE, DWORD, REFIID, LPVOID *, LPUNKNOWN);
    WNDCLASSW cls = {0};
    HWND window;
    HMODULE module;
    create_di create;
    HRESULT hr;
    MSG message;

    if (argc < 4) return 2;
    log_path = argv[1];
    stop_path = argv[2];
    exclusive = argc > 4 && !wcscmp(argv[4], L"exclusive");
    cls.lpfnWndProc = proc;
    cls.hInstance = GetModuleHandleW(NULL);
    cls.lpszClassName = L"DInputMouseProbe";
    RegisterClassW(&cls);
    window = CreateWindowW(cls.lpszClassName, L"DInput mouse probe", WS_OVERLAPPEDWINDOW,
                           100, 100, 500, 350, NULL, NULL, cls.hInstance, NULL);
    if (!window) return 3;
    ShowWindow(window, SW_SHOW);
    module = LoadLibraryW(L"dinput8.dll");
    report("load=%p error=%lu", module, GetLastError());
    if (!module) return 8;
    create = (create_di)(void *)GetProcAddress(module, "DirectInput8Create");
    if (!create) return 9;
    report("create-rva=%llx joystick-guid=%08lx",
           (unsigned long long)((char *)(void *)create - (char *)module),
           (unsigned long)GUID_Joystick.Data1);
    hr = create(cls.hInstance, DIRECTINPUT_VERSION, &IID_IDirectInput8W, (void **)&di, NULL);
    report("create=%08lx", (unsigned long)hr);
    if (FAILED(hr)) return 4;
    hr = IDirectInput8_CreateDevice(di, &GUID_SysMouse, &mouse, NULL);
    report("mouse=%08lx", (unsigned long)hr);
    if (FAILED(hr)) return 5;
    hr = IDirectInputDevice8_SetDataFormat(mouse, &c_dfDIMouse2);
    report("format=%08lx", (unsigned long)hr);
    if (FAILED(hr)) return 6;
    hr = IDirectInputDevice8_SetCooperativeLevel(mouse, window,
             DISCL_FOREGROUND | (exclusive ? DISCL_EXCLUSIVE : DISCL_NONEXCLUSIVE));
    report("cooperative=%08lx exclusive=%d", (unsigned long)hr, exclusive);
    if (FAILED(hr)) return 7;
    hr = IDirectInput8_CreateDevice(di, &GUID_SysKeyboard, &keyboard, NULL);
    report("keyboard-create=%08lx", (unsigned long)hr);
    if (FAILED(hr)) return 10;
    hr = IDirectInputDevice8_SetDataFormat(keyboard, &c_dfDIKeyboard);
    if (FAILED(hr)) return 11;
    hr = IDirectInputDevice8_SetCooperativeLevel(keyboard, window, DISCL_FOREGROUND | DISCL_NONEXCLUSIVE);
    if (FAILED(hr)) return 12;
    if (argc > 4 && !wcscmp(argv[4], L"gamepad"))
    {
        hr = IDirectInput8_CreateDevice(di, &GUID_Joystick, &pad, NULL);
        report("pad-create=%08lx", (unsigned long)hr);
        if (SUCCEEDED(hr))
        {
            hr = IDirectInputDevice8_SetDataFormat(pad, &c_dfDIJoystick2);
            report("pad-format=%08lx", (unsigned long)hr);
            if (SUCCEEDED(hr))
            {
                hr = IDirectInputDevice8_Acquire(pad);
                report("pad-acquire=%08lx", (unsigned long)hr);
            }
        }
    }
    SetTimer(window, 1, 20, NULL);
    while (GetMessageW(&message, NULL, 0, 0) > 0)
    {
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
    if (pad)
    {
        IDirectInputDevice8_Unacquire(pad);
        IDirectInputDevice8_Release(pad);
    }
    IDirectInputDevice8_Unacquire(keyboard);
    IDirectInputDevice8_Release(keyboard);
    IDirectInputDevice8_Unacquire(mouse);
    IDirectInputDevice8_Release(mouse);
    IDirectInput8_Release(di);
    return 0;
}
