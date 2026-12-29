#define _GNU_SOURCE
#include "../../../termux-x11/src/main/cpp/lorie/external_window_provider.h"
#include "../../../termux-x11/src/main/cpp/lorie/vulkan_broker.h"
#include "../../../termux-render/src/main/cpp/include/xserver_io.h"
#include <assert.h>
#include <stdatomic.h>
#include <stdio.h>
#include <unistd.h>
#include <stdarg.h>
#include <fcntl.h>
struct AHardwareBuffer { AHardwareBuffer_Desc desc; int fd; };
static const LorieWindowProvider *provider;
static bool running;
static atomic_int handles;
int __android_log_print(int priority,const char *tag,const char *format,...) {
    (void)priority;(void)tag;(void)format;return 0;
}
bool vulkanBrokerSetWindowProvider(const LorieWindowProvider *p) { assert(!running);provider=p;return true; }
bool vortekBackendIsReady(void) { return true; }
bool vulkanBrokerStart(const char *path) { assert(path && provider);running=true;return true; }
void vulkanBrokerStop(void) { running=false; }
int AHardwareBuffer_recvHandleFromUnixSocket(int fd,AHardwareBuffer **buffer) {
    char byte,control[CMSG_SPACE(sizeof(int))];struct iovec iov={&byte,1};
    struct msghdr msg={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    if(recvmsg(fd,&msg,0)!=1)return -1;
    struct cmsghdr *c=CMSG_FIRSTHDR(&msg);assert(c && c->cmsg_type==SCM_RIGHTS);
    AHardwareBuffer *ahb=calloc(1,sizeof(*ahb));assert(ahb);
    memcpy(&ahb->fd,CMSG_DATA(c),sizeof(int));
    ahb->desc=(AHardwareBuffer_Desc){.width=320,.height=200,.format=1};
    *buffer=ahb;atomic_fetch_add(&handles,1);return 0;
}
void AHardwareBuffer_describe(const AHardwareBuffer *buffer,AHardwareBuffer_Desc *desc) { *desc=buffer->desc; }
void AHardwareBuffer_release(AHardwareBuffer *buffer) { close(buffer->fd);free(buffer);atomic_fetch_sub(&handles,1); }
static void sendHandle(int fd) {
    char byte=1,control[CMSG_SPACE(sizeof(int))]={0};struct iovec iov={&byte,1};
    struct msghdr msg={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    struct cmsghdr *c=CMSG_FIRSTHDR(&msg);c->cmsg_level=SOL_SOCKET;c->cmsg_type=SCM_RIGHTS;c->cmsg_len=CMSG_LEN(sizeof(int));
    int input=open("/dev/null",O_RDONLY);assert(input>=0);memcpy(CMSG_DATA(c),&input,sizeof(input));
    assert(sendmsg(fd,&msg,MSG_NOSIGNAL)==1);close(input);
}
typedef struct { int fd; bool mismatch; int presentError; unsigned present,release; } Server;
static void *serve(void *context) {
    Server *s=context;
    LorieWindowPacket p;
    uint64_t last=0;
    while(recv(s->fd,&p,sizeof(p),0)==sizeof(p)) {
        assert(lorieWindowPacketValid(&p));assert(p.requestId>last);last=p.requestId;
        p.status=0;
        if(p.operation==LORIE_WINDOW_SIZE) {p.width=320;p.height=200;if(s->mismatch)p.session++;}
        if(p.operation==LORIE_WINDOW_CREATE) {p.width=320;p.height=200;p.bufferId=17;}
        if(p.operation==LORIE_WINDOW_PRESENT) {assert(p.bufferId==17);s->present++;p.status=s->presentError;}
        if(p.operation==LORIE_WINDOW_RELEASE) {assert(p.bufferId==17);s->release++;}
        if(send(s->fd,&p,sizeof(p),MSG_NOSIGNAL)!=sizeof(p))break;
        if(p.operation==LORIE_WINDOW_CREATE)sendHandle(s->fd);
    }
    close(s->fd);return NULL;
}
static void exercise(bool mismatch, int presentError) {
    int rpc[2],control[2];assert(!socketpair(AF_UNIX,SOCK_SEQPACKET,0,rpc));
    assert(!socketpair(AF_UNIX,SOCK_STREAM,0,control));
    Server server={.fd=rpc[1],.mismatch=mismatch,.presentError=presentError};pthread_t thread;
    assert(!pthread_create(&thread,NULL,serve,&server));
    assert(lorieExternalWindowsStart(rpc[0],2,control[0]));assert(provider && running);
    uint32_t width=0,height=0;
    if(mismatch) {
        assert(!provider->size(42,&width,&height));
        struct pollfd fd={control[1],POLLIN,0};assert(poll(&fd,1,2000)>0);
        char b;assert(read(control[1],&b,1)==0); /* Old-session reply poisons control connection. */
    } else {
        assert(provider->size(42,&width,&height) && width==320 && height==200);
        AHardwareBuffer *buffer=NULL;assert(provider->acquire(42,false,&buffer,&width,&height));assert(handles==1);
        assert(provider->present(42,buffer)==presentError);
        assert(provider->present(43,buffer)==-ENOENT);
        provider->release(buffer);assert(handles==0);
        assert(server.present==1 && server.release==1);
        assert(provider->acquire(42,false,&buffer,&width,&height)); /* Outstanding handle is reclaimed by Stop. */
    }
    lorieExternalWindowsStop();assert(!running && !provider && !handles);
    assert(!pthread_join(thread,NULL));close(control[0]);close(control[1]);
}
int main(void) {exercise(false,0);exercise(false,-ESTALE);exercise(false,-EAGAIN);exercise(false,-EIO);exercise(true,0);puts("window-provider session/FD/lifecycle tests: PASS");}
