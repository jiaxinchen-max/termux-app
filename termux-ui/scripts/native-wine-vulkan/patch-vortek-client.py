#!/usr/bin/env python3
"""Adapt the pinned GLIBC client to the Termux broker; never patch a binary."""
import hashlib
import pathlib
import sys

source = pathlib.Path(sys.argv[1])
expected = {
    'include/ring_buffer.h': '82fa795da2a58489ed753b8966bf4c61f3eb02ca9a68f758ad06bf0db0d5517c',
    'src/ring_buffer.c': 'dada262d26c7381440ea161d54f9b5d4607bc44bf57ed9abf5b35575da16b126',
    "include/request_codes.h": "23162b9e2b5560d77e993b74ed39bc2b50e7a7cc895370849881b7becbeb6414",
    "include/vortek_serializer.h": "2761a1cad4c6812004e57c210b57507800b64b28ba33824b936d9daa37461253",
}
for name, digest in expected.items():
    assert hashlib.sha256((source / name).read_text().encode()).hexdigest() == digest, name

header = source / "include/vortek.h"
text = header.read_text()
old = '#define VORTEK_SERVER_PATH "/data/data/com.winlator/files/rootfs/tmp/.vortek/V0"'
assert text.count(old) == 1
header.write_text(text.replace(old, '/* TERMUX_VULKAN_BROKER_SOCKET is required at runtime. */'))

# The wire format and both rings are unchanged. Harden only connection and initialization.
(source / "src/main.c").write_text(r'''#include <sys/socket.h>
#include <sys/un.h>
#include <sys/time.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include "vortek.h"

int serverFd = -1;
uint16_t maxClientRequestId = 1;
MemoryPool globalMemoryPool = {0};
RingBuffer* serverRing = NULL;
RingBuffer* clientRing = NULL;
static pthread_once_t initOnce = PTHREAD_ONCE_INIT;
static bool ready;

static void terminationCallback(void) {
    if (serverFd >= 0) { close(serverFd); serverFd = -1; }
    if (serverRing) { RingBuffer_free(serverRing); serverRing = NULL; }
    if (clientRing) { RingBuffer_free(clientRing); clientRing = NULL; }
    vt_free(&globalMemoryPool);
    MEMFREE(globalMemoryPool.data);
}

static int vortekServerConnect(void) {
    const char *path = getenv("TERMUX_VULKAN_BROKER_SOCKET");
    struct sockaddr_un address = {.sun_family = AF_UNIX};
    if (!path || path[0] != '/' || strlen(path) >= sizeof(address.sun_path)) {
        errno = EINVAL;
        return -1;
    }
    memcpy(address.sun_path, path, strlen(path) + 1);
    int fd = socket(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC | SOCK_NONBLOCK, 0);
    if (fd < 0) return -1;
    int result = connect(fd, (struct sockaddr *)&address, sizeof(address));
    if (result < 0 && errno == EINPROGRESS) {
        struct pollfd pending = {.fd = fd, .events = POLLOUT};
        do { result = poll(&pending, 1, 3000); } while (result < 0 && errno == EINTR);
        if (result == 0) { errno = ETIMEDOUT; result = -1; }
        else if (result > 0) {
            int error = 0; socklen_t size = sizeof(error);
            result = getsockopt(fd, SOL_SOCKET, SO_ERROR, &error, &size);
            if (result == 0 && error) { errno = error; result = -1; }
        }
    }
    if (result < 0) {
        int error = errno; close(fd); errno = error; return -1;
    }
    struct timeval timeout = {.tv_sec = 5};
    if (fcntl(fd, F_SETFL, fcntl(fd, F_GETFL) & ~O_NONBLOCK) < 0 ||
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &timeout, sizeof(timeout)) < 0 ||
        setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &timeout, sizeof(timeout)) < 0) {
        int error = errno; close(fd); errno = error; return -1;
    }
    return fd;
}

static bool createVkContext(void) {
    const uint32_t header[2] = {REQUEST_CODE_CREATE_CONTEXT, 0};
    if (send(serverFd, header, sizeof(header), MSG_NOSIGNAL) != sizeof(header)) return false;
    char reply;
    struct iovec iov = {.iov_base = &reply, .iov_len = 1};
    union { struct cmsghdr align; char bytes[CMSG_SPACE(2 * sizeof(int))]; } control;
    struct msghdr message = {.msg_iov = &iov, .msg_iovlen = 1,
        .msg_control = control.bytes, .msg_controllen = sizeof(control.bytes)};
    ssize_t received;
    do { received = recvmsg(serverFd, &message, MSG_CMSG_CLOEXEC); }
    while (received < 0 && errno == EINTR);
    int fds[2] = {-1, -1}; unsigned count = 0;
    if (received > 0) {
        for (struct cmsghdr *c = CMSG_FIRSTHDR(&message); c; c = CMSG_NXTHDR(&message, c)) {
            if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SCM_RIGHTS || c->cmsg_len < CMSG_LEN(0)) continue;
            unsigned length = (c->cmsg_len - CMSG_LEN(0)) / sizeof(int);
            int *values = (int *)CMSG_DATA(c);
            for (unsigned i = 0; i < length; i++) {
                if (count < 2) fds[count] = values[i]; else close(values[i]);
                count++;
            }
        }
    }
    bool valid = received == 1 && !(message.msg_flags & MSG_CTRUNC) && count == 2;
    if (valid) {
        serverRing = RingBuffer_create(fds[0], SERVER_RING_BUFFER_SIZE);
        clientRing = RingBuffer_create(fds[1], CLIENT_RING_BUFFER_SIZE);
        valid = serverRing && clientRing;
    }
    for (unsigned i = 0; i < 2; i++) if (fds[i] >= 0) close(fds[i]);
    if (!valid) { if (received >= 0) errno = EPROTO; return false; }
    globalMemoryPool.data = calloc(1, MEMORY_POOL_MAX_SIZE);
    if (!globalMemoryPool.data) return false;
    return true;
}

static void initialize(void) {
    serverFd = vortekServerConnect();
    if (serverFd < 0) {
        fprintf(stderr, "Vortek: broker_connect_failed errno=%d (%s)\n", errno, strerror(errno));
        return;
    }
    if (!createVkContext()) {
        fprintf(stderr, "Vortek: context_protocol_failed errno=%d (%s)\n", errno, strerror(errno));
        terminationCallback();
        return;
    }
    ready = true;
    atexit(terminationCallback);
    fprintf(stderr, "Vortek: protocol=termux-v1 client=b1730c5-r4 socket=%s\n",
        getenv("TERMUX_VULKAN_BROKER_SOCKET"));
}

bool vortekInitOnce(void) {
    pthread_once(&initOnce, initialize);
    return ready;
}
''')

