#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#include <windows.h>
#include <stdint.h>
#include <stdio.h>
#include <wchar.h>
#include "window_policy.h"

#define OWNER_PROPERTY L"TermuxWineBorderlessOwner"
#define STYLE_FRAME (WS_CAPTION | WS_THICKFRAME | WS_SYSMENU | WS_MINIMIZEBOX | WS_MAXIMIZEBOX)
#define EXSTYLE_FRAME (WS_EX_DLGMODALFRAME | WS_EX_CLIENTEDGE | WS_EX_WINDOWEDGE | WS_EX_STATICEDGE)
#define MAX_ATTEMPTS 3

int wb_parse_geometry(const wchar_t *text, int *width, int *height) {
    int values[2] = {0, 0};
    for (int part = 0; part < 2; ++part) {
        int digits = 0;
        if (*text < L'1' || *text > L'9') return 0;
        while (*text >= L'0' && *text <= L'9') {
            if (++digits > 5) return 0;
            values[part] = values[part] * 10 + *text++ - L'0';
        }
        if (values[part] > 32767) return 0;
        if (part == 0 && *text++ != L'x') return 0;
    }
    if (*text) return 0;
    *width = values[0]; *height = values[1];
    return 1;
}

static int owned_window(const struct wb_window_policy *policy, HWND window, DWORD expected_pid) {
    DWORD pid = 0;
    BOOL in_job = FALSE;
    HANDLE process;
    GetWindowThreadProcessId(window, &pid);
    if (!pid || (expected_pid && expected_pid != pid)) return 0;
    process = OpenProcess(PROCESS_QUERY_INFORMATION, FALSE, pid);
    if (!process) return 0;
    if (!IsProcessInJob(process, policy->job, &in_job)) in_job = FALSE;
    CloseHandle(process);
    return in_job;
}

struct search {
    struct wb_window_policy *policy;
    HWND foreground, result;
    DWORD pid;
    uint64_t score;
};

static BOOL CALLBACK find_primary(HWND window, LPARAM argument) {
    struct search *search = (struct search *)argument;
    LONG_PTR style, exstyle;
    wchar_t class_name[64];
    RECT client;
    uint64_t area, score;
    DWORD pid;
    if (!IsWindowVisible(window) || IsIconic(window) || GetWindow(window, GW_OWNER)) return TRUE;
    style = GetWindowLongPtrW(window, GWL_STYLE);
    exstyle = GetWindowLongPtrW(window, GWL_EXSTYLE);
    if ((style & WS_CHILD) || (exstyle & (WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE | WS_EX_DLGMODALFRAME))) return TRUE;
    if (!GetClassNameW(window, class_name, 64) || !wcscmp(class_name, L"#32770")) return TRUE;
    if (!GetClientRect(window, &client) || client.right < 160 || client.bottom < 120) return TRUE;
    if (!owned_window(search->policy, window, 0)) return TRUE;
    GetWindowThreadProcessId(window, &pid);
    area = (uint64_t)client.right * (uint64_t)client.bottom;
    /* Foreground content wins over a large launcher left behind. A foreground
       dialog resolves to its root owner, so it never becomes the content window. */
    score = area + (window == search->foreground ? (UINT64_C(1) << 62) : 0);
    if (!search->result || score > search->score) {
        search->result = window; search->pid = pid; search->score = score;
    }
    return TRUE;
}

static int tagged_window(const struct wb_window_policy *policy) {
    return policy->window && owned_window(policy, policy->window, policy->pid)
        && GetPropW(policy->window, OWNER_PROPERTY) == (HANDLE)policy;
}

void wb_window_policy_close(struct wb_window_policy *policy) {
    if (tagged_window(policy)) {
        LONG_PTR style_mask = (LONG_PTR)(STYLE_FRAME | WS_POPUP | WS_MAXIMIZE);
        // Restore only our decoration changes. The program may have hidden,
        // disabled or minimized its launcher while handing off to the game.
        SetWindowLongPtrW(policy->window, GWL_STYLE,
            (GetWindowLongPtrW(policy->window, GWL_STYLE) & ~style_mask) | (policy->style & style_mask));
        SetWindowLongPtrW(policy->window, GWL_EXSTYLE,
            (GetWindowLongPtrW(policy->window, GWL_EXSTYLE) & ~(LONG_PTR)EXSTYLE_FRAME)
                | (policy->exstyle & EXSTYLE_FRAME));
        SetWindowPos(policy->window, NULL, policy->rectangle.left, policy->rectangle.top,
            policy->rectangle.right - policy->rectangle.left, policy->rectangle.bottom - policy->rectangle.top,
            SWP_NOACTIVATE | SWP_NOZORDER | SWP_ASYNCWINDOWPOS | SWP_FRAMECHANGED);
        RemovePropW(policy->window, OWNER_PROPERTY);
    }
    policy->window = NULL;
}

static int geometry_matches(struct wb_window_policy *policy, RECT *client, POINT *origin) {
    origin->x = origin->y = 0;
    return GetClientRect(policy->window, client) && ClientToScreen(policy->window, origin)
        && origin->x == 0 && origin->y == 0
        && client->right == policy->width && client->bottom == policy->height
        && !(GetWindowLongPtrW(policy->window, GWL_STYLE) & STYLE_FRAME)
        && !(GetWindowLongPtrW(policy->window, GWL_EXSTYLE) & EXSTYLE_FRAME);
}

