#!/usr/bin/env python3
"""Run the real patched DirectInput lifecycle functions with a deterministic UDP peer.

Usage: test-input-lifecycle.py <patched-source> <output-directory>
Socket/Winsock/event calls are fixtures; no Android device is changed.
"""
from pathlib import Path
import subprocess
import sys

source, output = map(Path, sys.argv[1:])
output.mkdir(parents=True, exist_ok=True)
text = (source / 'dlls/dinput/gamepad.c').read_text()


def function(signature):
    start = text.index(signature)
    end = text.index('{', start) + 1
    depth = 1
    while depth:
        depth += (text[end] == '{') - (text[end] == '}')
        end += 1
    return text[start:end]


program = r'''
#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <string.h>
#include <arpa/inet.h>
typedef int BOOL, SOCKET, WSADATA, HRESULT;
typedef unsigned int DWORD;
#define TRUE 1
#define FALSE 0
#define INVALID_SOCKET (-1)
#define SOCKET_ERROR (-1)
#define NO_ERROR 0
#define MAKEWORD(a,b) ((a) | ((b) << 8))
#define SERVER_PORT 7948
#define CLIENT_PORT 7947
#define BUFFER_SIZE 64
#define REQUEST_CODE_GET_GAMEPAD 8
#define REQUEST_CODE_GET_GAMEPAD_STATE 9
#define REQUEST_CODE_RELEASE_GAMEPAD 10
#define MAPPER_TYPE_STANDARD 0
#define MAPPER_TYPE_XINPUT 1
#define DI_OK 0
#define DIERR_INPUTLOST (-1)
#define WARN(...) ((void)0)
#define FD_READ 1
#define FD_READ_BIT 0
#define WSAEWOULDBLOCK 10035
#define WSAEMSGSIZE 10040
typedef struct {long lNetworkEvents; int iErrorCode[10];} WSANETWORKEVENTS;
typedef struct {struct {void *read_event;} base;} IDirectInputDevice8W;
struct gamepad {struct {void *read_event;} base;};
static struct gamepad *impl_from_IDirectInputDevice8W(IDirectInputDevice8W *iface) {
    return (struct gamepad *)iface;
}
static SOCKET server_sock = INVALID_SOCKET;
static BOOL winsock_loaded;
static int connected_gamepad_id;
static char mapper_type = MAPPER_TYPE_XINPUT;
static int refs, next_socket, failure, malformed, event_set, presses, releases;
static int peer_id = 3, peer_flags = 0x0d, stale_state, last_error, receive_calls, backlog, continuous, read_fault, enum_fault, net_fault;
static struct {int open, port, registered, subscribed, pending, button, nonblocking, associated;} peers[256];
static int WSAStartup(int version, WSADATA *data) {
    if (failure == 1) return 1;
    refs++;
    return NO_ERROR;
}
static void WSACleanup(void) {assert(refs > 0); refs--;}
static int fixture_socket(int family, int type, int protocol) {
    if (failure == 2) return INVALID_SOCKET;
    assert(++next_socket < 256);
    peers[next_socket].open = 1;
    return next_socket;
}
static int closesocket(int sock) {
    assert(peers[sock].open);
    peers[sock].associated = 0;
    peers[sock].open = 0;
    return 0;
}
static int fixture_setsockopt(int sock, int level, int option, const char *value, int size) {
    assert(peers[sock].open);
    return failure == 3 ? SOCKET_ERROR : 0;
}
static int fixture_bind(int sock, const struct sockaddr *addr, int size) {
    int port = ntohs(((const struct sockaddr_in *)addr)->sin_port);
    if (failure == 4) return SOCKET_ERROR;
    for (int i = 1; i < next_socket; i++)
        if (port && peers[i].open && peers[i].port == port) return SOCKET_ERROR;
    peers[sock].port = port ? port : 40000 + sock;
    return 0;
}
static int fixture_sendto(int sock, const char *data, int size, int flags,
                          const struct sockaddr *addr, int addrsize) {
    assert(size == 64 && ntohs(((const struct sockaddr_in *)addr)->sin_port) == CLIENT_PORT);
    assert(peers[sock].open);
    if (data[0] == REQUEST_CODE_RELEASE_GAMEPAD) {
        peers[sock].subscribed = peers[sock].registered = 0;
        return size;
    }
    assert(data[0] == REQUEST_CODE_GET_GAMEPAD && data[1] == 0);
    if (failure == 5) return SOCKET_ERROR;
    peers[sock].registered = 1;
    if (data[2]) peers[sock].subscribed = 1;
    peers[sock].pending = 8;
    return size;
}
static int fixture_recvfrom(int sock, char *data, int size, int flags, void *addr, int addrsize) {
    int length = malformed == 2 ? -1 : malformed == 3 ? 55 : 3;
    assert(peers[sock].open && size == 64);
    receive_calls++;
    if (failure == 6) return SOCKET_ERROR;
    if (peers[sock].nonblocking) {
        if (read_fault) {last_error = read_fault; read_fault = 0; return SOCKET_ERROR;}
        if (!peers[sock].pending) {last_error = WSAEWOULDBLOCK; return SOCKET_ERROR;}
    }
    memset(data, 0, size);
    if (stale_state && peers[sock].pending == 8) {
        stale_state--;
        data[0] = 9;
        return size;
    }
    data[0] = peers[sock].pending;
    peers[sock].pending = 0;
    if (data[0] == 8) {
        memcpy(data + 1, &peer_id, 4);
        data[5] = peer_flags;
        memcpy(data + 6, &length, 4);
        memcpy(data + 10, "Pad", 3);
    } else if (data[0] == 9) {
        data[1] = 1;
        memcpy(data + 2, &peer_id, 4);
        data[6] = peers[sock].button;
    } else return SOCKET_ERROR;
    if (data[0] == 8 && backlog) {peers[sock].pending = 9;}
    if (data[0] == 9 && (continuous || backlog > 0)) {
        peers[sock].pending = 9;
        if (backlog) backlog--;
    }
    /* Winsock FD_READ is level-triggered and recvfrom re-enables recording. */
    if (peers[sock].associated && peers[sock].pending) event_set = 1;
    return malformed == 1 ? 2 : size;
}
static void ResetEvent(void *event) {
    for (int i = 1; i <= next_socket; i++) assert(!peers[i].associated);
    event_set = 0;
}
static int WSAGetLastError(void) {return last_error;}
static int WSAEventSelect(int sock, void *event, long mask) {
    assert(peers[sock].open);
    if (failure == 7 && mask) return SOCKET_ERROR;
    peers[sock].associated = event != NULL && mask == FD_READ;
    if (peers[sock].associated) {
        peers[sock].nonblocking = 1;
        event_set = peers[sock].pending != 0;
    }
    return 0;
}
static int WSAEnumNetworkEvents(int sock, void *event, WSANETWORKEVENTS *events) {
    assert(peers[sock].open && peers[sock].nonblocking && peers[sock].associated);
    if (enum_fault) return SOCKET_ERROR;
    memset(events, 0, sizeof(*events));
    events->lNetworkEvents = event_set ? FD_READ : 0;
    events->iErrorCode[0] = net_fault;
    event_set = 0;
    return 0;
}
static void CloseHandle(void *event) {
    for (int i = 1; i <= next_socket; i++) assert(!peers[i].associated);
    assert(server_sock == INVALID_SOCKET && !event_set && !refs);
}
static void gamepad_handle_input(IDirectInputDevice8W *iface, short lx, short ly,
                                  short rx, short ry, short buttons, char dpad) {
    if (buttons) presses++; else releases++;
}
#define socket fixture_socket
#define setsockopt fixture_setsockopt
#define bind fixture_bind
#define sendto fixture_sendto
#define recvfrom fixture_recvfrom
'''
for signature in ('static void close_server_socket(', 'static SOCKET open_gamepad_socket(',
                  'static BOOL create_server_socket(', 'static BOOL get_gamepad_request(',
                  'static void release_gamepad_request(', 'static BOOL query_gamepad(',
                  'static HRESULT gamepad_read(', 'static HRESULT gamepad_acquire(',
                  'static HRESULT gamepad_unacquire(', 'static void gamepad_release('):
    program += '\n' + function(signature) + '\n'

