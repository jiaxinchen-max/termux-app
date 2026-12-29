#pragma once

#include <stddef.h>
#include <sys/stat.h>
#ifdef __ANDROID__
#include <android/sharedmem.h>
#endif

/* Android shared regions can be ashmem (fstat reports zero) or memfd. The
 * platform API knows both; st_size is not the ashmem allocation length. */
static inline size_t lorieSharedMemorySize(int fd) {
#ifdef __ANDROID__
    return ASharedMemory_getSize(fd);
#else
    struct stat st;
    return fstat(fd, &st) == 0 && st.st_size > 0 ? (size_t)st.st_size : 0;
#endif
}