# Preserve the protocol while making host-memory FD failures deterministic and
# diagnosable. Neither an uninitialized VkResult nor a leaked export FD may
# escape a failed mapping.
calls = source / "src/vulkan_calls.c"
text = calls.read_text()
text = "#include <errno.h>\n" + text
old = """    int fd, result, numFds;
    recv_fds(serverFd, &fd, &numFds, &result, sizeof(VkResult));
    if (numFds == 1) {"""
new = """    int fd = -1, result = VK_ERROR_MEMORY_MAP_FAILED, numFds = 0;
    int received = recv_fds(serverFd, &fd, &numFds, &result, sizeof(VkResult));
    if (received == sizeof(VkResult) && numFds == 1 && result == VK_SUCCESS) {"""
assert text.count(old) == 2
text = text.replace(old, new)
old = """        else result = VK_ERROR_MEMORY_MAP_FAILED;
    }
    else result = VK_ERROR_MEMORY_MAP_FAILED;"""
new = """        else {
            int error = errno;
            fprintf(stderr, "Vortek: memory_mmap_failed errno=%d (%s) bytes=%llu offset=%llu fd=%d\\n",
                error, strerror(error), (unsigned long long)mappedMemory->size, (unsigned long long)VORTEK_MAP_OFFSET, fd);
            CLOSEFD(fd);
            result = VK_ERROR_MEMORY_MAP_FAILED;
        }
    }
    else {
        int error = errno;
        if (numFds == 1 && fd >= 0) CLOSEFD(fd);
        fprintf(stderr, "Vortek: memory_fd_failed received=%d fds=%d result=%d errno=%d (%s)\\n",
            received, numFds, result, error, strerror(error));
        if (result == VK_SUCCESS || received != sizeof(VkResult)) result = VK_ERROR_MEMORY_MAP_FAILED;
    }"""

# MapMemory and MapMemory2 have different argument names.
assert text.count(old) == 2
text = text.replace(old, new.replace("VORTEK_MAP_OFFSET", "offset"), 1)
text = text.replace(old, new.replace("VORTEK_MAP_OFFSET", "pMemoryMapInfo->offset"), 1)
old = """    if (mappedMemory->data) {
        VT_CALL_UNLOCK();
        return VK_SUCCESS;
    }"""