program += r'''
static void emit_button(int down) {
    for (int i = 1; i <= next_socket; i++) if (peers[i].subscribed) {
        assert(peers[i].open);
        peers[i].pending = 9;
        if (peers[i].associated) event_set = 1;
        peers[i].button = down;
    }
}
static void assert_clean(void) {
    assert(server_sock == INVALID_SOCKET && !winsock_loaded && refs == 0 && !event_set);
    for (int i = 1; i <= next_socket; i++)
        assert(!peers[i].open && !peers[i].registered && !peers[i].subscribed);
}
int main(void) {
    IDirectInputDevice8W device = {{(void *)1}};
    char name[64];
    int scenarios = 0, active;
    assert(query_gamepad(name) && !strcmp(name, "Pad"));
    assert(connected_gamepad_id == 3 && mapper_type == MAPPER_TYPE_STANDARD);
    assert_clean();
    scenarios++;

    assert(gamepad_acquire(&device) == DI_OK && !event_set && refs == 1);
    active = server_sock;
    assert(peers[active].subscribed);
    assert(create_server_socket() && server_sock == active && refs == 1);
    for (int i = 0; i < 4; i++) {
        peer_id = 999; peer_flags = 0x0e;
        assert(query_gamepad(name));
        assert(server_sock == active && peers[active].subscribed && refs == 1);
        assert(connected_gamepad_id == 3 && mapper_type == MAPPER_TYPE_STANDARD);
        peer_id = 3; peer_flags = 0x0d;
        emit_button(1); assert(gamepad_read(&device) == DI_OK);
        emit_button(0); assert(gamepad_read(&device) == DI_OK);
        assert(presses == i + 1 && releases == i + 1);
    }
    failure = 6;
    assert(!query_gamepad(name));
    assert(server_sock == active && refs == 1 && peers[active].subscribed);
    failure = 0;
    scenarios += 2;

    assert(gamepad_unacquire(&device) == DI_OK);
    assert_clean();
    assert(gamepad_acquire(&device) == DI_OK && server_sock != active);
    emit_button(1); gamepad_read(&device);
    emit_button(0); gamepad_read(&device);
    assert(presses == 5 && releases == 5);
    gamepad_unacquire(&device);
    assert_clean(); scenarios++;

    for (failure = 1; failure <= 7; failure++) {
        assert(gamepad_acquire(&device) == DIERR_INPUTLOST);
        assert_clean(); scenarios++;
    }
    failure = 0;
    for (malformed = 1; malformed <= 3; malformed++) {
        assert(gamepad_acquire(&device) == DIERR_INPUTLOST);
        assert_clean();
        assert(!query_gamepad(name)); assert_clean(); scenarios++;
    }
    malformed = 0;
    for (int i = 0; i < 2; i++) {
        peer_id = i ? 3 : 0;
        peer_flags = i ? 0x05 : 0x0d;
        assert(gamepad_acquire(&device) == DIERR_INPUTLOST);
        assert_clean(); scenarios++;
    }
    peer_id = 3; peer_flags = 0x0d;
    stale_state = 2;
    assert(gamepad_acquire(&device) == DI_OK);
    gamepad_unacquire(&device); assert_clean(); scenarios++;
    stale_state = 16;
    assert(gamepad_acquire(&device) == DIERR_INPUTLOST);
    assert_clean(); scenarios++;
    stale_state = 0;
    assert(gamepad_acquire(&device) == DI_OK);
    int calls = receive_calls;
    for (int i = 0; i < 100; i++) assert(gamepad_read(&device) == DI_OK && !event_set);
    assert(receive_calls - calls == 100); scenarios++;
    /* Datagram queued before event association must wake the worker. */
    gamepad_unacquire(&device); assert_clean();
    backlog = 50;
    assert(gamepad_acquire(&device) == DI_OK && event_set);
    calls = receive_calls;
    for (int i = 0; i < 51; i++) {
        assert(event_set);
        assert(gamepad_read(&device) == DI_OK);
        assert(receive_calls - calls == i + 1);
    }
    assert(!event_set); scenarios++;
    continuous = 1; emit_button(1);
    for (int i = 0; i < 200; i++) {
        calls = receive_calls;
        assert(gamepad_read(&device) == DI_OK && event_set);
        assert(receive_calls == calls + 1); /* shared worker regains control */
    }
    continuous = 0; gamepad_read(&device); assert(!event_set); scenarios++;
    for (int i = 0; i < 2; i++) {
        read_fault = i ? WSAEMSGSIZE : WSAEWOULDBLOCK;
        assert(gamepad_read(&device) == DI_OK);
    }
    read_fault = 10054; assert(gamepad_read(&device) == DIERR_INPUTLOST); scenarios++;
    enum_fault = 1; assert(gamepad_read(&device) == DIERR_INPUTLOST); enum_fault = 0;
    emit_button(1); net_fault = 10054;
    assert(gamepad_read(&device) == DIERR_INPUTLOST); net_fault = 0;
    gamepad_unacquire(&device); assert_clean(); scenarios++;
    for (int i = 0; i < 20; i++) {
        assert(gamepad_acquire(&device) == DI_OK && !event_set);
        emit_button(1); malformed = 1;
        calls = presses; assert(gamepad_read(&device) == DI_OK && presses == calls);
        malformed = 0; emit_button(0); gamepad_read(&device);
        gamepad_unacquire(&device); assert_clean();
    }
    scenarios++;
    gamepad_release(&device);
    printf("%d real DirectInput lifecycle scenarios passed; enumeration preserves press/release, reacquire works, failures clean up.\n", scenarios);
}
'''
c = output / 'input-lifecycle.c'
c.write_text(program)
exe = output / 'input-lifecycle'
subprocess.run(['gcc', '-std=c99', '-O1', '-g', '-fsanitize=address,undefined',
                '-fno-sanitize=alignment', str(c), '-o', str(exe)], check=True)
subprocess.run([str(exe)], check=True)
