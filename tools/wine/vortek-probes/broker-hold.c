/* Holds one real RPC context while a second ICD client is tested. Bionic or GLIBC. */
#include <sys/socket.h>
#include <sys/un.h>
#include <unistd.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
int main(int argc, char **argv) {
    if (argc != 2 || argv[1][0] != '/') return 64;
    struct sockaddr_un address = {.sun_family = AF_UNIX};
    if (strlen(argv[1]) >= sizeof(address.sun_path)) return 64;
    strcpy(address.sun_path, argv[1]);
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0);
    if (fd < 0 || connect(fd, (void *)&address, sizeof(address))) return 1;
    uint32_t header[] = {1,0};
    if (send(fd, header, sizeof(header), MSG_NOSIGNAL) != sizeof(header)) return 1;
    char data, control[CMSG_SPACE(2 * sizeof(int))];
    struct iovec iov = {.iov_base=&data,.iov_len=1};
    struct msghdr message = {.msg_iov=&iov,.msg_iovlen=1,.msg_control=control,.msg_controllen=sizeof(control)};
    if (recvmsg(fd,&message,MSG_CMSG_CLOEXEC) != 1) return 1;
    unsigned fds = 0;
    for (struct cmsghdr *c=CMSG_FIRSTHDR(&message);c;c=CMSG_NXTHDR(&message,c)) {
        if (c->cmsg_level == SOL_SOCKET && c->cmsg_type == SCM_RIGHTS) {
            unsigned count=(c->cmsg_len-CMSG_LEN(0))/sizeof(int);
            for(unsigned i=0;i<count;i++){close(((int *)CMSG_DATA(c))[i]);fds++;}
        }
    }
    if (fds != 2 || message.msg_flags & MSG_CTRUNC) return 1;
    puts("VORTEK_CONTEXT_HELD");fflush(stdout);
    sleep(10);
    close(fd);
    return 0;
}
