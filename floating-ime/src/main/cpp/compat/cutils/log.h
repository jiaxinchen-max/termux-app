#pragma once
// AOSP's decoder only uses this private header for optional performance logging.
// Keep that logging disabled on both NDK and host builds; no input reaches logs.
#define ALOGD(...) ((void)0)
