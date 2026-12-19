#ifndef WB_WINDOW_POLICY_H
#define WB_WINDOW_POLICY_H

#include <windows.h>

/* Lives inside the launcher: no extra process, IPC protocol or prefix settings. */
struct wb_window_policy {
    HANDLE job;
    HWND window, candidate, rejected;
    DWORD pid, candidate_pid, rejected_pid;
    LONG_PTR style, exstyle;
    RECT rectangle;
    int content_width, content_height, preserve_frame;
    void (*viewport)(void *context, const RECT *client);
    void *viewport_context;
    int width, height, attempts, confirmed, activation_attempts;
    ULONGLONG candidate_since, next_attempt, next_activation;
};

int wb_parse_geometry(const wchar_t *text, int *width, int *height);
void wb_window_policy_tick(struct wb_window_policy *policy);
void wb_window_policy_close(struct wb_window_policy *policy);

#endif
