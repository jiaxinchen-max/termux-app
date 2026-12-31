#include <windows.h>

namespace {
constexpr wchar_t windowClass[] = L"TermuxWin32App";
constexpr int buttonId = 100;

LRESULT CALLBACK windowProcedure(HWND window, UINT message, WPARAM wParam, LPARAM lParam) {
    switch (message) {
    case WM_CREATE: {
        HINSTANCE instance = reinterpret_cast<const CREATESTRUCTW*>(lParam)->hInstance;
        HWND button = CreateWindowW(L"BUTTON", L"Test input",
            WS_CHILD | WS_VISIBLE | WS_TABSTOP | BS_PUSHBUTTON,
            32, 32, 176, 36, window,
            reinterpret_cast<HMENU>(static_cast<INT_PTR>(buttonId)), instance, nullptr);
        if (!button) {
            return -1;
        }
        SendMessageW(button, WM_SETFONT, reinterpret_cast<WPARAM>(GetStockObject(DEFAULT_GUI_FONT)), TRUE);
        return 0;
    }
    case WM_COMMAND:
        if (LOWORD(wParam) == buttonId && HIWORD(wParam) == BN_CLICKED) {
            SetWindowTextW(GetDlgItem(window, buttonId), L"Button clicked");
            return 0;
        }
        break;
    case WM_DESTROY:
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(window, message, wParam, lParam);
}
} // namespace

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE, PWSTR, int showCommand) {
    WNDCLASSW registration{};
    registration.lpfnWndProc = windowProcedure;
    registration.hInstance = instance;
    registration.hCursor = LoadCursorW(nullptr, IDC_ARROW);
    registration.hbrBackground = reinterpret_cast<HBRUSH>(COLOR_WINDOW + 1);
    registration.lpszClassName = windowClass;
    if (!RegisterClassW(&registration)) {
        return 1;
    }

    HWND window = CreateWindowW(windowClass, L"Win32 App",
        WS_OVERLAPPEDWINDOW, CW_USEDEFAULT, CW_USEDEFAULT, 400, 240,
        nullptr, nullptr, instance, nullptr);
    if (!window) {
        return 1;
    }
    ShowWindow(window, showCommand);

    MSG message{};
    for (;;) {
        const BOOL next = GetMessageW(&message, nullptr, 0, 0);
        if (next <= 0) {
            return next == 0 ? static_cast<int>(message.wParam) : 1;
        }
        TranslateMessage(&message);
        DispatchMessageW(&message);
    }
}
