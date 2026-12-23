#ifndef VORTEK_BC_CODEC_H
#define VORTEK_BC_CODEC_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>
#include <vulkan/vulkan.h>

typedef struct BCFormat {
    VkFormat target;
    uint8_t blockBytes, pixelBytes, codec;
    bool isSigned, opaque;
} BCFormat;

/* This is also the single source of truth for image/query/view substitutions. */
bool BCFormat_get(VkFormat format, BCFormat* info);
bool BCFormat_layout(VkFormat format, const VkBufferImageCopy* region,
                     size_t* sourceBytes, size_t* decodedBytes);
/* src starts at region.bufferOffset. Output is tightly packed; offsets/mip/layer
 * select the destination subresource, not padding in the decoded buffer. */
bool BCCodec_decode(VkFormat format, const VkBufferImageCopy* region,
                    const void* src, size_t srcSize, void* dst, size_t dstSize);

#endif