void wb_window_policy_tick(struct wb_window_policy *policy) {
    struct search search = {0};
    ULONGLONG now = GetTickCount64();
    RECT client = {0};
    POINT origin = {0};
    int matches;
    if (!policy->width) return;
    search.policy = policy;
    search.foreground = GetAncestor(GetForegroundWindow(), GA_ROOTOWNER);
    EnumWindows(find_primary, (LPARAM)&search);
    if (search.result != policy->candidate || search.pid != policy->candidate_pid) {
        policy->candidate = search.result; policy->candidate_pid = search.pid;
        policy->candidate_since = now;
    }
    if (policy->window && !tagged_window(policy)) policy->window = NULL;
    if (search.result == policy->rejected && search.pid == policy->rejected_pid) return;
    /* Ignore transient splash windows. Keep looking throughout the Job lifetime:
       launchers and their descendants may create the real game much later. */
    if (search.result != policy->window && search.result && now - policy->candidate_since >= 500) {
        wb_window_policy_close(policy);
        policy->window = search.result; policy->pid = search.pid;
        policy->style = GetWindowLongPtrW(policy->window, GWL_STYLE);
        policy->exstyle = GetWindowLongPtrW(policy->window, GWL_EXSTYLE);
        if (!GetWindowRect(policy->window, &policy->rectangle)
            || !SetPropW(policy->window, OWNER_PROPERTY, (HANDLE)policy)) {
            fprintf(stderr, "wine-bridge: borderless ownership tag failed (%lu)\n", GetLastError());
            policy->rejected = policy->window; policy->rejected_pid = policy->pid;
            policy->window = NULL;
            return;
        }
        policy->attempts = 0; policy->confirmed = 0; policy->next_attempt = now;
        fprintf(stderr, "wine-bridge: borderless target pid=%lu hwnd=%p requested=%dx%d screen=%dx%d\n",
            policy->pid, policy->window, policy->width, policy->height,
            GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN));
    }
    if (!tagged_window(policy) || now < policy->next_attempt) return;
    matches = geometry_matches(policy, &client, &origin);
    if (matches) {
        if (!policy->confirmed) {
            fprintf(stderr, "wine-bridge: borderless applied pid=%lu actual=%ld,%ld %ldx%ld\n",
                policy->pid, origin.x, origin.y, client.right, client.bottom);
            fflush(stderr); policy->confirmed = 1;
        }
        return;
    }
    if (policy->attempts > MAX_ATTEMPTS) return;
    if (policy->attempts == MAX_ATTEMPTS) {
        RECT outer;
        // A fixed-size application may reject WM_WINDOWPOSCHANGING. Stop
        // resizing it; center its actual client when it fits, without stretching.
        if (client.right > 0 && client.bottom > 0 && client.right <= policy->width
            && client.bottom <= policy->height && GetWindowRect(policy->window, &outer))
            SetWindowPos(policy->window, NULL,
                (policy->width - client.right) / 2 - (origin.x - outer.left),
                (policy->height - client.bottom) / 2 - (origin.y - outer.top), 0, 0,
                SWP_NOSIZE | SWP_NOACTIVATE | SWP_NOZORDER | SWP_ASYNCWINDOWPOS);
        fprintf(stderr, "wine-bridge: borderless adjustment stopped pid=%lu actual=%ld,%ld %ldx%ld requested=%dx%d\n",
            policy->pid, origin.x, origin.y, client.right, client.bottom, policy->width, policy->height);
        ++policy->attempts;
        return;
    }
    ++policy->attempts;
    policy->confirmed = 0;
    policy->next_attempt = now + 750;
    SetLastError(0);
    LONG_PTR previous = SetWindowLongPtrW(policy->window, GWL_STYLE,
        (GetWindowLongPtrW(policy->window, GWL_STYLE) & ~(STYLE_FRAME | WS_MAXIMIZE)) | WS_POPUP);
    if (!previous && GetLastError()) {
        fprintf(stderr, "wine-bridge: borderless style failed (%lu)\n", GetLastError());
        return;
    }
    LONG_PTR exstyle = GetWindowLongPtrW(policy->window, GWL_EXSTYLE) & ~EXSTYLE_FRAME;
    SetWindowLongPtrW(policy->window, GWL_EXSTYLE, exstyle);
    RECT frame = {0, 0, policy->width, policy->height};
    // A foreign HMENU cannot safely be detached and reattached. Preserve it and
    // place the non-client area above/outside the container, leaving the exact
    // requested client rectangle visible. Switching windows then loses no menu.
    if (!AdjustWindowRectEx(&frame, (DWORD)GetWindowLongPtrW(policy->window, GWL_STYLE),
                            GetMenu(policy->window) != NULL, (DWORD)exstyle)) {
        fprintf(stderr, "wine-bridge: borderless client calculation failed (%lu)\n", GetLastError());
        return;
    }
    if (!SetWindowPos(policy->window, NULL, frame.left, frame.top, frame.right - frame.left, frame.bottom - frame.top,
            SWP_NOACTIVATE | SWP_NOZORDER | SWP_ASYNCWINDOWPOS | SWP_FRAMECHANGED))
        fprintf(stderr, "wine-bridge: borderless placement failed (%lu)\n", GetLastError());
    geometry_matches(policy, &client, &origin);
    fprintf(stderr, "wine-bridge: borderless attempt=%d pid=%lu actual=%ld,%ld %ldx%ld requested=%dx%d\n",
        policy->attempts, policy->pid, origin.x, origin.y, client.right, client.bottom, policy->width, policy->height);
    fflush(stderr);
}
