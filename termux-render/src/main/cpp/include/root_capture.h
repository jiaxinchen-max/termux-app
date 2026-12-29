#pragma once
#include "xserver_protocol.h"
#include <time.h>
#include <unistd.h>

/* Xorg main thread is the producer. Pause its next CPU/GPU root mutation until
 * this one-shot read completes. A dead/disconnected renderer cannot stall it forever. */
static inline void lorieRootSnapshotWait(struct lorie_shared_server_state *state, uint64_t serial) {
    struct timespec start, now;
    clock_gettime(CLOCK_MONOTONIC, &start);
    while (__atomic_load_n(&state->rootSnapshot.completedSerial, __ATOMIC_ACQUIRE) != serial) {
        clock_gettime(CLOCK_MONOTONIC, &now);
        if ((now.tv_sec-start.tv_sec)*1000+(now.tv_nsec-start.tv_nsec)/1000000 >= 6500) break;
        usleep(1000);
    }
}

/* Called with state->lock held; geometry readers need not compete with pixel writes. */
static inline void lorieRootGeometryUpdateLocked(struct lorie_shared_server_state *state, uint32_t width, uint32_t height) {
    if (state->rootGeometry.width == width && state->rootGeometry.height == height && state->rootGeometry.generation) return;
    __atomic_add_fetch(&state->rootGeometry.sequence, 1, __ATOMIC_SEQ_CST);
    __atomic_store_n(&state->rootGeometry.width, width, __ATOMIC_SEQ_CST);
    __atomic_store_n(&state->rootGeometry.height, height, __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&state->rootGeometry.generation, 1, __ATOMIC_SEQ_CST);
    __atomic_add_fetch(&state->rootGeometry.sequence, 1, __ATOMIC_SEQ_CST);
}
static inline bool lorieRootGeometryRead(struct lorie_shared_server_state *state, int64_t values[3]) {
    for (int attempt=0; attempt<4; attempt++) {
        uint64_t before=__atomic_load_n(&state->rootGeometry.sequence, __ATOMIC_SEQ_CST);
        if (before & 1) continue;
        values[0]=__atomic_load_n(&state->rootGeometry.width, __ATOMIC_SEQ_CST);
        values[1]=__atomic_load_n(&state->rootGeometry.height, __ATOMIC_SEQ_CST);
        values[2]=__atomic_load_n(&state->rootGeometry.generation, __ATOMIC_SEQ_CST);
        if (before==__atomic_load_n(&state->rootGeometry.sequence, __ATOMIC_SEQ_CST))
            return values[0]>0 && values[1]>0 && values[2]>0;
    }
    return false;
}
