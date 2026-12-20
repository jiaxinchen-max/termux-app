#include "../text_protocol.h"
#include <assert.h>
#include <stdio.h>
#include <string.h>

static struct wb_text_state state;
static uint8_t p[64],out[64];
static int foreground=1,calls;
static uint16_t actual[WB_TEXT_MAX],actual_count;
static void u16(unsigned at,unsigned v){p[at]=(uint8_t)v;p[at+1]=(uint8_t)(v>>8);}
static void u32(unsigned at,uint32_t v){u16(at,v);u16(at+2,v>>16);}
static void u64(unsigned at,uint64_t v){u32(at,(uint32_t)v);u32(at+4,(uint32_t)(v>>32));}
static int query(void *c,uint64_t *w,uint32_t *pid){(void)c;*w=45;*pid=67;return foreground;}
static int inject(void *c,uint64_t w,uint32_t pid,const uint16_t *text,uint16_t n){
    (void)c;assert(w==45 && pid==67);calls++;memcpy(actual,text,n*2);actual_count=n;return WB_TEXT_OK;
}
static void message(int code,unsigned id){
    memset(p,0,64);p[0]=(uint8_t)code;p[1]=1;u64(4,123);u64(12,456);u32(20,id);
    u16(24,3);u64(28,45);u32(36,67);
}
static int handle(uint64_t now){return wb_text_handle(&state,p,64,now,query,inject,NULL,out);}
static void begin(unsigned id){message(WB_TEXT_BEGIN,id);assert(handle(100)==0);}
static void data(unsigned id){message(WB_TEXT_DATA,id);p[3]=3;u16(40,0x4f60);u16(42,0xd83d);u16(44,0xde42);assert(handle(110)==0);}
static void commit(unsigned id,int status){message(WB_TEXT_COMMIT,id);assert(handle(120)==1);assert(out[2]==status);}

int main(void){
    state.epoch=123;
    message(WB_TEXT_HELLO,1);assert(handle(1)==1 && out[0]==WB_TEXT_HELLO && out[2]==WB_TEXT_OK);
    begin(1);data(1);data(1); /* duplicate fragments */
    message(WB_TEXT_BEGIN,1);assert(handle(115)==0); /* cannot erase partial input */
    commit(1,WB_TEXT_OK);commit(1,WB_TEXT_OK);
    assert(calls==1 && actual_count==3 && actual[0]==0x4f60 && actual[2]==0xde42);
    begin(2);commit(2,WB_TEXT_REJECTED);assert(calls==1); /* missing fragments */
    begin(3);data(3);foreground=0;commit(3,WB_TEXT_REJECTED);foreground=1;
    begin(4);message(WB_TEXT_DATA,4);p[3]=13;assert(handle(110)==1 && out[2]==WB_TEXT_REJECTED);
    begin(5);message(WB_TEXT_DATA,5);p[3]=3;u16(40,0xdc00);u16(42,'a');u16(44,'b');assert(handle(110)==0);
    commit(5,WB_TEXT_REJECTED);assert(calls==1);
    begin(6);data(6);wb_text_expire(&state,2201);assert(!state.active && state.text[0]==0);
    commit(6,WB_TEXT_REJECTED);
    begin(7);data(7);message(WB_TEXT_CANCEL,7);assert(handle(115)==1 && out[2]==WB_TEXT_REJECTED);commit(7,WB_TEXT_REJECTED);
    message(WB_TEXT_BEGIN,8);u64(4,999);assert(handle(100)==1 && out[2]==WB_TEXT_REJECTED);
    message(WB_TEXT_BEGIN,9);u64(28,46);assert(handle(100)==1 && out[2]==WB_TEXT_REJECTED);
    begin(10);data(10);message(WB_TEXT_DATA,10);p[3]=1;u16(40,'x');assert(handle(111)==1 && out[2]==WB_TEXT_REJECTED);
    commit(10,WB_TEXT_REJECTED);assert(calls==1);
    for(unsigned id=11;id<40;id++){begin(id);data(id);commit(id,WB_TEXT_OK);}
    int prior=calls;message(WB_TEXT_BEGIN,1);assert(handle(100)==1 && out[2]==WB_TEXT_UNKNOWN);
    commit(1,WB_TEXT_REJECTED);assert(calls==prior); /* old ID cannot be replayed after cache eviction */
    message(WB_TEXT_BEGIN,41);assert(wb_text_handle(&state,p,63,1,query,inject,NULL,out)==0);
    p[1]=2;assert(handle(1)==0);p[1]=1;p[0]=11;assert(handle(1)==-1);
    puts("Wine text protocol: Unicode, bounds, duplicates, expiry, cancellation, identity and focus passed");
    return 0;
}
