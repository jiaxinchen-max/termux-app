/* Wine-side process/input bridge. Wire format is defined by the Android caller. */
#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#define WIN32_LEAN_AND_MEAN
#define _WIN32_WINNT 0x0601
#include <winsock2.h>
#include <windows.h>
#include <tlhelp32.h>
#include <psapi.h>
#include <shellapi.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <wchar.h>
#include <errno.h>
#include "protocol.h"
#include "window_policy.h"
#include "text_protocol.h"

#define COMPLETION_JOB 1
#define COMPLETION_STOP 2
#define COMPLETION_FAILURE 3

struct bridge {
    SOCKET socket;
    HANDLE completion;
    volatile LONG stopping;
    const wchar_t *directory;
    HANDLE job;
    struct wb_text_state text;
    int desktop_scope;
};

static void failure(const char *operation) {
    fprintf(stderr, "wine-bridge: %s failed (Windows error %lu)\n", operation, GetLastError());
    fflush(stderr);
}

/* Only system-directory Wine helpers may outlive a finished program-only game.
   A hidden/windowless or unknown descendant is still a live program. */
static int is_wine_helper(HANDLE process) {
    wchar_t image[32768], directory[MAX_PATH];
    DWORD length = sizeof(image) / sizeof(*image);
    const wchar_t *name;
    UINT count = GetWindowsDirectoryW(directory, MAX_PATH);
    if (!count || count >= MAX_PATH || !QueryFullProcessImageNameW(process, 0, image, &length)) return 0;
    if (_wcsnicmp(image, directory, count) || image[count] != L'\\') return 0;
    name = image + count + 1;
    if (!_wcsnicmp(name, L"system32\\", 9) || !_wcsnicmp(name, L"syswow64\\", 9)) name += 9;
    else return 0;
    return !_wcsicmp(name, L"explorer.exe") || !_wcsicmp(name, L"conhost.exe")
        || !_wcsicmp(name, L"services.exe") || !_wcsicmp(name, L"winedevice.exe")
        || !_wcsicmp(name, L"rpcss.exe") || !_wcsicmp(name, L"plugplay.exe")
        || !_wcsicmp(name, L"svchost.exe");
}

static int only_wine_helpers(HANDLE job) {
    JOBOBJECT_BASIC_PROCESS_ID_LIST *list = NULL;
    int helpers_only = 0;
    for (DWORD capacity = 64; capacity <= 4096; capacity *= 2) {
        DWORD bytes = sizeof(*list) + (capacity - 1) * sizeof(ULONG_PTR);
        list = calloc(1, bytes);
        if (!list) return 0;
        if (!QueryInformationJobObject(job, JobObjectBasicProcessIdList, list, bytes, NULL)) {
            DWORD error = GetLastError();
            free(list); list = NULL;
            if (error == ERROR_MORE_DATA) continue;
            return 0;
        }
        if (list->NumberOfProcessIdsInList > capacity
            || list->NumberOfAssignedProcesses != list->NumberOfProcessIdsInList) {
            free(list); return 0;
        }
        helpers_only = 1;
        for (DWORD i = 0; i < list->NumberOfProcessIdsInList; ++i) {
            DWORD pid = (DWORD)list->ProcessIdList[i];
            HANDLE process = OpenProcess(PROCESS_QUERY_INFORMATION | SYNCHRONIZE, FALSE, pid);
            BOOL member = FALSE;
            // PID reuse, inaccessible identities or concurrent membership changes fail closed.
            if (!process) { helpers_only = 0; break; }
            int live = WaitForSingleObject(process, 0) != WAIT_OBJECT_0;
            if (live && (!IsProcessInJob(process, job, &member) || !member || !is_wine_helper(process)))
                helpers_only = 0;
            CloseHandle(process);
            if (!helpers_only) break;
        }
        free(list);
        return helpers_only;
    }
    return 0;
}

static wchar_t *from_utf8(const char *text) {
    int count = MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text, -1, NULL, 0);
    wchar_t *result;
    if (!count) return NULL;
    result = calloc((size_t)count, sizeof(*result));
    if (!result) return NULL;
    if (!MultiByteToWideChar(CP_UTF8, MB_ERR_INVALID_CHARS, text, -1, result, count)) {
        free(result); return NULL;
    }
    return result;
}

