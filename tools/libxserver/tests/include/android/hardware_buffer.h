#pragma once
#include <stdint.h>
typedef struct AHardwareBuffer AHardwareBuffer;
typedef struct { uint32_t width,height,layers,format; uint64_t usage; uint32_t stride,rfu0; uint64_t rfu1; } AHardwareBuffer_Desc;
#define AHARDWAREBUFFER_FORMAT_R8G8B8A8_UNORM 1
#define AHARDWAREBUFFER_FORMAT_B8G8R8A8_UNORM 5
int AHardwareBuffer_recvHandleFromUnixSocket(int,AHardwareBuffer **);
void AHardwareBuffer_describe(const AHardwareBuffer *,AHardwareBuffer_Desc *);
void AHardwareBuffer_release(AHardwareBuffer *);
