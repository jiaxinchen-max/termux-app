#define _GNU_SOURCE
#include <dirent.h>
#include <errno.h>
#include <fcntl.h>
#include <limits.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/ioctl.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/syscall.h>
#include <sys/wait.h>
#include <termios.h>
#include <time.h>
#include <unistd.h>

/* One invocation owns only its descendants. It remains their subreaper until
 * ECHILD, including after the original program has returned successfully. */
static volatile sig_atomic_t stopping;
static void stop_requested(int sig) { (void)sig; stopping = 1; }
static long long millis(void) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (long long)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}
static int identity(pid_t pid, pid_t *parent, unsigned long long *birth) {
    char path[64], data[4096];
    snprintf(path, sizeof(path), "/proc/%d/stat", pid);
    FILE *in = fopen(path, "re");
    if (!in) return 0;
    int ok = fgets(data, sizeof(data), in) != NULL;
    fclose(in);
    char *end = ok ? strrchr(data, ')') : NULL;
    if (!end || end[1] != ' ') return 0;
    char *save, *part = strtok_r(end + 2, " ", &save);
    for (int field = 3; part; field++, part = strtok_r(NULL, " ", &save)) {
        if (field == 4) *parent = (pid_t)strtol(part, NULL, 10);
        if (field == 22) { *birth = strtoull(part, NULL, 10); return *birth > 0; }
    }
    return 0;
}
static int alive(pid_t pid, unsigned long long birth) {
    pid_t parent; unsigned long long current;
    return identity(pid, &parent, &current) && current == birth;
}
static int descendant(pid_t pid, pid_t self) {
    for (int depth = 0; depth < 256 && pid > 1 && pid != self; depth++) {
        pid_t parent; unsigned long long birth;
        if (!identity(pid, &parent, &birth) || parent == pid) return 0;
        pid = parent;
    }
    return pid == self;
}
static void signal_owned(pid_t pid, unsigned long long birth, int sig) {
#if defined(__NR_pidfd_open) && defined(__NR_pidfd_send_signal)
    int fd=(int)syscall(__NR_pidfd_open,pid,0);
    if(fd>=0) {
        if(alive(pid,birth)&&descendant(pid,getpid()))syscall(__NR_pidfd_send_signal,fd,sig,NULL,0);
        close(fd);return;
    }
#endif
    if(alive(pid,birth)&&descendant(pid,getpid()))kill(pid,sig);
}
static void signal_descendants(int sig) {
    DIR *proc = opendir("/proc");
    if (!proc) return;
    struct dirent *entry;
    pid_t self = getpid();
    while ((entry = readdir(proc))) {
        char *end; long value = strtol(entry->d_name, &end, 10);
        if (*end || value <= 1 || value == self || value > INT_MAX) continue;
        pid_t pid = (pid_t)value, parent; unsigned long long birth;
        if (!identity(pid, &parent, &birth) || !descendant(pid, self)) continue;
        /* Recheck both identity and ancestry just before signalling. No saved
         * group ID or UID-wide sweep can affect an unrelated new process. */
        signal_owned(pid,birth,sig);
    }
    closedir(proc);
}
static int receipt(const char *dir, const char *name, const char *text) {
    char path[PATH_MAX], temp[PATH_MAX];
    if (snprintf(path, sizeof(path), "%s/%s", dir, name) >= (int)sizeof(path)
        || snprintf(temp, sizeof(temp), "%s/.%s.tmp", dir, name) >= (int)sizeof(temp)) return 0;
    int fd = open(temp, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC | O_NOFOLLOW, 0600);
    if (fd < 0) return 0;
    size_t length = strlen(text);
    int ok = write(fd, text, length) == (ssize_t)length && fsync(fd) == 0;
    close(fd);
    if (ok) ok = rename(temp, path) == 0;
    return ok;
}
/* A second PTY belongs to the inferior's session. The Android terminal stays
 * attached to this owner, which bridges bytes and resize events without mixing MI.
 * No shared terminal JNI or permission changes are needed. */