static int send_packet(struct bridge *bridge, const uint8_t *packet,
                        const struct sockaddr_in *destination) {
    if (sendto(bridge->socket, (const char *)packet, WB_PACKET_SIZE, 0,
               (const struct sockaddr *)destination, sizeof(*destination)) == SOCKET_ERROR) {
        fprintf(stderr, "wine-bridge: send failed (%d)\n", WSAGetLastError());
        return 0;
    }
    return 1;
}

static DWORD process_id(const wchar_t *name) {
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    PROCESSENTRY32W entry = {0};
    DWORD pid = 0;
    if (snapshot == INVALID_HANDLE_VALUE) { failure("process snapshot"); return 0; }
    entry.dwSize = sizeof(entry);
    if (Process32FirstW(snapshot, &entry)) do {
        if (!_wcsicmp(entry.szExeFile, name)) { pid = entry.th32ProcessID; break; }
    } while (Process32NextW(snapshot, &entry));
    CloseHandle(snapshot);
    return pid;
}

struct process_record {
    DWORD pid, affinity;
    uint64_t memory;
    BOOL wow64;
    char name[4 * MAX_PATH];
};

static void list_processes(struct bridge *bridge, const struct sockaddr_in *peer) {
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    PROCESSENTRY32W entry = {0};
    struct process_record *records = NULL;
    size_t count = 0, capacity = 0;
    uint8_t packet[WB_PACKET_SIZE];
    if (snapshot == INVALID_HANDLE_VALUE) { failure("list snapshot"); return; }
    entry.dwSize = sizeof(entry);
    if (Process32FirstW(snapshot, &entry)) do {
        HANDLE process = OpenProcess(PROCESS_QUERY_INFORMATION | PROCESS_VM_READ, FALSE, entry.th32ProcessID);
        PROCESS_MEMORY_COUNTERS memory = {0};
        DWORD_PTR mask = 0, system_mask = 0;
        BOOL wow64 = FALSE;
        struct process_record *record;
        if (!process) continue; // An exited/inaccessible process cannot supply a live record.
        memory.cb = sizeof(memory);
        if (!GetProcessMemoryInfo(process, &memory, sizeof(memory))
            || !GetProcessAffinityMask(process, &mask, &system_mask)
            || !IsWow64Process(process, &wow64)) {
            CloseHandle(process); continue;
        }
        CloseHandle(process);
        if (count == UINT16_MAX) { fprintf(stderr, "wine-bridge: process list exceeds wire capacity\n"); break; }
        if (count == capacity) {
            size_t next_capacity = capacity ? capacity * 2 : 32;
            struct process_record *next = realloc(records, next_capacity * sizeof(*records));
            if (!next) { fprintf(stderr, "wine-bridge: process list allocation failed\n"); goto done; }
            records = next; capacity = next_capacity;
        }
        record = &records[count];
        memset(record, 0, sizeof(*record));
        if (!WideCharToMultiByte(CP_UTF8, 0, entry.szExeFile, -1,
                                record->name, sizeof(record->name), NULL, NULL)) continue;
        record->pid = entry.th32ProcessID; record->memory = memory.WorkingSetSize;
        record->affinity = (DWORD)mask; record->wow64 = wow64;
        ++count;
    } while (!InterlockedCompareExchange(&bridge->stopping, 0, 0) && Process32NextW(snapshot, &entry));
    for (size_t index = 0; index < count; ++index) {
        struct process_record *record = &records[index];
        wb_process_packet(packet, (uint16_t)count, (uint16_t)index, record->pid,
            record->memory, record->affinity, record->wow64, record->name);
        if (!send_packet(bridge, packet, peer)) break;
    }
done:
    free(records);
    CloseHandle(snapshot);
}

struct window_search { DWORD pid; HWND result; };
static BOOL CALLBACK find_window(HWND window, LPARAM value) {
    struct window_search *search = (struct window_search *)value;
    DWORD pid = 0;
    GetWindowThreadProcessId(window, &pid);
    if (pid == search->pid && IsWindowVisible(window) && !GetWindow(window, GW_OWNER)
        && !(GetWindowLongPtrW(window, GWL_EXSTYLE) & WS_EX_TOOLWINDOW)) {
        search->result = window; return FALSE;
    }
    return TRUE;
}

