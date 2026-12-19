#!/usr/bin/env python3
"""Apply after apply-api-flags.py to both pinned Wine controller sources.

Fail closed on source drift; do not patch an arbitrary Wine build.
"""
from pathlib import Path
import sys

path = Path(sys.argv[1]) / 'dlls/dinput/gamepad.c'
text = path.read_text()


def replace_once(old, new):
    global text
    if text.count(old) != 1:
        raise SystemExit(f'Expected one lifecycle patch anchor: {old[:100]!r}')
    text = text.replace(old, new)


def replace_function(signature, replacement):
    start = text.index(signature)
    opening = text.index('{', start)
    end, depth = opening + 1, 1
    while depth:
        depth += (text[end] == '{') - (text[end] == '}')
        end += 1
    replace_once(text[start:end], replacement.strip())


# Verify the preceding API patch and original lifecycle before making any writes.
for anchor in ('if (gamepad_id == 0 || !(buffer[5] & 0x08))',
               'mapper_type = (buffer[5] & 0x02) ? MAPPER_TYPE_XINPUT : MAPPER_TYPE_STANDARD;',
               '    get_gamepad_request( TRUE, NULL );',
               '    WaitForSingleObject( impl->base.read_event, INFINITE );'):
    if text.count(anchor) != 1:
        raise SystemExit(f'Unexpected source before lifecycle patch: {anchor}')

replace_function('static BOOL create_server_socket(', r'''
/* Each socket owns one Winsock reference, including temporary enumeration queries. */
static SOCKET open_gamepad_socket( unsigned short port )
{
    WSADATA wsa_data;
    struct sockaddr_in addr = {0};
    const DWORD timeout = 2000;
    SOCKET sock;

    if (WSAStartup( MAKEWORD(2,2), &wsa_data ) != NO_ERROR) return INVALID_SOCKET;
    sock = socket( AF_INET, SOCK_DGRAM, IPPROTO_UDP );
    if (sock == INVALID_SOCKET) goto failed;
    addr.sin_family = AF_INET;
    addr.sin_addr.s_addr = inet_addr( "127.0.0.1" );
    addr.sin_port = htons( port );
    if (setsockopt( sock, SOL_SOCKET, SO_RCVTIMEO, (const char *)&timeout, sizeof(timeout) ) == SOCKET_ERROR ||
        bind( sock, (struct sockaddr *)&addr, sizeof(addr) ) == SOCKET_ERROR)
    {
        closesocket( sock );
        goto failed;
    }
    return sock;

failed:
    WSACleanup();
    return INVALID_SOCKET;
}

static BOOL create_server_socket( void )
{
    if (server_sock != INVALID_SOCKET) return TRUE;
    server_sock = open_gamepad_socket( SERVER_PORT );
    winsock_loaded = server_sock != INVALID_SOCKET;
    return winsock_loaded;
}
''')

replace_function('static BOOL get_gamepad_request(', r'''
static BOOL get_gamepad_request( SOCKET sock, BOOL notify, char *gamepad_name,
                                 int *device_id, char *mapping )
{
    int res, gamepad_id, name_len, attempts;
    char buffer[BUFFER_SIZE] = {0};
    struct sockaddr_in client_addr = {0};

    *device_id = 0;
    client_addr.sin_family = AF_INET;
    client_addr.sin_addr.s_addr = inet_addr( "127.0.0.1" );
    client_addr.sin_port = htons( CLIENT_PORT );
    buffer[0] = REQUEST_CODE_GET_GAMEPAD;
    buffer[2] = notify ? 1 : 0;
    res = sendto( sock, buffer, BUFFER_SIZE, 0, (struct sockaddr *)&client_addr, sizeof(client_addr) );
    if (res != BUFFER_SIZE) return FALSE;

    /* A previous notification may already be queued; bound the handshake retries. */
    for (attempts = 0; attempts < 16; attempts++)
    {
        res = recvfrom( sock, buffer, BUFFER_SIZE, 0, NULL, 0 );
        if (res != BUFFER_SIZE) return FALSE;
        if (buffer[0] == REQUEST_CODE_GET_GAMEPAD) break;
        if (buffer[0] != REQUEST_CODE_GET_GAMEPAD_STATE) return FALSE;
    }
    if (attempts == 16) return FALSE;
    memcpy( &gamepad_id, buffer + 1, sizeof(gamepad_id) );
    if (gamepad_id == 0 || !(buffer[5] & 0x08)) return FALSE;
    memcpy( &name_len, buffer + 6, sizeof(name_len) );
    if (name_len < 0 || name_len > BUFFER_SIZE - 10) return FALSE;
    if (gamepad_name)
    {
        memcpy( gamepad_name, buffer + 10, name_len );
        gamepad_name[name_len] = 0;
    }
    *device_id = gamepad_id;
    *mapping = (buffer[5] & 0x02) ? MAPPER_TYPE_XINPUT : MAPPER_TYPE_STANDARD;
    return TRUE;
}
''')

