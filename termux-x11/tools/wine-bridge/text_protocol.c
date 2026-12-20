#include "text_protocol.h"
#include <string.h>

static uint16_t get16(const uint8_t *p) { return p[0] | ((uint16_t)p[1]<<8); }
static uint32_t get32(const uint8_t *p) { return get16(p) | ((uint32_t)get16(p+2)<<16); }
static uint64_t get64(const uint8_t *p) { return get32(p) | ((uint64_t)get32(p+4)<<32); }
static void put16(uint8_t *p,uint16_t v) { p[0]=(uint8_t)v; p[1]=(uint8_t)(v>>8); }
static void put32(uint8_t *p,uint32_t v) { put16(p,(uint16_t)v); put16(p+2,(uint16_t)(v>>16)); }
static void put64(uint8_t *p,uint64_t v) { put32(p,(uint32_t)v); put32(p+4,(uint32_t)(v>>32)); }
static int same(struct wb_text_key a,struct wb_text_key b) {
    return a.client==b.client && a.request==b.request;
}
static void remember(struct wb_text_state *s,struct wb_text_key key,int status) {
    s->history[s->history_next++%16]=(struct wb_text_result){key,(uint8_t)status};
}
static void finish(struct wb_text_state *s,int status) {
    remember(s,s->key,status); s->active=0;
    memset(s->text,0,sizeof(s->text)); memset(s->received,0,sizeof(s->received));
}
void wb_text_expire(struct wb_text_state *s,uint64_t now) {
    if(s->active && now-s->started>2000)finish(s,WB_TEXT_REJECTED);
}
static int fresh(struct wb_text_state *s,struct wb_text_key key) {
    for(unsigned i=0;i<s->client_count;++i)if(s->clients[i].client==key.client) {
        if(key.request<=s->clients[i].request)return 0;
        s->clients[i].request=key.request;return 1;
    }
    if(s->client_count==32)return 0; /* fail closed instead of forgetting replay state */
    s->clients[s->client_count++]=key;return 1;
}
static int reply(struct wb_text_state *s,struct wb_text_key key,int command,int status,
                 uint64_t window,uint32_t pid,uint8_t *out) {
    memset(out,0,64); out[0]=(uint8_t)command; out[1]=WB_TEXT_VERSION; out[2]=(uint8_t)status;
    put64(out+4,s->epoch); put64(out+12,key.client); put32(out+20,key.request);
    put16(out+24,WB_TEXT_MAX); put64(out+28,window); put32(out+36,pid);
    return 1;
}
static int valid_utf16(const uint16_t *text,uint16_t count) {
    for (unsigned i=0;i<count;++i) {
        uint16_t c=text[i];
        if (!c) return 0;
        if (c>=0xd800 && c<=0xdbff) {
            if (++i>=count || text[i]<0xdc00 || text[i]>0xdfff) return 0;
        } else if (c>=0xdc00 && c<=0xdfff) return 0;
    }
    return 1;
}

int wb_text_handle(struct wb_text_state *s,const uint8_t *p,size_t length,uint64_t now,
                   wb_text_query query,wb_text_inject inject,void *context,uint8_t out[64]) {
    if (!length || p[0]<WB_TEXT_HELLO || p[0]>WB_TEXT_CANCEL) return -1;
    if (length!=64 || p[1]!=WB_TEXT_VERSION || p[2]!=0 || !s->epoch) return 0;
    struct wb_text_key key={get64(p+12),get32(p+20)};
    if (!key.client || !key.request) return 0;
    wb_text_expire(s,now);
    uint64_t window=0; uint32_t pid=0;
    if (p[0]==WB_TEXT_HELLO) {
        int ready=query(context,&window,&pid);
        return reply(s,key,WB_TEXT_HELLO,ready?WB_TEXT_OK:WB_TEXT_REJECTED,window,pid,out);
    }
    if (get64(p+4)!=s->epoch) return reply(s,key,WB_TEXT_ACK,WB_TEXT_REJECTED,0,0,out);
    for (unsigned i=0;i<16;++i)
        if (same(s->history[i].key,key))
            return reply(s,key,WB_TEXT_ACK,s->history[i].status,0,0,out);
    if (p[0]==WB_TEXT_BEGIN) {
        uint16_t total=get16(p+24);
        if (s->active && same(s->key,key)) return 0; /* duplicate BEGIN cannot erase fragments */
        if (!fresh(s,key)) return reply(s,key,WB_TEXT_ACK,WB_TEXT_UNKNOWN,0,0,out);
        if (s->active || !total || total>WB_TEXT_MAX || !query(context,&window,&pid)
            || window!=get64(p+28) || pid!=get32(p+36)) {
            remember(s,key,WB_TEXT_REJECTED);
            return reply(s,key,WB_TEXT_ACK,WB_TEXT_REJECTED,0,0,out);
        }
        s->active=1; s->key=key; s->total=total; s->started=now; s->window=window; s->pid=pid;
        memset(s->text,0,sizeof(s->text)); memset(s->received,0,sizeof(s->received));
        return 0;
    }
    if (!s->active || !same(s->key,key))
        return reply(s,key,WB_TEXT_ACK,WB_TEXT_REJECTED,0,0,out);
    int status=WB_TEXT_REJECTED;
    if (p[0]==WB_TEXT_DATA) {
        unsigned offset=get16(p+26), count=p[3];
        if (count && count<=WB_TEXT_CHUNK && offset+count<=s->total && get16(p+24)==s->total) {
            for (unsigned i=0;i<count;++i) {
                uint16_t c=get16(p+40+i*2);
                if (s->received[offset+i] && s->text[offset+i]!=c) goto rejected;
                s->text[offset+i]=c; s->received[offset+i]=1;
            }
            return 0;
        }
    } else if (p[0]==WB_TEXT_COMMIT) {
        for (unsigned i=0;i<s->total;++i) if (!s->received[i]) goto rejected;
        if (valid_utf16(s->text,s->total) && query(context,&window,&pid)
            && window==s->window && pid==s->pid)
            status=inject(context,s->window,s->pid,s->text,s->total);
        if (status!=WB_TEXT_OK && status!=WB_TEXT_UNKNOWN) status=WB_TEXT_REJECTED;
    }
rejected:
    finish(s,status);
    return reply(s,key,WB_TEXT_ACK,status,0,0,out);
}
