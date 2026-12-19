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
    if (policy->viewport) policy->viewport(policy->viewport_context, NULL);
}

static int geometry_matches(struct wb_window_policy *policy, RECT *client, POINT *origin) {
    origin->x = origin->y = 0;
    return GetClientRect(policy->window, client) && ClientToScreen(policy->window, origin)
        && origin->x == 0 && origin->y == 0
        && client->right == policy->content_width && client->bottom == policy->content_height
        && (policy->preserve_frame || (!(GetWindowLongPtrW(policy->window, GWL_STYLE) & STYLE_FRAME)
        && !(GetWindowLongPtrW(policy->window, GWL_EXSTYLE) & EXSTYLE_FRAME)));
}

static void activate_initial_window(struct wb_window_policy *policy, ULONGLONG now) {
    HWND foreground = GetForegroundWindow();
    if (policy->activation_attempts >= MAX_ATTEMPTS || now < policy->next_activation) return;
    if (foreground == policy->window || (foreground && IsChild(policy->window, foreground))) {
        policy->activation_attempts = MAX_ATTEMPTS;
        return;
    }
    /* A foreground-only DirectInput device can fail to acquire before the first
       click when no desktop/WM activates the borderless window. Activate once
       at startup/handoff, never run a perpetual focus-stealing loop. */
    ++policy->activation_attempts;
    policy->next_activation = now + 750;
    if (!IsWindowEnabled(policy->window)) return;
    if (foreground && foreground != GetDesktopWindow() && foreground != GetShellWindow()) {
        if (!owned_window(policy, foreground, 0)) return;
        if (GetAncestor(foreground, GA_ROOTOWNER) == policy->window) return; /* owned dialog */
    }
    BOOL activated = SetForegroundWindow(policy->window);
    fprintf(stderr, "wine-bridge: borderless activation pid=%lu attempt=%d result=%d\n",
        policy->pid, policy->activation_attempts, activated != FALSE);
    fflush(stderr);
    if (activated) policy->activation_attempts = MAX_ATTEMPTS;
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
        if (!GetClientRect(policy->window, &client)) return;
        policy->content_width = client.right; policy->content_height = client.bottom;
        policy->preserve_frame=0;
        policy->attempts = 0; policy->confirmed = 0; policy->next_attempt = now;
        policy->activation_attempts = 0; policy->next_activation = now;
        fprintf(stderr, "wine-bridge: borderless target pid=%lu hwnd=%p requested=%dx%d screen=%dx%d\n",
            policy->pid, policy->window, policy->width, policy->height,
            GetSystemMetrics(SM_CXSCREEN), GetSystemMetrics(SM_CYSCREEN));
    }
    if (!tagged_window(policy)) {
        if (policy->viewport) policy->viewport(policy->viewport_context, NULL);
        return;
    }
    activate_initial_window(policy, now);
    if (now < policy->next_attempt) return;
    matches = geometry_matches(policy, &client, &origin);
    if (policy->confirmed && !matches && client.right>0 && client.bottom>0) {
        // A game may recreate/reset its own backbuffer or change resolution later.
        // Follow the new client size instead of restoring an old container size.
        policy->content_width=client.right; policy->content_height=client.bottom;
        policy->attempts=0; policy->confirmed=0;
        matches=geometry_matches(policy,&client,&origin);
    }
    if (matches) {
        if (!policy->confirmed) {
            fprintf(stderr, "wine-bridge: borderless applied pid=%lu actual=%ld,%ld %ldx%ld\n",
                policy->pid, origin.x, origin.y, client.right, client.bottom);
            fflush(stderr); policy->confirmed = 1;
        }
        HWND foreground=GetForegroundWindow();
        RECT visible={origin.x,origin.y,origin.x+client.right,origin.y+client.bottom};
        // Preserve access to modal dialogs, other programs and their controls.
        if (policy->viewport) policy->viewport(policy->viewport_context,
            foreground==policy->window && IsWindowEnabled(policy->window) ? &visible : NULL);
        return;
    }
    if (policy->attempts > MAX_ATTEMPTS) return;
    if (policy->attempts == MAX_ATTEMPTS) {
        // Some fixed-size programs reject the outer-size change needed to hide
        // decorations without changing their client. Restore the original frame
        // outside the root, preserving the backbuffer rather than stretching it.
        LONG_PTR mask=(LONG_PTR)(STYLE_FRAME | WS_POPUP | WS_MAXIMIZE);
        LONG_PTR style=(GetWindowLongPtrW(policy->window,GWL_STYLE)&~mask) | (policy->style&mask);
        LONG_PTR exstyle=(GetWindowLongPtrW(policy->window,GWL_EXSTYLE)&~(LONG_PTR)EXSTYLE_FRAME)
            | (policy->exstyle&EXSTYLE_FRAME);
        SetWindowLongPtrW(policy->window,GWL_STYLE,style);
        SetWindowLongPtrW(policy->window,GWL_EXSTYLE,exstyle);
        RECT frame={0,0,policy->content_width,policy->content_height};
        if (AdjustWindowRectEx(&frame,(DWORD)style,GetMenu(policy->window)!=NULL,(DWORD)exstyle)) {
            policy->preserve_frame=1;
            SetWindowPos(policy->window,NULL,frame.left,frame.top,frame.right-frame.left,frame.bottom-frame.top,
                SWP_NOACTIVATE|SWP_NOZORDER|SWP_ASYNCWINDOWPOS|SWP_FRAMECHANGED);
        }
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
    RECT frame = {0, 0, policy->content_width, policy->content_height};
    // A foreign HMENU cannot safely be detached and reattached. Preserve it and
    // place the non-client area above/outside the root. Keep the game's client
    // unchanged: changing it can stretch its image without changing hit testing.
    // Android fits the client and pointer together using one root viewport.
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
