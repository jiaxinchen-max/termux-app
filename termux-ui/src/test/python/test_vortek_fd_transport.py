"""Exercise the exact patched FD receiver with signals and malformed replies."""
from pathlib import Path
import ast
import shutil
import subprocess
import tempfile
import unittest


class VortekFdTransportTest(unittest.TestCase):
    def test_interrupted_fragmented_and_excess_fd_replies(self):
        if not shutil.which('cc'):
            self.skipTest('C compiler unavailable')
        root = Path(__file__).resolve().parents[4]
        patch = root / 'termux-ui/scripts/native-wine-vulkan/patch-vortek-client.py'
        tree = ast.parse(patch.read_text())
        # Compile the actual function emitted by the recipe, without downloading
        # source or duplicating its implementation in this regression.
        receiver = next(n.value for n in ast.walk(tree) if isinstance(n, ast.Constant)
                        and isinstance(n.value, str) and n.value.startswith('static inline int recv_fds(')
                        and 'MSG_CMSG_CLOEXEC' in n.value)
        unit = r'''
#define _GNU_SOURCE
#include <sys/socket.h>
#include <sys/wait.h>
#include <errno.h>
#include <fcntl.h>
#include <signal.h>
#include <unistd.h>
#include <string.h>
#include <assert.h>
#include <stdlib.h>
#define MAX_FDS 32
''' + receiver + r'''
static volatile sig_atomic_t signaled;
static void interrupted(int sig) { (void)sig; signaled=1; }
static void send_reply(int socket, int descriptors, int fragmented) {
    int fd=open("/dev/zero",O_RDONLY);assert(fd>=0);
    int data=42;
    struct iovec iov={.iov_base=&data,.iov_len=fragmented?2:4};
    union {struct cmsghdr align;char bytes[CMSG_SPACE(2*sizeof(int))];} control;
    memset(&control,0,sizeof(control));
    struct msghdr msg={.msg_iov=&iov,.msg_iovlen=1,.msg_control=control.bytes,
        .msg_controllen=CMSG_SPACE(descriptors*sizeof(int))};
    struct cmsghdr *c=CMSG_FIRSTHDR(&msg);
    c->cmsg_level=SOL_SOCKET;c->cmsg_type=SCM_RIGHTS;c->cmsg_len=CMSG_LEN(descriptors*sizeof(int));
    for(int i=0;i<descriptors;i++) ((int*)CMSG_DATA(c))[i]=fd;
    assert(sendmsg(socket,&msg,0)==(fragmented?2:4));
    if(fragmented) {usleep(20000);assert(write(socket,(char*)&data+2,2)==2);}
    close(fd);
}
int main(void) {
    struct sigaction action={.sa_handler=interrupted};sigemptyset(&action.sa_mask);
    assert(!sigaction(SIGUSR1,&action,NULL));
    int sockets[2];assert(!socketpair(AF_UNIX,SOCK_STREAM,0,sockets));
    pid_t child=fork();assert(child>=0);
    if(!child) {
        close(sockets[0]);usleep(20000);kill(getppid(),SIGUSR1);usleep(20000);
        send_reply(sockets[1],1,1);close(sockets[1]);_exit(0);
    }
    close(sockets[1]);int fd=-1,count=0,value=0;
    assert(recv_fds(sockets[0],&fd,1,&count,&value,4)==4);
    assert(signaled && count==1 && value==42 && fd>=0);
    assert(fcntl(fd,F_GETFD)&FD_CLOEXEC);close(fd);close(sockets[0]);
    int status;assert(waitpid(child,&status,0)==child && WIFEXITED(status) && !WEXITSTATUS(status));
    assert(!socketpair(AF_UNIX,SOCK_STREAM,0,sockets));
    send_reply(sockets[1],2,0);
    struct {int fd;int canary;} out={-1,12345};count=-1;
    assert(recv_fds(sockets[0],&out.fd,1,&count,&value,4)==-1);
    assert(errno==EPROTO && count==0 && out.canary==12345);
    assert(fcntl(out.fd,F_GETFD)==-1 && errno==EBADF);
    close(sockets[0]);close(sockets[1]);
    assert(!socketpair(AF_UNIX,SOCK_STREAM,0,sockets));
    close(sockets[1]);count=-1;
    assert(recv_fds(sockets[0],&fd,1,&count,&value,4)==0 && count==0);
    close(sockets[0]);return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory)
            (path / 'test.c').write_text(unit)
            subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror',
                            str(path / 'test.c'), '-o', str(path / 'test')],
                           check=True, capture_output=True)
            subprocess.run([str(path / 'test')], check=True, capture_output=True, timeout=3)


if __name__ == '__main__':
    unittest.main()