static void execute(struct bridge *bridge, const struct wb_request *request,
                    const struct sockaddr_in *peer) {
    wchar_t *name = NULL, *parameters = NULL;
    HANDLE process = NULL;
    DWORD pid;
    switch (request->command) {
    case WB_EXIT:
        PostQueuedCompletionStatus(bridge->completion, 0, COMPLETION_STOP, NULL);
        return;
    case WB_LIST_PROCESSES:
        list_processes(bridge, peer);
        return;
    case WB_MOUSE: {
        POINT position;
        uint8_t packet[WB_PACKET_SIZE];
        DWORD dx = request->flags & MOUSEEVENTF_ABSOLUTE ? (uint16_t)request->dx : (DWORD)(LONG)request->dx;
        DWORD dy = request->flags & MOUSEEVENTF_ABSOLUTE ? (uint16_t)request->dy : (DWORD)(LONG)request->dy;
        mouse_event(request->flags, dx, dy,
                    (DWORD)(LONG)request->wheel, 0);
        if (request->feedback) {
            if (!GetCursorPos(&position)) { failure("cursor position"); return; }
            wb_cursor_packet(packet, (int16_t)position.x, (int16_t)position.y);
            send_packet(bridge, packet, peer);
        }
        return;
    }
    case WB_KEYBOARD:
        keybd_event(request->vkey, 0, request->flags, 0);
        return;
    default:
        name = from_utf8(request->name);
        if (!name) { fprintf(stderr, "wine-bridge: invalid UTF-8 name or allocation failure\n"); return; }
    }
    switch (request->command) {
    case WB_EXEC: {
        SHELLEXECUTEINFOW info = {0};
        parameters = from_utf8(request->parameters);
        if (!parameters) { fprintf(stderr, "wine-bridge: invalid UTF-8 parameters\n"); break; }
        info.cbSize = sizeof(info); info.fMask = SEE_MASK_NOCLOSEPROCESS | SEE_MASK_NOASYNC | SEE_MASK_FLAG_NO_UI;
        info.lpVerb = L"open"; info.lpFile = name; info.lpParameters = parameters;
        info.lpDirectory = bridge->directory; info.nShow = SW_SHOWNORMAL;
        if (!ShellExecuteExW(&info)) failure("execute program");
        if (info.hProcess) CloseHandle(info.hProcess);
        break;
    }
    case WB_KILL_PROCESS:
        pid = process_id(name);
        if (!pid) { fprintf(stderr, "wine-bridge: process not found for termination\n"); break; }
        process = OpenProcess(PROCESS_TERMINATE, FALSE, pid);
        if (!process || !TerminateProcess(process, 1)) failure("terminate process");
        break;
    case WB_SET_AFFINITY:
        pid = request->pid ? request->pid : process_id(name);
        if (!pid) { fprintf(stderr, "wine-bridge: process not found for affinity\n"); break; }
        process = OpenProcess(PROCESS_SET_INFORMATION, FALSE, pid);
        if (!process || !SetProcessAffinityMask(process, request->mask)) failure("set affinity");
        break;
    case WB_BRING_TO_FRONT: {
        HWND window = (HWND)(uintptr_t)request->window;
        if (!window) {
            struct window_search search = {process_id(name), NULL};
            if (search.pid) EnumWindows(find_window, (LPARAM)&search);
            window = search.result;
        }
        if (!window || !IsWindow(window)) { fprintf(stderr, "wine-bridge: target window not found\n"); break; }
        ShowWindow(window, SW_RESTORE);
        SwitchToThisWindow(window, TRUE);
        break;
    }
    default:
        break;
    }
    if (process) CloseHandle(process);
    free(parameters); free(name);
}

