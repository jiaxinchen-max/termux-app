#pragma once
#include "xserver_protocol.h"

typedef struct LorieEventChannel LorieEventChannel;
/* A NULL event reports channel closure, including Stop; context lives until joined. */
typedef void (*LorieChannelEvent)(void *, const lorieEvent *, const void *);
/* Takes ownership of fd, including on failure. Stop joins the worker. */
LorieEventChannel *lorieChannelStart(int fd, LorieChannelEvent event, void *context);
bool lorieChannelSend(LorieEventChannel *channel, const lorieEvent *event,
                      const void *payload, size_t size);
void lorieChannelStop(LorieEventChannel *channel);

typedef bool (*LorieChannelWrite)(int fd, void *context);
typedef void (*LorieChannelDestroy)(void *context);
/* Serializes a handle operation after its event header, on the worker. The
 * destructor runs exactly once, including when enqueue/connection fails. */
bool lorieChannelSendJob(LorieEventChannel *, const lorieEvent *,
    LorieChannelWrite, LorieChannelDestroy, void *context);