new = """    if (mappedMemory->data) {
        *ppData = mappedMemory->data;
        VT_CALL_UNLOCK();
        return VK_SUCCESS;
    }"""
assert text.count(old) == 2
text = text.replace(old, new)
calls.write_text(text)

# PRoot can interrupt recvmsg while its tracer handles signals. Leaving the
# reply queued would let the next request consume a fence FD as GPU memory.
# Keep each reply and its SCM_RIGHTS together, retry EINTR, and bound FD writes.
import re
calls_text = calls.read_text()
count = 0
def with_capacity(match):
    global count
    count += 1
    target = match.group(1)
    capacity = "fenceCount" if target == "fds" else "1"
    return "recv_fds(serverFd, " + target + ", " + capacity + ", &numFds, " + match.group(2) + ");"
calls_text = re.sub(r"recv_fds\(serverFd, (&fd|pFd|fds), &numFds, ([^;]+)\);", with_capacity, calls_text)
assert count == 8, count
calls.write_text(calls_text)

# Implement the complete loader interface contract without changing the wire.
calls_text = calls.read_text()
tail = '''PFN_vkVoidFunction vk_icdGetInstanceProcAddr(VkInstance instance, const char* pName) {
    if (!vortekInitOnce()) return NULL;
    return findVkDispatchFuncWithName(pName);
}

VkResult vk_icdNegotiateLoaderICDInterfaceVersion(uint32_t* pSupportedVersion) {
    *pSupportedVersion = 3;
    return VK_SUCCESS;
}'''
assert calls_text.count(tail) == 1
interface = pathlib.Path(__file__).with_name('vortek-icd-interface.h').read_text()
calls_text = calls_text.replace(tail, '')
anchor = 'static void* findVkDispatchFuncWithName(const char* name);'
assert calls_text.count(anchor) == 1
calls_text = calls_text.replace(anchor, anchor + '\n' + interface)
for signature in [
    'VkResult vt_call_vkCreateInstance(const VkInstanceCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkInstance* pInstance) {',
    'VkResult vt_call_vkEnumerateInstanceVersion(uint32_t* pApiVersion) {',
    'VkResult vt_call_vkEnumerateInstanceExtensionProperties(const char* pLayerName, uint32_t* pPropertyCount, VkExtensionProperties* pProperties) {',
]:
    assert calls_text.count(signature) == 1
    init = '\n    if (!vortekInitOnce()) return VK_ERROR_INITIALIZATION_FAILED;'
    if 'vt_call_vkCreateInstance(' in signature:
        init = '''
    *pInstance = VK_NULL_HANDLE;
    uint32_t api = pCreateInfo->pApplicationInfo ? pCreateInfo->pApplicationInfo->apiVersion : 0;
    if (atomic_load(&vortekLoaderInterface) < 5 && api > VK_API_VERSION_1_0)
        return VK_ERROR_INCOMPATIBLE_DRIVER;''' + init
    calls_text = calls_text.replace(signature, signature + init)
