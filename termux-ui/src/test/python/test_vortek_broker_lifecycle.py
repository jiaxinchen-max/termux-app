"""Run the actual broker worker/start/stop code over real Unix sockets."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest


class VortekBrokerLifecycleTest(unittest.TestCase):
    def test_concurrent_clients_drain_on_stop_and_can_reconnect(self):
        if not shutil.which('cc'):
            self.skipTest('C compiler unavailable')
        root = Path(__file__).resolve().parents[4]
        source = (root / 'termux-x11/src/main/cpp/lorie/vulkan_broker.c').read_text()
        lifecycle = source.split('static void finishStopLocked(void) {', 1)[1].split(
            'bool vulkanBrokerAcquireWindowBuffer(', 1)[0]
        unit = r'''
#define _GNU_SOURCE
#include <assert.h>
#include <errno.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>
#include <sys/stat.h>
#include <time.h>
#include <unistd.h>
#define BROKER_LOG(...) ((void)0)
struct VulkanBackend {int live;};
struct VulkanBrokerClient {int fd;struct VulkanBrokerClient *next;};
static struct {
 pthread_mutex_t lock;pthread_cond_t clientsDone;pthread_t thread;
 int listener;bool running,stopping;char socketPath[108];
 struct VulkanBackend backend;struct VulkanBrokerClient *clients;
 unsigned clientCount;bool acceptJoined;
} broker={.lock=PTHREAD_MUTEX_INITIALIZER,.clientsDone=PTHREAD_COND_INITIALIZER,.listener=-1};
static int built,destroyed,entered,fail_thread;
static pthread_mutex_t observed=PTHREAD_MUTEX_INITIALIZER;
static void initializeVulkanBackend(struct VulkanBackend *b){assert(!b->live);b->live=1;built++;}
static void destroyVulkanBackend(struct VulkanBackend *b){assert(b->live);b->live=0;destroyed++;}
static bool ensureSocketParentDirectory(const char *p){(void)p;return true;}
static void serveClient(int fd){
 char c;if(recv(fd,&c,1,0)!=1)return;
 pthread_mutex_lock(&observed);entered++;pthread_mutex_unlock(&observed);
 /* Keep both clients alive until the real stop code shuts down their FDs. */
 while(recv(fd,&c,1,0)>0){}
}
static int start_thread(pthread_t *t,const pthread_attr_t *a,void*(*fn)(void*),void *v){
 if(fail_thread){fail_thread=0;return EAGAIN;}return pthread_create(t,a,fn,v);
}
#define pthread_create start_thread
static void finishStopLocked(void) {
''' + lifecycle + r'''
#undef pthread_create
static int connect_client(const char *path){
 int fd=socket(AF_UNIX,SOCK_STREAM|SOCK_CLOEXEC,0);assert(fd>=0);
 struct sockaddr_un a={.sun_family=AF_UNIX};snprintf(a.sun_path,sizeof(a.sun_path),"%s",path);
 assert(!connect(fd,(struct sockaddr*)&a,sizeof(a)));assert(send(fd,"x",1,MSG_NOSIGNAL)==1);return fd;
}
int main(int argc,char **argv){
 assert(argc==2);char path[108];snprintf(path,sizeof(path),"%s/broker",argv[1]);
 /* A failed accept-thread creation must release the device and pathname. */
 fail_thread=1;assert(!vulkanBrokerStart(path));assert(built==1 && destroyed==1);
 assert(!broker.running && broker.listener==-1 && access(path,F_OK)<0);
 for(int round=0;round<3;round++){
  assert(vulkanBrokerStart(path));assert(vulkanBrokerIsRunning());
  int a=connect_client(path),b=connect_client(path);
  bool ready=false;
  for(int i=0;i<100;i++){
   pthread_mutex_lock(&observed);ready=entered==(round+1)*2;pthread_mutex_unlock(&observed);
   if(ready)break;
   usleep(10000);
  }
  assert(ready); /* Would time out if one client monopolized the accept thread. */
  vulkanBrokerStop();assert(!vulkanBrokerIsRunning());
  assert(!broker.stopping && !broker.clients && broker.clientCount==0);
  assert(destroyed==built && access(path,F_OK)<0);
  char c;assert(recv(a,&c,1,0)==0);assert(recv(b,&c,1,0)==0);close(a);close(b);
 }
 return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / 'test.c').write_text(unit)
            result = subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror',
                                     '-pthread', str(path / 'test.c'), '-o', str(path / 'test')],
                                    capture_output=True, text=True)
            self.assertEqual(0, result.returncode, result.stderr)
            subprocess.run([str(path / 'test'), directory], check=True, capture_output=True, timeout=6)


if __name__ == '__main__':
    unittest.main()
