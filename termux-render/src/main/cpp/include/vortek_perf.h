#pragma once

#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

#ifndef LORIE_PERF_LOG
#ifdef __ANDROID__
#include <android/log.h>
#define LORIE_PERF_LOG(...) __android_log_print(ANDROID_LOG_INFO, "VortekPerf", __VA_ARGS__)
#else
#include <stdio.h>
#define LORIE_PERF_LOG(...) do { fprintf(stderr, __VA_ARGS__); fputc('\n', stderr); } while (0)
#endif
#endif

/* Keep each accumulator local to one thread/session. With VORTEK_PERF unset,
 * neither clock reads nor per-frame log formatting occur. */
typedef struct {
    const char *stage;
    int enabled;
    uint64_t samples, errors, totalNs, maxNs, since;
} LoriePerf;

static inline uint64_t loriePerfNow(void) {
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return 0;
    return (uint64_t)now.tv_sec * UINT64_C(1000000000) + (uint64_t)now.tv_nsec;
}

static inline uint64_t loriePerfBegin(LoriePerf *perf) {
    if (!perf->enabled) {
        const char *value = getenv("VORTEK_PERF");
        perf->enabled = value && !strcmp(value, "1") ? 1 : -1;
    }
    return perf->enabled > 0 ? loriePerfNow() : 0;
}

static inline void loriePerfEnd(LoriePerf *perf, uint64_t start, int failed) {
    if (!start) return;
    uint64_t now = loriePerfNow();
    if (now < start) return;
    uint64_t elapsed = now - start;
    if (!perf->samples) perf->since = start;
    perf->samples++;
    perf->errors += failed != 0;
    perf->totalNs += elapsed;
    if (elapsed > perf->maxNs) perf->maxNs = elapsed;
    if (now - perf->since < UINT64_C(2000000000)) return;
    LORIE_PERF_LOG("stage=%s samples=%llu errors=%llu avg_us=%llu max_us=%llu",
        perf->stage, (unsigned long long)perf->samples, (unsigned long long)perf->errors,
        (unsigned long long)(perf->totalNs / perf->samples / 1000),
        (unsigned long long)(perf->maxNs / 1000));
    perf->samples = perf->errors = perf->totalNs = perf->maxNs = 0;
}