static int text_target(void *context, uint64_t *window, uint32_t *pid) {
    struct bridge *bridge=context;
    HWND foreground=GetForegroundWindow();
    DWORD process_id=0;
    BOOL member=FALSE;
    if (!foreground || !IsWindowVisible(foreground)) return 0;
    DWORD target_thread=GetWindowThreadProcessId(foreground,&process_id);
    if (!target_thread) return 0;
    HANDLE process=OpenProcess(PROCESS_QUERY_INFORMATION|SYNCHRONIZE,FALSE,process_id);
    if (!process) return 0;
    int valid=WaitForSingleObject(process,0)==WAIT_TIMEOUT
        && IsProcessInJob(process,bridge->job,&member) && member;
    if (bridge->desktop_scope && WaitForSingleObject(process,0)==WAIT_TIMEOUT) {
        wchar_t own[256],target[256]; DWORD size=0;
        /* A pure desktop has user-launched programs outside our Job. Keep them bound
           to this Windows desktop (and implicitly this Wine server/prefix). */
        valid=GetUserObjectInformationW(GetThreadDesktop(GetCurrentThreadId()),UOI_NAME,own,sizeof(own),&size)
            && GetUserObjectInformationW(GetThreadDesktop(target_thread),UOI_NAME,target,sizeof(target),&size)
            && !wcscmp(own,target);
    }
    CloseHandle(process);
    if (valid) { *window=(uint64_t)(uintptr_t)foreground; *pid=process_id; }
    return valid;
}

static int text_inject(void *context, uint64_t window, uint32_t pid,
                       const uint16_t *text, uint16_t count) {
    uint64_t current=0; uint32_t process=0;
    if (!text_target(context,&current,&process) || current!=window || process!=pid)
        return WB_TEXT_REJECTED;
    INPUT input[WB_TEXT_MAX*2]={0};
    for (unsigned i=0;i<count;++i) {
        input[i*2].type=INPUT_KEYBOARD;
        input[i*2].ki.wScan=text[i];
        input[i*2].ki.dwFlags=KEYEVENTF_UNICODE;
        input[i*2+1]=input[i*2];
        input[i*2+1].ki.dwFlags|=KEYEVENTF_KEYUP;
    }
    UINT sent=SendInput(count*2,input,sizeof(INPUT));
    if (sent==count*2) return WB_TEXT_OK;
    /* A partial injection is never retried automatically. Release an unmatched down. */
    if (sent&1) SendInput(1,&input[sent],sizeof(INPUT));
    return sent?WB_TEXT_UNKNOWN:WB_TEXT_REJECTED;
}

static DWORD WINAPI serve(void *argument) {
    struct bridge *bridge = argument;
    uint8_t packet[WB_PACKET_SIZE + 1];
    while (!InterlockedCompareExchange(&bridge->stopping, 0, 0)) {
        struct sockaddr_in peer;
        int peer_size = sizeof(peer);
        int size = recvfrom(bridge->socket, (char *)packet, sizeof(packet), 0,
                            (struct sockaddr *)&peer, &peer_size);
        struct wb_request request;
        if (size == SOCKET_ERROR) {
            int error = WSAGetLastError();
            if (InterlockedCompareExchange(&bridge->stopping, 0, 0)) break;
            if (error==WSAETIMEDOUT) { wb_text_expire(&bridge->text,GetTickCount64()); continue; }
            if (error == WSAEMSGSIZE) { fprintf(stderr, "wine-bridge: oversized datagram rejected\n"); continue; }
            fprintf(stderr, "wine-bridge: receive failed (%d)\n", error);
            PostQueuedCompletionStatus(bridge->completion, 0, COMPLETION_FAILURE, NULL);
            break;
        }
        if (peer.sin_family != AF_INET || peer.sin_addr.s_addr != htonl(INADDR_LOOPBACK)
            || peer.sin_port != htons(WB_ANDROID_PORT)) continue;
        uint8_t response[WB_PACKET_SIZE];
        int text_result=wb_text_handle(&bridge->text,packet,(size_t)size,GetTickCount64(),
                                       text_target,text_inject,bridge,response);
        if (text_result>=0) {
            if (text_result) send_packet(bridge,response,&peer);
            continue;
        }
        if (!wb_decode(packet, (size_t)size, &request)) {
            fprintf(stderr, "wine-bridge: invalid request rejected (%d bytes)\n", size);
            continue;
        }
        execute(bridge, &request, &peer);
    }
    return 0;
}

