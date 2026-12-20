#ifndef WINE_BRIDGE_TEXT_PROTOCOL_H
#define WINE_BRIDGE_TEXT_PROTOCOL_H
#include <stddef.h>
#include <stdint.h>

/* Versioned extension; the existing controller commands and 64-byte framing are unchanged. */
enum { WB_TEXT_HELLO=32, WB_TEXT_BEGIN=33, WB_TEXT_DATA=34,
       WB_TEXT_COMMIT=35, WB_TEXT_ACK=36, WB_TEXT_CANCEL=37 };
enum { WB_TEXT_OK=1, WB_TEXT_REJECTED=2, WB_TEXT_UNKNOWN=3 };
#define WB_TEXT_VERSION 1
#define WB_TEXT_MAX 512
#define WB_TEXT_CHUNK 12

struct wb_text_key { uint64_t client; uint32_t request; };
struct wb_text_result { struct wb_text_key key; uint8_t status; };
struct wb_text_state {
    uint64_t epoch, started, window;
    uint32_t pid;
    struct wb_text_key key;
    uint16_t total, text[WB_TEXT_MAX];
    uint8_t received[WB_TEXT_MAX];
    struct wb_text_result history[16];
    unsigned history_next;
    struct wb_text_key clients[32];
    unsigned client_count;
    int active;
};
/* query returns a foreground window within the current Job or desktop-service scope. */
typedef int (*wb_text_query)(void *, uint64_t *, uint32_t *);
typedef int (*wb_text_inject)(void *, uint64_t, uint32_t, const uint16_t *, uint16_t);
/* 1 = response, 0 = recognized without response, -1 = not a text message. */
int wb_text_handle(struct wb_text_state *, const uint8_t *, size_t, uint64_t,
                   wb_text_query, wb_text_inject, void *, uint8_t response[64]);
void wb_text_expire(struct wb_text_state *, uint64_t now);
#endif