anchor = '    uint64_t instanceId;\n    vt_unserialize_VkInstance('
assert calls_text.count(anchor) == 1
calls_text = calls_text.replace(anchor, '    if (result != VK_SUCCESS) { VT_CALL_UNLOCK(); return (VkResult)result; }\n' + anchor)
calls.write_text(calls_text)
utils = source / "include/socket_utils.h"
text = utils.read_text()
start = text.index("static inline int recv_fds(")
end = text.index("static inline int sock_read(", start)
text = text[:start] + r'''static inline int recv_fds(int sockFd, int* outFds, int capacity, int* outNumFds, void* outData, int size) {
    char zero;
    if (!outData) { outData = &zero; size = 1; }
    struct iovec iov = {.iov_base = outData, .iov_len = size};
    union { struct cmsghdr align; char bytes[CMSG_SPACE(MAX_FDS * sizeof(int))]; } control;
    struct msghdr message = {.msg_iov = &iov, .msg_iovlen = 1,
        .msg_control = control.bytes, .msg_controllen = sizeof(control.bytes)};
    *outNumFds = 0;
    int received;
    do {
        message.msg_controllen = sizeof(control.bytes);
        message.msg_flags = 0;
        received = recvmsg(sockFd, &message, MSG_CMSG_CLOEXEC | MSG_WAITALL);
    } while (received < 0 && errno == EINTR);
    if (received <= 0) return received;
    int count = 0;
    for (struct cmsghdr *c = CMSG_FIRSTHDR(&message); c; c = CMSG_NXTHDR(&message,c)) {
        if (c->cmsg_level != SOL_SOCKET || c->cmsg_type != SCM_RIGHTS || c->cmsg_len < CMSG_LEN(0)) continue;
        unsigned length = (c->cmsg_len - CMSG_LEN(0)) / sizeof(int);
        int *values = (int *)CMSG_DATA(c);
        for (unsigned i = 0; i < length; i++) {
            if (count < capacity) outFds[count] = values[i]; else close(values[i]);
            count++;
        }
    }
    if (count > capacity || (message.msg_flags & MSG_CTRUNC)) {
        for (int i = 0; i < count && i < capacity; i++) close(outFds[i]);
        errno = EPROTO;
        return -1;
    }
    *outNumFds = count;
    if (received < size) {
        int result;
        do { result = recv(sockFd, (char*)outData + received, size - received, MSG_WAITALL); }
        while (result < 0 && errno == EINTR);
        if (result > 0) received += result;
    }
    if (received != size) {
        for (int i = 0; i < count; i++) close(outFds[i]);
        *outNumFds = 0;
        errno = EPROTO;
        return -1;
    }
    return received;
}

''' + text[end:]
text = "#include <errno.h>\n" + text
utils.write_text(text)

# XCB WSI uses the same XID-backed surface and broker wire as Xlib.
cmake = source / "CMakeLists.txt"
cmake_text = cmake.read_text()
assert cmake_text.count("-DVK_USE_PLATFORM_XLIB_KHR") == 1
cmake.write_text(cmake_text.replace("-DVK_USE_PLATFORM_XLIB_KHR",
    "-DVK_USE_PLATFORM_XLIB_KHR -DVK_USE_PLATFORM_XCB_KHR") +
    "\ntarget_link_libraries(vulkan_vortek PRIVATE xcb)\n")
text = calls.read_text()
anchor = "VkResult vt_call_vkCreateXlibSurfaceKHR("
assert text.count(anchor) == 1
index = text.index(anchor)
text = text[:index] + pathlib.Path(__file__).with_name('vortek-xcb-wsi.h').read_text() + "\n" + text[index:]
anchor = '    {"vkCreateXlibSurfaceKHR", vt_call_vkCreateXlibSurfaceKHR},'
assert text.count(anchor) == 1
text = text.replace(anchor, anchor + '\n    {"vkCreateXcbSurfaceKHR", vt_call_vkCreateXcbSurfaceKHR},\n    {"vkGetPhysicalDeviceXcbPresentationSupportKHR", vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR},')
# The shared surface query must agree with the XCB queue-specific query.
anchor = "VkResult vt_call_vkGetPhysicalDeviceSurfaceSupportKHR("
index = text.index(anchor)
end = text.index("\n}", index)
part = text[index:end]
assert part.count("*pSupported = VK_TRUE;") == 1
text = text[:index] + part.replace("*pSupported = VK_TRUE;",
    "*pSupported = surface && vortekGraphicsQueue(physicalDevice, queueFamilyIndex);") + text[end:]
anchor = "static void* findVkDispatchFuncWithName(const char* name);"
text = text.replace(anchor, anchor + "\nstatic VkBool32 vortekGraphicsQueue(VkPhysicalDevice gpu, uint32_t family);")
anchor = '    if (!vortekInitOnce()) return VK_ERROR_INITIALIZATION_FAILED;\n    VT_CALL_LOCK();\n    if (!pProperties) *pPropertyCount = 0;'
assert text.count(anchor) == 1
text = text.replace(anchor, '    if (pLayerName) return VK_ERROR_LAYER_NOT_PRESENT;\n    if (!pPropertyCount) return VK_ERROR_INITIALIZATION_FAILED;\n    if (pProperties && !*pPropertyCount) return VK_INCOMPLETE;\n' + anchor)
calls.write_text(text)
# Make both allocations used by a surface return failure instead of dereferencing NULL.
objects = source / 'src/vk_object.c'
text = objects.read_text()
text = text.replace('    object->type = type;', '    if (!object) return NULL;\n    object->type = type;', 1)
text = text.replace('    *(uint64_t*)(handle + sizeof(uint64_t))', '    if (!handle) return NULL;\n    *(uint64_t*)(handle + sizeof(uint64_t))', 1)
objects.write_text(text)
