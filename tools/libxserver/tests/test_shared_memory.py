"""Run the embedded shared-state handler with Android ashmem semantics."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class SharedMemoryTest(unittest.TestCase):
    def test_ashmem_zero_stat_size_exact_length_truncation_and_map_failure(self):
        activity = (ROOT / 'termux-x11/src/main/cpp/lorie/activity.c').read_text()
        case = activity[activity.index('        case EVENT_SHARED_SERVER_STATE: {'):]
        case = case[:case.index('        case EVENT_ADD_BUFFER:')]
        buffer = (ROOT / 'termux-x11/src/main/cpp/lorie/buffer.c').read_text()
        bounds = buffer[buffer.index('        size_t regionSize = lorieSharedMemorySize(buffer.fd);'):]
        bounds = bounds[:bounds.index('    } else if (buffer.desc.type == LORIEBUFFER_AHARDWAREBUFFER)')]
        source = r'''
#define _GNU_SOURCE
#define __ANDROID__ 1
#include "shared_memory.h"
#include "xserver_protocol.h"
#include <assert.h>
#include <stdbool.h>
#include <stdlib.h>
#include <sys/mman.h>
#include <unistd.h>
#include <fcntl.h>
#include <errno.h>
#include <sys/socket.h>
#include <limits.h>
static size_t regionSize;
static unsigned mapped, accepted, closed;
static bool failMap;
size_t ASharedMemory_getSize(int fd) { assert(fd>=0);return regionSize; }
static int ancil_recv_fd(int fd) { return dup(fd); }
static int closeRegion(int fd) { closed++;return close(fd); }
static void *mapRegion(void *p,size_t size,int prot,int flags,int fd,off_t offset) {
 assert(!p && size==sizeof(struct lorie_shared_server_state) && prot==(PROT_READ|PROT_WRITE));
 assert(flags==MAP_SHARED && fd>=0 && !offset);mapped++;
 return failMap?MAP_FAILED:(void*)1;
}
static void rendererSetExternalBufferMode(bool external) { assert(!external); }
static void rendererSetSharedState(struct lorie_shared_server_state *p) { assert(p==(void*)1);accepted++; }
static void logError(int level,const char *format,...) { (void)level;(void)format; }
#define log logError
#define ERROR 1
#define mmap mapRegion
#define close closeRegion
static bool consume(int fd) {
 switch(EVENT_SHARED_SERVER_STATE) {
''' + case + r'''
 default: return false;
 }
 return true;
}
#undef mmap
#undef close
static unsigned buffersAccepted, shutdowns;
static off_t mappedOffset;
static void *mapBuffer(void *p,size_t size,int prot,int flags,int fd,off_t offset) {
 assert(!p && size && prot==(PROT_READ|PROT_WRITE) && flags==MAP_SHARED && fd>=0);
 mappedOffset=offset;return failMap?MAP_FAILED:(void*)1;
}
static int shutdownBuffer(int fd,int how) { assert(fd>=0 && how==SHUT_RDWR);shutdowns++;return 0; }
#define mmap mapBuffer
#define close closeRegion
#define shutdown shutdownBuffer
#define buffer_log logError
static void receiveBuffer(int fd,off_t offset,size_t size) {
 struct {int fd;off_t offset;size_t size;struct {void *data;} desc;} buffer={.fd=dup(fd),.offset=offset};
 void **outBuffer=NULL;int socketFd=fd;
''' + bounds + r'''
 buffersAccepted++;close(buffer.fd);
}
int main(void) {
 int fd=memfd_create("android-shared-size-stub",MFD_CLOEXEC);assert(fd>=0);
 struct stat st;assert(!fstat(fd,&st) && st.st_size==0);
 /* ashmem st_size stays zero while the Android API reports actual length. */
 regionSize=sizeof(struct lorie_shared_server_state);
 assert(consume(fd) && mapped==1 && accepted==1 && closed==1);
 regionSize--;assert(!consume(fd) && mapped==1 && accepted==1 && closed==2);
 regionSize+=2;assert(!consume(fd) && mapped==1 && accepted==1 && closed==3);
 regionSize=0;assert(!consume(fd) && mapped==1 && closed==4);
 regionSize=sizeof(struct lorie_shared_server_state);failMap=true;
 assert(!consume(fd) && mapped==2 && accepted==1 && closed==5);
 regionSize=32;failMap=false;
 receiveBuffer(fd,0,32);assert(buffersAccepted==1 && !shutdowns && mappedOffset==0);
 receiveBuffer(fd,8,24);assert(buffersAccepted==2 && mappedOffset==8);
 receiveBuffer(fd,8,25);assert(buffersAccepted==2 && shutdowns==1);
 receiveBuffer(fd,-1,1);assert(buffersAccepted==2 && shutdowns==2);
 receiveBuffer(fd,33,1);assert(buffersAccepted==2 && shutdowns==3);
 receiveBuffer(fd,LLONG_MAX,1);assert(buffersAccepted==2 && shutdowns==4);
 regionSize=0;receiveBuffer(fd,0,1);assert(buffersAccepted==2 && shutdowns==5);
 regionSize=32;failMap=true;receiveBuffer(fd,0,32);assert(buffersAccepted==2);
 close(fd);return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            p = Path(directory)
            (p / 'android').mkdir()
            (p / 'android/sharedmem.h').write_text('#include <stddef.h>\nsize_t ASharedMemory_getSize(int);\n')
            (p / 'state.c').write_text(source)
            subprocess.run(['cc', '-std=gnu11', '-Wall', '-Wextra', '-Werror',
                            '-I' + str(p), '-I' + str(ROOT / 'termux-render/src/main/cpp/include'),
                            str(p / 'state.c'), '-o', str(p / 'state')], check=True)
            subprocess.run([str(p / 'state')], check=True)


if __name__ == '__main__':
    unittest.main()