/* Quote every argv element by the Windows C runtime rules, including trailing backslashes. */
static wchar_t *command_line(int count, wchar_t **arguments) {
    size_t capacity = 1, at = 0;
    wchar_t *line;
    for (int i = 0; i < count; ++i) {
        size_t length = wcslen(arguments[i]);
        if (length > 16382 || capacity + 2 * length + 3 > 32767) return NULL;
        capacity += 2 * length + 3;
    }
    line = calloc(capacity, sizeof(*line));
    if (!line) return NULL;
    for (int i = 0; i < count; ++i) {
        const wchar_t *p = arguments[i];
        if (i) line[at++] = L' ';
        line[at++] = L'"';
        while (*p) {
            size_t slashes = 0;
            while (*p == L'\\') { ++slashes; ++p; }
            if (!*p || *p == L'"') slashes *= 2;
            while (slashes--) line[at++] = L'\\';
            if (*p == L'"') line[at++] = L'\\';
            if (*p) line[at++] = *p++;
        }
        line[at++] = L'"';
    }
    return line;
}

/* One fixed-size, loopback-only response; heartbeat restores state after a host resume. */
static void report_program_viewport(void *context, const RECT *client) {
    static int32_t previous[6];
    static ULONGLONG last_sent;
    struct bridge *bridge=context;
    if (bridge->socket==INVALID_SOCKET) return;
    int32_t geometry[6]={0};
    uint8_t packet[WB_PACKET_SIZE]={WB_VIEWPORT};
    struct sockaddr_in android={0};
    ULONGLONG now=GetTickCount64();
    if (client && client->left>=0 && client->top>=0 && client->right<=GetSystemMetrics(SM_CXSCREEN)
        && client->bottom<=GetSystemMetrics(SM_CYSCREEN)) {
        geometry[0]=client->left; geometry[1]=client->top;
        geometry[2]=client->right-client->left; geometry[3]=client->bottom-client->top;
        geometry[4]=GetSystemMetrics(SM_CXSCREEN); geometry[5]=GetSystemMetrics(SM_CYSCREEN);
    }
    if (!memcmp(previous,geometry,sizeof(geometry)) && now-last_sent<1000) return;
    for (int i=0;i<6;++i)
        for (int b=0;b<4;++b) packet[1+i*4+b]=(uint8_t)((uint32_t)geometry[i]>>(b*8));
    android.sin_family=AF_INET; android.sin_addr.s_addr=htonl(INADDR_LOOPBACK);
    android.sin_port=htons(WB_ANDROID_PORT);
    if (send_packet(bridge,packet,&android)) {
        memcpy(previous,geometry,sizeof(geometry)); last_sent=now;
    }
}

