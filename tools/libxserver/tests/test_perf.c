#define _POSIX_C_SOURCE 200809L
#include <assert.h>
#include <stdarg.h>
#include <stdint.h>
#include <time.h>
#include <stdio.h>
static uint64_t tick = 1000000000;
static unsigned reads, reports;
static int fakeClock(clockid_t id, struct timespec *value) {
    assert(id == CLOCK_MONOTONIC);
    reads++; value->tv_sec = tick / 1000000000; value->tv_nsec = tick % 1000000000; return 0;
}
static void report(const char *format, ...) { (void)format; reports++; }
#define clock_gettime fakeClock
#define LORIE_PERF_LOG report
#include "../../../termux-render/src/main/cpp/include/vortek_perf.h"
int main(void) {
    unsetenv("VORTEK_PERF");
    LoriePerf disabled = {.stage="disabled"};
    for (unsigned i=0;i<1000;i++) loriePerfEnd(&disabled,loriePerfBegin(&disabled),0);
    assert(!reads && !reports && !disabled.samples);
    setenv("VORTEK_PERF","1",1);
    LoriePerf enabled = {.stage="enabled"};
    uint64_t start=loriePerfBegin(&enabled); tick+=5000; loriePerfEnd(&enabled,start,0);
    assert(enabled.samples==1 && enabled.totalNs==5000 && enabled.maxNs==5000 && !reports);
    start=loriePerfBegin(&enabled); tick+=7000; loriePerfEnd(&enabled,start,1);
    assert(enabled.samples==2 && enabled.errors==1 && enabled.totalNs==12000 && enabled.maxNs==7000);
    start=loriePerfBegin(&enabled); tick+=2000000000; loriePerfEnd(&enabled,start,0);
    assert(reports==1 && !enabled.samples && !enabled.errors && !enabled.totalNs);
    puts("Vortek opt-in/aggregate timing tests: PASS");
}
