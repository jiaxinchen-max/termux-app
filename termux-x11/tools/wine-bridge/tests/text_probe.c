/* Isolated Unicode EDIT fixture. Input evidence is the actual UTF-16 control value. */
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
#include <wchar.h>

static HWND editor;
static const wchar_t *output, *stop;

static void snapshot(void) {
    wchar_t text[2048];
    GetWindowTextW(editor, text, 2048);
    FILE *file = _wfopen(output, L"wb");
    if (!file) ExitProcess(90);
    fprintf(file, "hwnd=%llu\nfocus=%llu\ntext=", (unsigned long long)(uintptr_t)GetParent(editor),
            (unsigned long long)(uintptr_t)GetForegroundWindow());
    for (size_t i = 0; text[i]; ++i) fprintf(file, "%04x", (unsigned)text[i]);
    fputc('\n', file);
    fclose(file);
}

static LRESULT CALLBACK proc(HWND window, UINT message, WPARAM wparam, LPARAM lparam) {
    if (message == WM_CREATE) {
        editor = CreateWindowW(L"EDIT", L"", WS_CHILD | WS_VISIBLE | ES_MULTILINE | ES_AUTOVSCROLL,
                              0, 0, 500, 300, window, NULL, GetModuleHandleW(NULL), NULL);
        if (!editor) ExitProcess(91);
        SetTimer(window, 1, 40, NULL);
    } else if (message == WM_SETFOCUS) SetFocus(editor);
    else if (message == WM_TIMER) {
        wchar_t focus_path[2048];
        swprintf(focus_path,2048,L"%ls.focus",stop);
        if(DeleteFileW(focus_path)){SetForegroundWindow(window);SetFocus(editor);}
        snapshot();
        if (GetFileAttributesW(stop) != INVALID_FILE_ATTRIBUTES) DestroyWindow(window);
    } else if (message == WM_DESTROY) {
        PostQuitMessage(0);
        return 0;
    }
    return DefWindowProcW(window, message, wparam, lparam);
}

int wmain(int argc, wchar_t **argv) {
    if (argc < 3) return 2;
    output = argv[1]; stop = argv[2];
    WNDCLASSW type = {0};
    type.lpfnWndProc = proc; type.hInstance = GetModuleHandleW(NULL);
    type.lpszClassName = L"WineTextProbe";
    if (!RegisterClassW(&type)) return 3;
    HWND window = CreateWindowW(type.lpszClassName, L"Unicode input probe", WS_OVERLAPPEDWINDOW,
                                0, 0, 520, 340, NULL, NULL, type.hInstance, NULL);
    if (!window) return 4;
    ShowWindow(window, SW_SHOW); SetForegroundWindow(window); SetFocus(editor);
    if (argc == 4 && !wcscmp(argv[3], L"self-test")) {
        /* No X11 keysym conversion; this is exactly the intended Wine text API. */
        const wchar_t value[] = {0x4f60, 0x597d, L'A', 0xd83d, 0xde42, 0};
        INPUT input[10] = {{0}};
        for (int i = 0; i < 5; ++i) {
            input[i * 2].type = INPUT_KEYBOARD;
            input[i * 2].ki.wScan = value[i];
            input[i * 2].ki.dwFlags = KEYEVENTF_UNICODE;
            input[i * 2 + 1] = input[i * 2];
            input[i * 2 + 1].ki.dwFlags |= KEYEVENTF_KEYUP;
        }
        if (SendInput(10, input, sizeof(INPUT)) != 10) return 5;
    }
    MSG message;
    while (GetMessageW(&message, NULL, 0, 0) > 0) {
        TranslateMessage(&message); DispatchMessageW(&message);
    }
    return 0;
}
