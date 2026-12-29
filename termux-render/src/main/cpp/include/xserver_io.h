#pragma once

#include "xserver_protocol.h"
#include <errno.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <poll.h>
#include <time.h>

typedef struct {
    lorieEvent event;
    size_t headerUsed, payloadUsed, payloadSize;
    unsigned char *payload;
} LorieEventReader;

typedef bool (*LorieEventCallback)(void *, const lorieEvent *, const void *);

static inline void lorieEventReaderReset(LorieEventReader *reader) {
    free(reader->payload);
    memset(reader, 0, sizeof(*reader));
}

/* Read exactly the current header/payload. Ancillary FD markers belonging to
 * the next operation must remain on the socket for that operation's recvmsg. */
static inline bool lorieEventReaderPump(int fd, LorieEventReader *reader,
                                       LorieEventCallback callback, void *context) {
    size_t readBytes = 0;
    unsigned events = 0;
    for (;;) {
        if (readBytes >= 256u * 1024u || events >= 64) return true;
        bool header = reader->headerUsed < sizeof(reader->event);
        void *target = header ? (char *)&reader->event + reader->headerUsed
                              : (char *)reader->payload + reader->payloadUsed;
        size_t remaining = header ? sizeof(reader->event) - reader->headerUsed
                                  : reader->payloadSize - reader->payloadUsed;
        if (remaining > 256u * 1024u - readBytes) remaining = 256u * 1024u - readBytes;
        ssize_t count = recv(fd, target, remaining, MSG_DONTWAIT);
        if (count < 0 && errno == EINTR) continue;
        if (count < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) return true;
        if (count <= 0) return false;
        readBytes += (size_t)count;
        if (header) {
            reader->headerUsed += (size_t)count;
            if (reader->headerUsed != sizeof(reader->event)) continue;
            uint32_t size = reader->event.type == EVENT_CLIPBOARD_SEND
                ? reader->event.clipboardSend.count : reader->event.type == EVENT_SCREEN_SIZE
                ? reader->event.screenSize.name_size : 0;
            if (size > (reader->event.type == EVENT_SCREEN_SIZE
                         ? LORIE_SCREEN_NAME_LIMIT : LORIE_CLIPBOARD_LIMIT)) {
                errno = EMSGSIZE;
                return false;
            }
            reader->payloadSize = size;
            if (size) {
                reader->payload = calloc(1, (size_t)size + 1);
                if (!reader->payload) return false;
                continue;
            }
        } else {
            reader->payloadUsed += (size_t)count;
            if (reader->payloadUsed != reader->payloadSize) continue;
        }
        ++events;
        bool ok = callback(context, &reader->event, reader->payload);
        lorieEventReaderReset(reader);
        if (!ok) { errno = EPROTO; return false; }
    }
}

static inline int64_t lorieMonotonicMs(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

/* Bounded, exact stream I/O for worker threads, handshakes and RPC. */
static inline bool lorieSocketTransfer(int fd, void *bytes, size_t size,
                                      bool writing, int timeoutMs) {
    int64_t deadline = lorieMonotonicMs() + timeoutMs;
    size_t offset = 0;
    while (offset < size) {
        if (lorieMonotonicMs() >= deadline) { errno = ETIMEDOUT; return false; }
        ssize_t n = writing ? send(fd, (char *)bytes + offset, size - offset,
                                   MSG_NOSIGNAL | MSG_DONTWAIT)
                            : recv(fd, (char *)bytes + offset, size - offset, MSG_DONTWAIT);
        if (n > 0) { offset += (size_t)n; continue; }
        if (n == 0) { errno = ECONNRESET; return false; }
        if (errno == EINTR) continue;
        if (errno != EAGAIN && errno != EWOULDBLOCK) return false;
        int64_t wait = deadline - lorieMonotonicMs();
        if (wait <= 0) { errno = ETIMEDOUT; return false; }
        struct pollfd pollFd = { fd, writing ? POLLOUT : POLLIN, 0 };
        int r = poll(&pollFd, 1, (int)wait);
        if (r < 0 && errno == EINTR) continue;
        if (r <= 0) { if (!r) errno = ETIMEDOUT; return false; }
    }
    return true;
}

typedef struct { LorieProtocolHello hello; size_t used; } LorieHelloReader;
/* 1 = validated, 0 = incomplete, -1 = closed or mismatched. Never blocks. */
static inline int lorieReadHello(int fd, LorieHelloReader *reader) {
    while (reader->used < sizeof(reader->hello)) {
        ssize_t n = recv(fd, (char *)&reader->hello + reader->used,
                         sizeof(reader->hello) - reader->used, MSG_DONTWAIT);
        if (n < 0 && errno == EINTR) continue;
        if (n < 0 && (errno == EAGAIN || errno == EWOULDBLOCK)) return 0;
        if (n <= 0) return -1;
        reader->used += (size_t)n;
    }
    if (!lorieProtocolCompatible(&reader->hello)) { errno = EPROTO; return -1; }
    return 1;
}
