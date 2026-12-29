#pragma once
#include <stdbool.h>
#include <stdint.h>
/* Control-thread owned. Takes fd ownership, including on failure. */
bool lorieExternalWindowsStart(int fd, uint64_t session, int controlFd);
void lorieExternalWindowsStop(void);
