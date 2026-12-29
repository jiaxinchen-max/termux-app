#ifndef _GNU_SOURCE
#define _GNU_SOURCE
#endif
#include "include/event_channel.h"
#include "include/xserver_io.h"
#include <fcntl.h>
#include <poll.h>
#include <unistd.h>

typedef struct Message {
    struct Message *next;
    size_t size, sent;
    LorieChannelWrite write;
    LorieChannelDestroy destroy;
    void *context;
    unsigned char bytes[];
} Message;

struct LorieEventChannel {
    int fd, wake[2];
    pthread_t thread;
    pthread_mutex_t lock;
    bool stopping, dead;
    size_t queued;
    Message *first, *last;
    LorieChannelEvent callback;
    void *context;
};

static bool receiveEvent(void *context, const lorieEvent *event, const void *payload) {
    LorieEventChannel *channel = context;
    if (event->type != EVENT_CLIPBOARD_SEND && event->type != EVENT_CLIPBOARD_REQUEST &&
        event->type != EVENT_WINDOW_FOCUS_CHANGED) return false;
    channel->callback(channel->context, event, payload);
    return true;
}

static void *channelWorker(void *context) {
    LorieEventChannel *channel = context;
    LorieEventReader reader = {0};
    for (;;) {
        pthread_mutex_lock(&channel->lock);
        bool stop = channel->stopping;
        bool pending = channel->first != NULL;
        pthread_mutex_unlock(&channel->lock);
        if (stop) break;
        struct pollfd fds[] = {{channel->fd, (channel->callback ? POLLIN : 0) | (pending ? POLLOUT : 0), 0},
                              {channel->wake[0], POLLIN, 0}};
        int result = poll(fds, 2, -1);
        if (result < 0 && errno == EINTR) continue;
        if (result < 0) break;
        if (fds[1].revents & POLLIN) {
            char bytes[64];
            while (read(channel->wake[0], bytes, sizeof(bytes)) > 0) {}
        }
        if (fds[0].revents & POLLIN)
            if (!lorieEventReaderPump(channel->fd, &reader, receiveEvent, channel)) break;
        if (fds[0].revents & (POLLERR | POLLHUP | POLLNVAL)) break;
        if (fds[0].revents & POLLOUT) {
            pthread_mutex_lock(&channel->lock);
            Message *message = channel->first;
            if (message) {
                ssize_t n = send(channel->fd, message->bytes + message->sent,
                                 message->size - message->sent, MSG_NOSIGNAL | MSG_DONTWAIT);
                if (n > 0) {
                    message->sent += (size_t)n;
                    if (message->sent == message->size) {
                        if (message->write) {
                            pthread_mutex_unlock(&channel->lock);
                            bool ok = message->write(channel->fd, message->context);
                            pthread_mutex_lock(&channel->lock);
                            if (!ok) { pthread_mutex_unlock(&channel->lock); break; }
                        }
                        if (message->destroy) message->destroy(message->context);
                        channel->first = message->next;
                        if (!channel->first) channel->last = NULL;
                        channel->queued -= message->size;
                        free(message);
                    }
                } else if (n == 0 || (errno != EAGAIN && errno != EWOULDBLOCK && errno != EINTR)) {
                    pthread_mutex_unlock(&channel->lock);
                    break;
                }
            }
            pthread_mutex_unlock(&channel->lock);
        }
    }
    lorieEventReaderReset(&reader);
    pthread_mutex_lock(&channel->lock);
    channel->dead = true;
    pthread_mutex_unlock(&channel->lock);
    shutdown(channel->fd, SHUT_RDWR);
    if (channel->callback) channel->callback(channel->context, NULL, NULL);
    return NULL;
}

LorieEventChannel *lorieChannelStart(int fd, LorieChannelEvent callback, void *context) {
    LorieEventChannel *channel = calloc(1, sizeof(*channel));
    if (!channel) { close(fd); return NULL; }
    channel->fd = fd;
    channel->callback = callback;
    channel->context = context;
    pthread_mutex_init(&channel->lock, NULL);
    if (pipe(channel->wake) != 0) goto error;
    for (int i = 0; i < 2; ++i) {
        if (fcntl(channel->wake[i], F_SETFD, FD_CLOEXEC) < 0 ||
            fcntl(channel->wake[i], F_SETFL, O_NONBLOCK) < 0) {
            close(channel->wake[0]); close(channel->wake[1]); goto error;
        }
    }
    if (pthread_create(&channel->thread, NULL, channelWorker, channel) == 0) return channel;
    close(channel->wake[0]); close(channel->wake[1]);
error:
    pthread_mutex_destroy(&channel->lock);
    close(fd); free(channel);
    return NULL;
}

static bool queueMessage(LorieEventChannel *channel, const lorieEvent *event,
                      const void *payload, size_t size, LorieChannelWrite writer,
                      LorieChannelDestroy destroy, void *context) {
    size_t expected = event->type == EVENT_CLIPBOARD_SEND ? event->clipboardSend.count :
        event->type == EVENT_SCREEN_SIZE ? event->screenSize.name_size : 0;
    if (!channel || size != expected || size > (event->type == EVENT_SCREEN_SIZE ?
            LORIE_SCREEN_NAME_LIMIT : LORIE_CLIPBOARD_LIMIT) || (size && !payload)) return false;
    Message *message = calloc(1, sizeof(*message) + sizeof(*event) + size);
    if (!message) return false;
    message->write = writer; message->destroy = destroy; message->context = context;
    message->size = sizeof(*event) + size;
    memcpy(message->bytes, event, sizeof(*event));
    if (size) memcpy(message->bytes + sizeof(*event), payload, size);
    pthread_mutex_lock(&channel->lock);
    if (channel->dead || channel->stopping ||
        channel->queued + message->size > 32u * 1024u * 1024u) {
        pthread_mutex_unlock(&channel->lock); free(message); return false;
    }
    if (channel->last) channel->last->next = message;
    else channel->first = message;
    channel->last = message;
    channel->queued += message->size;
    pthread_mutex_unlock(&channel->lock);
    char wake = 1;
    (void)write(channel->wake[1], &wake, 1);
    return true;
}

bool lorieChannelSend(LorieEventChannel *channel, const lorieEvent *event, const void *payload, size_t size) {
    return queueMessage(channel, event, payload, size, NULL, NULL, NULL);
}
bool lorieChannelSendJob(LorieEventChannel *channel, const lorieEvent *event,
                         LorieChannelWrite writer, LorieChannelDestroy destroy, void *context) {
    bool ok = queueMessage(channel, event, NULL, 0, writer, destroy, context);
    if (!ok && destroy) destroy(context);
    return ok;
}

void lorieChannelStop(LorieEventChannel *channel) {
    if (!channel) return;
    pthread_mutex_lock(&channel->lock);
    channel->stopping = true;
    pthread_mutex_unlock(&channel->lock);
    shutdown(channel->fd, SHUT_RDWR);
    char wake = 1;
    (void)write(channel->wake[1], &wake, 1);
    pthread_join(channel->thread, NULL);
    while (channel->first) { Message *m = channel->first; channel->first = m->next; if (m->destroy) m->destroy(m->context); free(m); }
    close(channel->fd); close(channel->wake[0]); close(channel->wake[1]);
    pthread_mutex_destroy(&channel->lock);
    free(channel);
}