int wmain(int argc, wchar_t **argv) {
    struct bridge bridge = {0};
    bridge.socket=INVALID_SOCKET;
    LARGE_INTEGER counter;
    QueryPerformanceCounter(&counter);
    bridge.text.epoch=(uint64_t)counter.QuadPart^((uint64_t)GetCurrentProcessId()<<32)^GetTickCount64();
    if (!bridge.text.epoch) bridge.text.epoch=1; /* connection identity, not an authentication secret */
    struct wb_window_policy window_policy = {0};
    WSADATA wsa;
    HANDLE job = NULL, thread = NULL;
    HANDLE desktop_owner = NULL;
    PROCESS_INFORMATION child = {0};
    STARTUPINFOW startup = {0};
    JOBOBJECT_EXTENDED_LIMIT_INFORMATION limits = {0};
    JOBOBJECT_ASSOCIATE_COMPLETION_PORT association = {0};
    struct sockaddr_in address = {0}, android = {0};
    uint8_t init[WB_PACKET_SIZE] = {WB_INIT};
    DWORD affinity = 0, result = 3;
    ULONGLONG helpers_since = 0;
    int target = 1, winsock = 0;
    int desktop_service=argc==2 && !wcscmp(argv[1],L"/desktop-service");
    bridge.desktop_scope=desktop_service;
    wchar_t *line = NULL;
    while (target < argc && (!wcscmp(argv[target], L"/dir") || !wcscmp(argv[target], L"/affinity")
                            || !wcscmp(argv[target], L"/borderless"))) {
        if (target + 1 >= argc) goto usage;
        if (!wcscmp(argv[target], L"/dir")) bridge.directory = argv[target + 1];
        else if (!wcscmp(argv[target], L"/borderless")) {
            if (window_policy.width || !wb_parse_geometry(argv[target + 1], &window_policy.width,
                                                          &window_policy.height)) goto usage;
        } else {
            wchar_t *end;
            unsigned long long value;
            errno = 0;
            value = wcstoull(argv[target + 1], &end, 16);
            if (!argv[target + 1][0] || *end || errno || !value || value > UINT32_MAX) goto usage;
            affinity = (DWORD)value;
        }
        target += 2;
    }
    if (!desktop_service && target >= argc) goto usage;
    // Geometry is expressed in X11 pixels, even when a prefix uses 120/144/192 DPI.
    // This changes only the bridge's coordinate interpretation, not the game's DPI policy.
    if (window_policy.width && !SetProcessDPIAware()) failure("set borderless DPI awareness");
    if (window_policy.width) {
        window_policy.viewport=report_program_viewport;
        window_policy.viewport_context=&bridge;
    }
    if (!desktop_service) {
        line = command_line(argc - target, argv + target);
        if (!line) { fprintf(stderr, "wine-bridge: command line too long or allocation failed\n"); return 2; }
    } else {
        DWORD owner=0;
        GetWindowThreadProcessId(GetDesktopWindow(),&owner);
        if (!owner || owner==GetCurrentProcessId()) { failure("desktop identity"); goto cleanup; }
        desktop_owner=OpenProcess(SYNCHRONIZE,FALSE,owner);
        if (!desktop_owner) { failure("desktop owner"); goto cleanup; }
    }
    job = CreateJobObjectW(NULL, NULL);
    if (!job) { failure("create job"); goto cleanup; }
    bridge.job=job;
    window_policy.job = job;
    limits.BasicLimitInformation.LimitFlags = JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;
    if (!SetInformationJobObject(job, JobObjectExtendedLimitInformation, &limits, sizeof(limits))) {
        failure("set job limits"); goto cleanup;
    }
    bridge.completion = CreateIoCompletionPort(INVALID_HANDLE_VALUE, NULL, 0, 1);
    if (!bridge.completion) { failure("create job completion port"); goto cleanup; }
    association.CompletionKey = (void *)COMPLETION_JOB;
    association.CompletionPort = bridge.completion;
    if (!SetInformationJobObject(job, JobObjectAssociateCompletionPortInformation, &association, sizeof(association))) {
        failure("associate job completion"); goto cleanup;
    }
    if (WSAStartup(MAKEWORD(2, 2), &wsa)) { fprintf(stderr, "wine-bridge: WSAStartup failed\n"); goto cleanup; }
    winsock = 1;
    bridge.socket = socket(AF_INET, SOCK_DGRAM, IPPROTO_UDP);
    if (bridge.socket == INVALID_SOCKET) { failure("create UDP socket"); goto cleanup; }
    DWORD receive_timeout=500;
    if (setsockopt(bridge.socket,SOL_SOCKET,SO_RCVTIMEO,(const char *)&receive_timeout,sizeof(receive_timeout))) {
        failure("set receive timeout"); goto cleanup;
    }
    // Exclusive ownership: a second bridge must fail, never steal an active session's packets.
    address.sin_family = AF_INET; address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    address.sin_port = htons(WB_SERVER_PORT);
    if (bind(bridge.socket, (const struct sockaddr *)&address, sizeof(address)) == SOCKET_ERROR) {
        fprintf(stderr, "wine-bridge: bind 127.0.0.1:%d failed (%d)\n", WB_SERVER_PORT, WSAGetLastError()); goto cleanup;
    }
    thread = CreateThread(NULL, 0, serve, &bridge, 0, NULL);
    if (!thread) { failure("create server thread"); goto cleanup; }
    android.sin_family = AF_INET; android.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    android.sin_port = htons(WB_ANDROID_PORT);
    if (!send_packet(&bridge, init, &android)) goto cleanup;
    if (desktop_service) { fprintf(stderr,"wine-bridge: desktop service started\n"); fflush(stderr); }
    if (!desktop_service) {
    startup.cb = sizeof(startup);
    if (!CreateProcessW(argv[target], line, NULL, NULL, FALSE, CREATE_SUSPENDED | CREATE_UNICODE_ENVIRONMENT,
                        NULL, bridge.directory, &startup, &child)) {
        failure("start target"); result = 4; goto cleanup;
    }
    if (!AssignProcessToJobObject(job, child.hProcess)) { failure("assign target job"); goto startup_failure; }
    // Wine can accept Job affinity limits without applying them. Set the suspended
    // root process explicitly; descendants inherit its process affinity normally.
    if (affinity && !SetProcessAffinityMask(child.hProcess, affinity)) {
        failure("set target affinity"); goto startup_failure;
    }
    if (ResumeThread(child.hThread) == (DWORD)-1) { failure("resume target"); goto startup_failure; }
    CloseHandle(child.hThread); child.hThread = NULL;
    }
    for (;;) {
        DWORD message;
        ULONG_PTR key;
        OVERLAPPED *value;
        BOOL received = GetQueuedCompletionStatus(bridge.completion, &message, &key, &value,
                                                  window_policy.width || desktop_service ? 250 : INFINITE);
        if (!received && (!(window_policy.width || desktop_service) || GetLastError() != WAIT_TIMEOUT)) {
            failure("wait for job completion"); break;
        }
        if (received && key == COMPLETION_STOP) { result = 0; break; }
        if (received && key == COMPLETION_FAILURE) break;
        if (desktop_service && WaitForSingleObject(desktop_owner,0)==WAIT_OBJECT_0) { result=0; break; }
        if (!desktop_service && received && key == COMPLETION_JOB && message == JOB_OBJECT_MSG_ACTIVE_PROCESS_ZERO) {
            if (!GetExitCodeProcess(child.hProcess, &result)) { failure("get target exit code"); result = 3; }
            break;
        }
        wb_window_policy_tick(&window_policy);
        if (window_policy.width && WaitForSingleObject(child.hProcess, 0) == WAIT_OBJECT_0
            && only_wine_helpers(job)) {
            ULONGLONG now = GetTickCount64();
            if (!helpers_since) helpers_since = now;
            if (now - helpers_since >= 1500) {
                if (!GetExitCodeProcess(child.hProcess, &result)) { failure("get program exit code"); result = 3; }
                fprintf(stderr, "wine-bridge: program exited (%lu); only Wine helpers remain; closing owned Job\n", result);
                fflush(stderr);
                break; /* KILL_ON_JOB_CLOSE cleans only this bridge's remaining helpers. */
            }
        } else helpers_since = 0;
    }
    goto cleanup;
startup_failure:
    // Assignment may have failed; terminate the still-suspended target explicitly.
    TerminateProcess(child.hProcess, 3);
cleanup:
    wb_window_policy_close(&window_policy);
    InterlockedExchange(&bridge.stopping, 1);
    if (bridge.socket != INVALID_SOCKET) {
        shutdown(bridge.socket, SD_BOTH);
        closesocket(bridge.socket);
    }
    if (thread) { WaitForSingleObject(thread, INFINITE); CloseHandle(thread); }
    if (desktop_service) { fprintf(stderr,"wine-bridge: desktop service stopped\n"); fflush(stderr); }
    if (child.hThread) CloseHandle(child.hThread);
    if (child.hProcess) CloseHandle(child.hProcess);
    if (desktop_owner) CloseHandle(desktop_owner);
    if (job) CloseHandle(job);
    if (bridge.completion) CloseHandle(bridge.completion);
    if (winsock) WSACleanup();
    free(line);
    return (int)result;
usage:
    fprintf(stderr, "Usage: wine-bridge.exe [/dir DIRECTORY] [/affinity HEXMASK] [/borderless WxH] PROGRAM [ARGUMENTS...]\n"
                    "       wine-bridge.exe /desktop-service (inside the Wine virtual desktop)\n");
    return 2;
}