static struct {
    int outer, master, slave, changed;
    struct termios original;
    struct winsize size;
    unsigned char input[65536], output[65536];
    size_t input_count, output_count;
} debug_terminal = {.outer=-1,.master=-1,.slave=-1};
static void close_debug_terminal(void) {
    if(debug_terminal.changed)tcsetattr(debug_terminal.outer,TCSANOW,&debug_terminal.original);
    if(debug_terminal.master>=0)close(debug_terminal.master);
    if(debug_terminal.slave>=0)close(debug_terminal.slave);
    if(debug_terminal.outer>=0)close(debug_terminal.outer);
}
static int prepare_debug_terminal(const char *dir) {
    char outer[PATH_MAX],slave[PATH_MAX];
    if(ttyname_r(STDIN_FILENO,outer,sizeof(outer)))return 0;
    debug_terminal.outer=open(outer,O_RDWR|O_NOCTTY|O_NONBLOCK|O_CLOEXEC);
    debug_terminal.master=posix_openpt(O_RDWR|O_NOCTTY|O_NONBLOCK|O_CLOEXEC);
    if(debug_terminal.outer<0||debug_terminal.master<0||grantpt(debug_terminal.master)||unlockpt(debug_terminal.master)
       ||ptsname_r(debug_terminal.master,slave,sizeof(slave)))return 0;
    debug_terminal.slave=open(slave,O_RDWR|O_NOCTTY|O_CLOEXEC);
    if(debug_terminal.slave<0||tcgetattr(debug_terminal.outer,&debug_terminal.original))return 0;
    if(tcsetattr(debug_terminal.slave,TCSANOW,&debug_terminal.original))return 0;
    struct termios raw=debug_terminal.original;cfmakeraw(&raw);
    if(tcsetattr(debug_terminal.outer,TCSANOW,&raw))return 0;
    debug_terminal.changed=1;
    if(tcsetpgrp(debug_terminal.outer,getpgrp()))return 0;
    memset(&debug_terminal.size,0,sizeof(debug_terminal.size));
    return receipt(dir,"debug.tty",slave)&&setenv("IDE_DEBUG_INFERIOR_TTY",slave,1)==0;
}
static int bridge_read(int fd,unsigned char *buffer,size_t *count,size_t capacity) {
    if(*count==capacity)return 1;
    ssize_t n=read(fd,buffer+*count,capacity-*count);
    if(n>0){*count+=(size_t)n;return 1;}
    return n<0&&(errno==EAGAIN||errno==EINTR||errno==EIO);
}
static int bridge_write(int fd,unsigned char *buffer,size_t *count) {
    if(!*count)return 1;
    ssize_t n=write(fd,buffer,*count);
    if(n>0){*count-=(size_t)n;memmove(buffer,buffer+n,*count);return 1;}
    return n<0&&(errno==EAGAIN||errno==EINTR||errno==EIO);
}
static void bridge_debug_terminal(void) {
    struct winsize size;
    if(!ioctl(debug_terminal.outer,TIOCGWINSZ,&size)&&memcmp(&size,&debug_terminal.size,sizeof(size))) {
        if(!ioctl(debug_terminal.master,TIOCSWINSZ,&size))debug_terminal.size=size;
    }
    struct pollfd fds[2]={
        {debug_terminal.outer,(debug_terminal.input_count<sizeof(debug_terminal.input)?POLLIN:0)|(debug_terminal.output_count?POLLOUT:0),0},
        {debug_terminal.master,(debug_terminal.output_count<sizeof(debug_terminal.output)?POLLIN:0)|(debug_terminal.input_count?POLLOUT:0),0}};
    if(poll(fds,2,25)<0){if(errno!=EINTR)stopping=1;return;}
    if((fds[0].revents&POLLIN)&&!bridge_read(debug_terminal.outer,debug_terminal.input,&debug_terminal.input_count,sizeof(debug_terminal.input)))stopping=1;
    if((fds[1].revents&POLLIN)&&!bridge_read(debug_terminal.master,debug_terminal.output,&debug_terminal.output_count,sizeof(debug_terminal.output)))stopping=1;
    if((fds[0].revents&POLLOUT)&&!bridge_write(debug_terminal.outer,debug_terminal.output,&debug_terminal.output_count))stopping=1;
    if((fds[1].revents&POLLOUT)&&!bridge_write(debug_terminal.master,debug_terminal.input,&debug_terminal.input_count))stopping=1;
    if(fds[0].revents&(POLLHUP|POLLERR|POLLNVAL))stopping=1;
}
int main(int argc, char **argv) {
    if (argc < 6 || strcmp(argv[4], "--")) return 64;
    int program = 5;
    int debug_tty = argc > 6 && !strcmp(argv[5], "--debug-tty");
    if (debug_tty) program++;
    pid_t owner = (pid_t)strtol(argv[1], NULL, 10);
    unsigned long long owner_birth = strtoull(argv[2], NULL, 10);
    const char *dir = argv[3];
    char cancel_path[PATH_MAX];
    if(snprintf(cancel_path,sizeof(cancel_path),"%s/supervisor.cancel",dir)>=(int)sizeof(cancel_path))return 64;
    if (owner <= 1 || !owner_birth || !alive(owner, owner_birth)) return 125;
    if (prctl(PR_SET_CHILD_SUBREAPER, 1, 0, 0, 0)) { perror("subreaper"); return 125; }
    /* Poll the Android process identity: PDEATHSIG alone follows a spawning
     * Java thread on Linux and may fire while the app is still healthy. */
    struct sigaction action = {0};
    sigemptyset(&action.sa_mask); action.sa_handler = stop_requested;
    sigaction(SIGTERM, &action, NULL); sigaction(SIGHUP, &action, NULL);
    signal(SIGINT, SIG_IGN); signal(SIGQUIT, SIG_IGN);
    signal(SIGPIPE, SIG_IGN);
    signal(SIGTTOU, SIG_IGN); signal(SIGTTIN, SIG_IGN); signal(SIGTSTP, SIG_IGN);
    if (getsid(0) != getpid() && setsid() < 0) { perror("setsid"); return 125; }
    if(debug_tty) {
        atexit(close_debug_terminal);
        if(!prepare_debug_terminal(dir)){perror("Debug inferior PTY");return 125;}
    }
    pid_t ignored; unsigned long long birth;
    if (!identity(getpid(), &ignored, &birth)) return 125;
    char data[512];
    snprintf(data, sizeof(data), "pid=%d\nbirth=%llu\n", getpid(), birth);
    if (!receipt(dir, "supervisor.properties", data)) return 125;
    if (!alive(owner, owner_birth)||access(cancel_path,F_OK)==0) {
        snprintf(data,sizeof(data),"pid=%d\nbirth=%llu\nexit=143\ncleanup=complete\n",getpid(),birth);
        return receipt(dir,"supervisor.result",data)?143:125;
    }
    /* Synchronize the foreground assignment before the child can read stdin. */
    int ready[2];
    if (pipe2(ready, O_CLOEXEC)) return 125;
    pid_t main_child = fork();
    if (main_child < 0) return 125;
    if (!main_child) {
        close(ready[1]); setpgid(0, 0);
        char byte;
        while (read(ready[0], &byte, 1) < 0 && errno == EINTR) { }
        close(ready[0]);
        int signals[] = {SIGTERM,SIGHUP,SIGINT,SIGQUIT,SIGTTOU,SIGTTIN,SIGTSTP,SIGPIPE,SIGCHLD};
        for (unsigned i=0;i<sizeof(signals)/sizeof(signals[0]);i++) signal(signals[i], SIG_DFL);
        sigset_t mask; sigemptyset(&mask); sigprocmask(SIG_SETMASK, &mask, NULL);
        execvp(argv[program], &argv[program]); perror("Linux program exec"); _exit(127);
    }
    close(ready[0]); setpgid(main_child, main_child);
    if (!debug_tty && isatty(STDIN_FILENO) && tcsetpgrp(STDIN_FILENO, main_child)) {
        perror("PTY foreground group"); stopping = 1;
    }
    if (write(ready[1], "x", 1) != 1) stopping = 1;
    close(ready[1]);
    int main_done = 0, code = 125, cleaning = 0, stalled = 0, main_signalled = 0;
    long long since = 0;
    for (;;) {
        int status, no_children = 0; pid_t child;
        while ((child = waitpid(-1, &status, WNOHANG)) > 0) {
            if (child == main_child) {
                main_done = 1;
                code = WIFEXITED(status) ? WEXITSTATUS(status) : 128 + WTERMSIG(status);
            }
        }
        if (child < 0 && errno == ECHILD) no_children = 1;
        if (!alive(owner, owner_birth)) stopping = 1;
        if (access(cancel_path,F_OK)==0) stopping = 1;
        if ((stopping || main_done) && !cleaning) {
            cleaning = 1; since = millis();
            receipt(dir, "supervisor.phase", "cleaning\n");
        }
        if (cleaning && no_children) break;
        if (cleaning) {
            if(!main_done && millis()-since<2000) {
                /* Give a graphical launcher its ordered EXIT cleanup first. */
                if(!main_signalled&&descendant(main_child,getpid())){kill(main_child,SIGTERM);main_signalled=1;}
            } else signal_descendants(millis() - since < 2000 ? SIGTERM : SIGKILL);
            if (!stalled && millis() - since > 8000) {
                receipt(dir, "supervisor.phase", "cleanup-blocked\n"); stalled = 1;
            }
        }
        if(debug_tty)bridge_debug_terminal();
        else {struct timespec delay = {.tv_sec=0,.tv_nsec=50000000}; nanosleep(&delay, NULL);}
    }
    if(debug_tty) {
        // The last wait may win the race with PTY output. Read the kernel buffer
        // as well as our pending bytes before publishing cleanup completion.
        for(int drain=0;drain<20;drain++) {
            struct pollfd tail={debug_terminal.master,POLLIN,0};
            int readable=poll(&tail,1,25)>0&&(tail.revents&POLLIN);
            if(!readable&&!debug_terminal.output_count)break;
            bridge_debug_terminal();
        }
    }
    if (!debug_tty && isatty(STDIN_FILENO)) tcsetpgrp(STDIN_FILENO, getpgrp());
    snprintf(data, sizeof(data), "pid=%d\nbirth=%llu\nexit=%d\ncleanup=complete\n", getpid(), birth, code);
    return receipt(dir, "supervisor.result", data) ? code : 125;
}