replace_function('static void release_gamepad_request(', r'''
static void release_gamepad_request( SOCKET sock )
{
    char buffer[BUFFER_SIZE] = {0};
    struct sockaddr_in client_addr = {0};

    if (sock == INVALID_SOCKET) return;
    client_addr.sin_family = AF_INET;
    client_addr.sin_addr.s_addr = inet_addr( "127.0.0.1" );
    client_addr.sin_port = htons( CLIENT_PORT );
    buffer[0] = REQUEST_CODE_RELEASE_GAMEPAD;
    sendto( sock, buffer, BUFFER_SIZE, 0, (struct sockaddr *)&client_addr, sizeof(client_addr) );
}

static BOOL query_gamepad( char *gamepad_name )
{
    int device_id;
    char mapping;
    BOOL result;
    SOCKET sock = open_gamepad_socket( 0 );

    if (sock == INVALID_SOCKET) return FALSE;
    result = get_gamepad_request( sock, FALSE, gamepad_name, &device_id, &mapping );
    release_gamepad_request( sock );
    closesocket( sock );
    WSACleanup();
    /* Enumeration must not overwrite the acquired device's identity or mapping. */
    if (result && server_sock == INVALID_SOCKET)
    {
        connected_gamepad_id = device_id;
        mapper_type = mapping;
    }
    return result;
}
''')
replace_once('if (!create_server_socket() || !get_gamepad_request( FALSE, gamepad_name )) return DIERR_INPUTLOST;',
             'if (!query_gamepad( gamepad_name )) return DIERR_INPUTLOST;')

replace_function('static HRESULT gamepad_acquire(', r'''
static HRESULT gamepad_acquire( IDirectInputDevice8W *iface )
{
    struct gamepad *impl = impl_from_IDirectInputDevice8W( iface );

    if (!create_server_socket() ||
        !get_gamepad_request( server_sock, TRUE, NULL, &connected_gamepad_id, &mapper_type ) ||
        WSAEventSelect( server_sock, impl->base.read_event, FD_READ ) == SOCKET_ERROR)
    {
        release_gamepad_request( server_sock );
        close_server_socket();
        ResetEvent( impl->base.read_event );
        connected_gamepad_id = 0;
        WARN( "Unable to subscribe to the virtual gamepad.\n" );
        return DIERR_INPUTLOST;
    }
    /* WSAEventSelect makes the socket nonblocking and signals queued input too. */
    return DI_OK;
}
''')
replace_function('static HRESULT gamepad_unacquire(', r'''
static HRESULT gamepad_unacquire( IDirectInputDevice8W *iface )
{
    struct gamepad *impl = impl_from_IDirectInputDevice8W( iface );

    /* Detach before closing the socket; only then reset/ultimately close the event. */
    if (server_sock != INVALID_SOCKET) WSAEventSelect( server_sock, NULL, 0 );
    release_gamepad_request( server_sock );
    close_server_socket();
    ResetEvent( impl->base.read_event );
    connected_gamepad_id = 0;
    return DI_OK;
}
''')
replace_function('static HRESULT gamepad_read(', r'''
static HRESULT gamepad_read( IDirectInputDevice8W *iface )
{
    struct gamepad *impl = impl_from_IDirectInputDevice8W( iface );
    WSANETWORKEVENTS events;
    int res, error, gamepad_id;
    char buffer[BUFFER_SIZE], dpad;
    short buttons, thumb_lx, thumb_ly, thumb_rx, thumb_ry;

    if (server_sock == INVALID_SOCKET) return DI_OK;
    /* Atomically acknowledge readiness. Never ResetEvent after recvfrom: that
     * would erase notification of a packet arriving concurrently with the read. */
    if (WSAEnumNetworkEvents( server_sock, impl->base.read_event, &events ) == SOCKET_ERROR ||
        ((events.lNetworkEvents & FD_READ) && events.iErrorCode[FD_READ_BIT]))
        return DIERR_INPUTLOST;

    /* One datagram per callback keeps the shared mouse/keyboard worker fair.
     * recvfrom re-enables FD_READ, including when more packets are already queued. */
    res = recvfrom( server_sock, buffer, BUFFER_SIZE, 0, NULL, 0 );
    if (res == SOCKET_ERROR)
    {
        error = WSAGetLastError();
        if (error == WSAEWOULDBLOCK || error == WSAEMSGSIZE) return DI_OK;
        return DIERR_INPUTLOST;
    }
    if (res != BUFFER_SIZE || buffer[0] != REQUEST_CODE_GET_GAMEPAD_STATE || buffer[1] != 1)
        return DI_OK;

    memcpy( &gamepad_id, buffer + 2, sizeof(gamepad_id) );
    if (gamepad_id != connected_gamepad_id) return DI_OK;
    memcpy( &buttons, buffer + 6, sizeof(buttons) );
    dpad = buffer[8];
    memcpy( &thumb_lx, buffer + 9, sizeof(thumb_lx) );
    memcpy( &thumb_ly, buffer + 11, sizeof(thumb_ly) );
    memcpy( &thumb_rx, buffer + 13, sizeof(thumb_rx) );
    memcpy( &thumb_ry, buffer + 15, sizeof(thumb_ry) );
    gamepad_handle_input( iface, thumb_lx, thumb_ly, thumb_rx, thumb_ry, buttons, dpad );
    return DI_OK;
}
''')

path.write_text(text)
