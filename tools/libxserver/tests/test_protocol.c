#define _GNU_SOURCE
#include "../../../termux-render/src/main/cpp/include/xserver_io.h"
#include "../../../termux-x11/src/main/cpp/lorie/event_channel.h"
#include <assert.h>
#include "../../../termux-render/src/main/cpp/include/root_capture.h"
#include <fcntl.h>
#include <stdio.h>
#include <unistd.h>

typedef struct { unsigned count; const void *bytes; size_t size; } Expect;
static bool check(void *context, const lorieEvent *event, const void *payload) {
    Expect *e = context;
    assert(event->type == EVENT_CLIPBOARD_SEND);
    assert(event->clipboardSend.count == e->size);
    if (e->size) assert(payload && !memcmp(payload, e->bytes, e->size));
    e->count++;
    return true;
}
static void layout(void) {
    LorieProtocolHello hello = lorieProtocolHello(LORIE_ROLE_XSERVER, LORIE_CAP_WINDOW_RPC);
    assert(lorieProtocolCompatible(&hello));
    hello.version++; assert(!lorieProtocolCompatible(&hello)); hello.version--;
    hello.layout ^= 1; assert(!lorieProtocolCompatible(&hello)); hello.layout ^= 1;
    hello.stateSize--; assert(!lorieProtocolCompatible(&hello));
    LorieWindowPacket p = { .magic = LORIE_WINDOW_RPC_MAGIC, .version = LORIE_WINDOW_RPC_VERSION,
        .operation = LORIE_WINDOW_CREATE, .session = 3, .requestId = 1 };
    assert(lorieWindowPacketValid(&p)); p.session=0; assert(!lorieWindowPacketValid(&p));
    printf("layout: event=%zu state=%zu gpuEntry=%zu rectOffset=%zu fingerprint=%llu\n",
        sizeof(lorieEvent), sizeof(struct lorie_shared_server_state), sizeof(LorieGpuCopyEntry),
        offsetof(LorieGpuCopyEntry, rects), (unsigned long long)lorieProtocolLayout());
}
static void fragmented(void) {
    const char text[] = "\xe4\xb8\xad\xe6\x96\x87\xf0\x9f\x98\x80";
    int fd[2]; assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    LorieEventReader reader={0};
    lorieEvent event={ .clipboardSend={.t=EVENT_CLIPBOARD_SEND,.count=sizeof(text)-1} };
    Expect e={ .bytes=text, .size=sizeof(text)-1 };
    for(size_t i=0;i<sizeof(event)+e.size;i++) {
        const char *source=i<sizeof(event)?(char *)&event+i:text+i-sizeof(event);
        assert(write(fd[0],source,1)==1);
        assert(lorieEventReaderPump(fd[1],&reader,check,&e));
        assert(e.count==(i==sizeof(event)+e.size-1));
    }
    event.clipboardSend.count=0;e.size=0;
    assert(write(fd[0],&event,sizeof(event))==sizeof(event));
    assert(lorieEventReaderPump(fd[1],&reader,check,&e));assert(e.count==2);
    event.clipboardSend.count=LORIE_CLIPBOARD_LIMIT+1;
    assert(write(fd[0],&event,sizeof(event))==sizeof(event));
    assert(!lorieEventReaderPump(fd[1],&reader,check,&e));assert(errno==EMSGSIZE);
    lorieEventReaderReset(&reader);close(fd[0]);close(fd[1]);
}
static bool consumeFd(void *context, const lorieEvent *event, const void *payload) {
    (void)payload;
    assert(event->type==EVENT_SHARED_SERVER_STATE);
    int socket=*(int *)context,received=-1;
    char byte=0,control[CMSG_SPACE(sizeof(int))];
    struct iovec iov={&byte,1};
    struct msghdr message={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    assert(recvmsg(socket,&message,0)==1);
    struct cmsghdr *c=CMSG_FIRSTHDR(&message);
    assert(c && c->cmsg_level==SOL_SOCKET && c->cmsg_type==SCM_RIGHTS);
    memcpy(&received,CMSG_DATA(c),sizeof(int));
    assert(received>=0);close(received);return true;
}
static void fdMarker(void) {
    int fd[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    lorieEvent e={.type=EVENT_SHARED_SERVER_STATE};
    assert(write(fd[0],&e,sizeof(e))==sizeof(e));
    int pass=open("/dev/null",O_RDONLY);assert(pass>=0);
    char byte=1,control[CMSG_SPACE(sizeof(int))]={0};struct iovec iov={&byte,1};
    struct msghdr message={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    struct cmsghdr *c=CMSG_FIRSTHDR(&message);c->cmsg_level=SOL_SOCKET;c->cmsg_type=SCM_RIGHTS;c->cmsg_len=CMSG_LEN(sizeof(int));
    memcpy(CMSG_DATA(c),&pass,sizeof(pass));assert(sendmsg(fd[0],&message,0)==1);
    LorieEventReader reader={0};assert(lorieEventReaderPump(fd[1],&reader,consumeFd,&fd[1]));
    close(pass);close(fd[0]);close(fd[1]);
}
static void backpressure(void) {
    int fd[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    int size=1024;assert(!setsockopt(fd[0],SOL_SOCKET,SO_SNDBUF,&size,sizeof(size)));
    LorieEventChannel *channel=lorieChannelStart(fd[0],NULL,NULL);assert(channel);
    size_t length=1024*1024;
    char *text=malloc(length);assert(text);memset(text,0xd3,length);
    lorieEvent event={.clipboardSend={.t=EVENT_CLIPBOARD_SEND,.count=length}};
    int64_t before=lorieMonotonicMs();
    for(unsigned i=0;i<4;i++)assert(lorieChannelSend(channel,&event,text,length));
    assert(lorieMonotonicMs()-before<1000); /* No UI-thread socket wait. */
    Expect e={.bytes=text,.size=length};LorieEventReader reader={0};
    while(e.count<4) {
        assert(lorieEventReaderPump(fd[1],&reader,check,&e));
        struct pollfd p={fd[1],POLLIN,0};if(e.count<4)assert(poll(&p,1,2000)>0);
    }
    before=lorieMonotonicMs();lorieChannelStop(channel);assert(lorieMonotonicMs()-before<1000);
    free(text);close(fd[1]);
}
static void ignore(void *context,const lorieEvent *event,const void *payload) {
    (void)context;(void)payload;assert(!event); /* Only disconnect, no partial event. */
}
static void partialStop(void) {
    int fd[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    LorieEventChannel *channel=lorieChannelStart(fd[0],ignore,NULL);assert(channel);
    char byte=EVENT_CLIPBOARD_SEND;assert(write(fd[1],&byte,1)==1);
    int64_t before=lorieMonotonicMs();lorieChannelStop(channel);assert(lorieMonotonicMs()-before<1000);close(fd[1]);
    assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    char bytes[16]={0};assert(write(fd[0],bytes,2)==2);
    assert(!lorieSocketTransfer(fd[1],bytes,sizeof(bytes),false,30));assert(errno==ETIMEDOUT);
    close(fd[0]);close(fd[1]);
}
static void fragmentedHello(void) {
    int fd[2]; assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    LorieProtocolHello hello=lorieProtocolHello(LORIE_ROLE_XSERVER,LORIE_CAP_STYLUS);
    LorieHelloReader reader={0};
    for(size_t i=0;i<sizeof(hello);++i) {
        assert(write(fd[0],(char *)&hello+i,1)==1);
        assert(lorieReadHello(fd[1],&reader)==(i+1==sizeof(hello)));
    }
    memset(&reader,0,sizeof(reader)); hello.layout^=1;
    assert(write(fd[0],&hello,sizeof(hello))==sizeof(hello));
    assert(lorieReadHello(fd[1],&reader)==-1);
    close(fd[0]);close(fd[1]);
}
typedef struct {int fd; unsigned *destroyed; bool fail;} FdJob;
static bool writeFd(int socket,void *context) {
    FdJob *job=context;
    if(job->fail) return false;
    char byte=1,control[CMSG_SPACE(sizeof(int))]={0};
    struct iovec iov={&byte,1};
    struct msghdr m={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    struct cmsghdr *c=CMSG_FIRSTHDR(&m); c->cmsg_level=SOL_SOCKET;c->cmsg_type=SCM_RIGHTS;c->cmsg_len=CMSG_LEN(sizeof(int));
    memcpy(CMSG_DATA(c),&job->fd,sizeof(int));
    return sendmsg(socket,&m,MSG_NOSIGNAL)==1;
}
static void destroyFd(void *context) {
    FdJob *job=context; close(job->fd);++*job->destroyed;free(job);
}
static FdJob *newFdJob(unsigned *destroyed,bool fail) {
    FdJob *job=calloc(1,sizeof(*job));assert(job);
    job->fd=open("/dev/null",O_RDONLY);assert(job->fd>=0);
    job->destroyed=destroyed;job->fail=fail;return job;
}
static void serialFdJobs(void) {
    int fd[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    LorieEventChannel *channel=lorieChannelStart(fd[0],NULL,NULL);assert(channel);
    unsigned destroyed=0;
    lorieEvent e={.type=EVENT_SHARED_SERVER_STATE};
    for(int i=0;i<4;i++) assert(lorieChannelSendJob(channel,&e,writeFd,destroyFd,newFdJob(&destroyed,false)));
    for(int i=0;i<4;i++) {
        assert(lorieSocketTransfer(fd[1],&e,sizeof(e),false,2000));
        assert(consumeFd(&fd[1],&e,NULL));
    }
    lorieChannelStop(channel);close(fd[1]);assert(destroyed==4);
    assert(!socketpair(AF_UNIX,SOCK_STREAM,0,fd));
    channel=lorieChannelStart(fd[0],NULL,NULL);assert(channel);destroyed=0;
    assert(lorieChannelSendJob(channel,&e,writeFd,destroyFd,newFdJob(&destroyed,true)));
    /* Both a failed active job and any queued jobs must be destroyed on stop. */
    (void)lorieChannelSendJob(channel,&e,writeFd,destroyFd,newFdJob(&destroyed,false));
    assert(lorieSocketTransfer(fd[1],&e,sizeof(e),false,2000));
    struct pollfd pollFd={fd[1],POLLIN,0};assert(poll(&pollFd,1,2000)>0);
    lorieChannelStop(channel);close(fd[1]);assert(destroyed==2);
    assert(!lorieChannelSendJob(NULL,&e,writeFd,destroyFd,newFdJob(&destroyed,false)));
    assert(destroyed==3);
}
static struct lorie_shared_server_state geometryState;
static void *updateRootGeometry(void *unused) {
    (void)unused;
    for (int i=0;i<10000;i++) {
        lorieRootGeometryUpdateLocked(&geometryState, i%2?1600:900, i%2?900:1600);
    }
    return NULL;
}
static void *completeRootSnapshot(void *unused) {
    (void)unused;usleep(15000);
    __atomic_store_n(&geometryState.rootSnapshot.completedSerial, 78, __ATOMIC_RELEASE);
    return NULL;
}
static void rootSnapshotContract(void) {
    lorieEvent request = { .rootSnapshot = { .t = EVENT_ROOT_SNAPSHOT, .serial = UINT64_C(0x1234567887654321) } };
    assert(request.type == EVENT_ROOT_SNAPSHOT && request.rootSnapshot.serial == UINT64_C(0x1234567887654321));
    lorieRootGeometryUpdateLocked(&geometryState,1600,900);
    int64_t geometry[3];assert(lorieRootGeometryRead(&geometryState,geometry));
    uint64_t generation=geometry[2];
    lorieRootGeometryUpdateLocked(&geometryState,1600,900);
    assert(lorieRootGeometryRead(&geometryState,geometry) && (uint64_t)geometry[2]==generation);
    pthread_t writer;assert(!pthread_create(&writer,NULL,updateRootGeometry,NULL));
    for(int i=0;i<10000;i++)if(lorieRootGeometryRead(&geometryState,geometry))
        assert((geometry[0]==1600 && geometry[1]==900) || (geometry[0]==900 && geometry[1]==1600));
    pthread_join(writer,NULL);
    int64_t before=lorieMonotonicMs();
    assert(!pthread_create(&writer,NULL,completeRootSnapshot,NULL));
    lorieRootSnapshotWait(&geometryState,78);pthread_join(writer,NULL);
    assert(lorieMonotonicMs()-before>=10 && lorieMonotonicMs()-before<1000);
    LorieProtocolHello hello=lorieProtocolHello(LORIE_ROLE_XSERVER,0);
    hello.version=2;assert(!lorieProtocolCompatible(&hello));
    puts("root snapshot type, geometry generation/seqlock and completion barrier: PASS");
}
int main(void) {rootSnapshotContract();layout();fragmentedHello();fragmented();fdMarker();serialFdJobs();backpressure();partialStop();puts("protocol/channel tests: PASS");}
