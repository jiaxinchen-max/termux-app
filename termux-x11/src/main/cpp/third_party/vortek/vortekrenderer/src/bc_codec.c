#include "bc_codec.h"
#include <limits.h>
#include <pthread.h>
#include <string.h>
#include "../../ported/bcdec.h"

bool BCFormat_get(VkFormat format, BCFormat* info) {
    BCFormat f = {.target = VK_FORMAT_R8G8B8A8_UNORM, .pixelBytes = 4};
    switch (format) {
        case VK_FORMAT_BC1_RGB_UNORM_BLOCK: f.opaque = true; /* fall through */
        case VK_FORMAT_BC1_RGBA_UNORM_BLOCK: f.codec = 1; break;
        case VK_FORMAT_BC1_RGB_SRGB_BLOCK: f.opaque = true; /* fall through */
        case VK_FORMAT_BC1_RGBA_SRGB_BLOCK: f.codec = 1; f.target = VK_FORMAT_R8G8B8A8_SRGB; break;
        case VK_FORMAT_BC2_UNORM_BLOCK: f.codec = 2; break;
        case VK_FORMAT_BC2_SRGB_BLOCK: f.codec = 2; f.target = VK_FORMAT_R8G8B8A8_SRGB; break;
        case VK_FORMAT_BC3_UNORM_BLOCK: f.codec = 3; break;
        case VK_FORMAT_BC3_SRGB_BLOCK: f.codec = 3; f.target = VK_FORMAT_R8G8B8A8_SRGB; break;
        case VK_FORMAT_BC4_UNORM_BLOCK: f.codec = 4; break;
        case VK_FORMAT_BC4_SNORM_BLOCK: f.codec = 4; f.isSigned = true; f.target = VK_FORMAT_R8G8B8A8_SNORM; break;
        case VK_FORMAT_BC5_UNORM_BLOCK: f.codec = 5; break;
        case VK_FORMAT_BC5_SNORM_BLOCK: f.codec = 5; f.isSigned = true; f.target = VK_FORMAT_R8G8B8A8_SNORM; break;
        case VK_FORMAT_BC6H_UFLOAT_BLOCK: f.codec = 6; f.target = VK_FORMAT_R16G16B16A16_SFLOAT; f.pixelBytes = 8; break;
        case VK_FORMAT_BC6H_SFLOAT_BLOCK: f.codec = 6; f.target = VK_FORMAT_R16G16B16A16_SFLOAT; f.pixelBytes = 8; f.isSigned = true; break;
        case VK_FORMAT_BC7_UNORM_BLOCK: f.codec = 7; break;
        case VK_FORMAT_BC7_SRGB_BLOCK: f.codec = 7; f.target = VK_FORMAT_R8G8B8A8_SRGB; break;
        default: return false;
    }
    f.blockBytes = (f.codec == 1 || f.codec == 4) ? 8 : 16;
    if (info) *info = f;
    return true;
}

static bool multiply(size_t a, size_t b, size_t* out) {
    if (b && a > SIZE_MAX / b) return false;
    *out = a * b;
    return true;
}

bool BCFormat_layout(VkFormat format, const VkBufferImageCopy* r, size_t* sourceBytes, size_t* decodedBytes) {
    BCFormat f;
    if (!r || !BCFormat_get(format, &f)) return false;
    size_t w = r->imageExtent.width, h = r->imageExtent.height, d = r->imageExtent.depth;
    size_t layers = r->imageSubresource.layerCount;
    if (!w || !h || !d || !layers || (layers > 1 && d > 1)) return false;
    size_t row = r->bufferRowLength ? r->bufferRowLength : w;
    size_t height = r->bufferImageHeight ? r->bufferImageHeight : h;
    if (row > SIZE_MAX - 3 || height > SIZE_MAX - 3 || row < w || height < h ||
        (r->bufferRowLength && row % 4) || (r->bufferImageHeight && height % 4)) return false;
    size_t rowBytes, sliceBytes, slices, end, decoded;
    if (!multiply((row + 3) / 4, f.blockBytes, &rowBytes) ||
        !multiply(rowBytes, (height + 3) / 4, &sliceBytes) ||
        !multiply(layers, d, &slices) ||
        !multiply(sliceBytes, slices - 1, &end)) return false;
    size_t lastRows, lastRow;
    if (!multiply((h - 1) / 4, rowBytes, &lastRows) ||
        !multiply((w + 3) / 4, f.blockBytes, &lastRow) ||
        SIZE_MAX - end < lastRows || SIZE_MAX - end - lastRows < lastRow) return false;
    *sourceBytes = end + lastRows + lastRow;
    if (!multiply(w, h, &decoded) || !multiply(decoded, slices, &decoded) ||
        !multiply(decoded, f.pixelBytes, &decoded)) return false;
    *decodedBytes = decoded;
    return true;
}

static bool decodeSerial(VkFormat format, const VkBufferImageCopy* r,
                    const void* src, size_t srcSize, void* dst, size_t dstSize) {
    BCFormat f;
    size_t sourceBytes, decodedBytes;
    if (!BCFormat_get(format, &f) || !BCFormat_layout(format, r, &sourceBytes, &decodedBytes) ||
        !src || !dst || srcSize < sourceBytes || dstSize < decodedBytes) return false;
    size_t w = r->imageExtent.width, h = r->imageExtent.height;
    size_t row = r->bufferRowLength ? r->bufferRowLength : w;
    size_t height = r->bufferImageHeight ? r->bufferImageHeight : h;
    size_t srcRow = ((row + 3) / 4) * f.blockBytes;
    size_t srcSlice = srcRow * ((height + 3) / 4);
    size_t slices = (size_t)r->imageExtent.depth * r->imageSubresource.layerCount;
    for (size_t z = 0; z < slices; z++) {
        for (size_t y = 0; y < h; y += 4) for (size_t x = 0; x < w; x += 4) {
            /* bcdec reads uint64_t; copy avoids undefined unaligned reads. */
            uint64_t input[2] = {0};
            uint8_t block[128] = {0};
            uint16_t hdr[48] = {0};
            uint8_t channels[32] = {0};
            memcpy(input, (const uint8_t*)src + z * srcSlice + (y / 4) * srcRow + (x / 4) * f.blockBytes, f.blockBytes);
            switch (f.codec) {
                case 1: bcdec_bc1(input, block, 16); break;
                case 2: bcdec_bc2(input, block, 16); break;
                case 3: bcdec_bc3(input, block, 16); break;
                case 4: bcdec_bc4(input, channels, 4, f.isSigned); break;
                case 5: bcdec_bc5(input, channels, 8, f.isSigned); break;
                case 6: bcdec_bc6h_half(input, hdr, 12, f.isSigned); break;
                case 7: bcdec_bc7(input, block, 16); break;
            }
            for (size_t py = 0; py < 4 && y + py < h; py++) {
                for (size_t px = 0; px < 4 && x + px < w; px++) {
                    size_t i = py * 4 + px;
                    uint8_t* out = (uint8_t*)dst + ((z * h + y + py) * w + x + px) * f.pixelBytes;
                    if (f.codec == 6) {
                        uint16_t rgba[4] = {hdr[i * 3], hdr[i * 3 + 1], hdr[i * 3 + 2], 0x3c00};
                        memcpy(out, rgba, 8);
                    } else if (f.codec == 4 || f.codec == 5) {
                        out[0] = channels[i * (f.codec == 4 ? 1 : 2)];
                        out[1] = f.codec == 5 ? channels[i * 2 + 1] : 0;
                        out[2] = 0;
                        out[3] = f.isSigned ? 127 : 255;
                    } else {
                        memcpy(out, block + i * 4, 4);
                        if (f.opaque) out[3] = 255;
                    }
                }
            }
        }
    }
    return true;
}

/* Large host uploads retain parallel CPU decoding. Use bounded, joined workers
 * rather than the renderer pool, whose unrelated timeline waiters may block.
 * Each stripe writes disjoint, block-aligned rows; no Vulkan work runs here. */
typedef struct DecodeStripe {
    VkFormat format;
    VkBufferImageCopy region;
    const uint8_t* src;
    uint8_t* dst;
    size_t sourceSize, outputSize, sourceSlice, outputSlice, slices;
    bool ok;
} DecodeStripe;

static void* decodeStripe(void* argument) {
    DecodeStripe* stripe = argument;
    stripe->ok = true;
    for (size_t i = 0; i < stripe->slices && stripe->ok; i++) {
        stripe->ok = decodeSerial(stripe->format, &stripe->region,
            stripe->src + i * stripe->sourceSlice, stripe->sourceSize - i * stripe->sourceSlice,
            stripe->dst + i * stripe->outputSlice, stripe->outputSize - i * stripe->outputSlice);
    }
    return NULL;
}

bool BCCodec_decode(VkFormat format, const VkBufferImageCopy* r,
                    const void* src, size_t srcSize, void* dst, size_t dstSize) {
    BCFormat f;
    size_t sourceBytes, outputBytes;
    if (!BCFormat_get(format, &f) || !BCFormat_layout(format, r, &sourceBytes, &outputBytes) ||
        !src || !dst || srcSize < sourceBytes || dstSize < outputBytes) return false;
    if (outputBytes < 1024 * 1024 || r->imageExtent.height < 16)
        return decodeSerial(format, r, src, srcSize, dst, dstSize);
    size_t row = r->bufferRowLength ? r->bufferRowLength : r->imageExtent.width;
    size_t imageHeight = r->bufferImageHeight ? r->bufferImageHeight : r->imageExtent.height;
    size_t sourceRow = (row + 3) / 4 * f.blockBytes;
    size_t sourceSlice = sourceRow * ((imageHeight + 3) / 4);
    size_t outputRow = (size_t)r->imageExtent.width * f.pixelBytes;
    size_t outputSlice = outputRow * r->imageExtent.height;
    size_t rows = ((size_t)r->imageExtent.height + 3) / 4;
    DecodeStripe stripes[4];
    pthread_t threads[3];
    bool started[3];
    for (size_t i = 0; i < 4; i++) {
        size_t first = rows * i / 4 * 4;
        size_t last = rows * (i + 1) / 4 * 4;
        if (last > r->imageExtent.height) last = r->imageExtent.height;
        stripes[i] = (DecodeStripe){.format = format, .region = *r,
            .src = (const uint8_t*)src + first / 4 * sourceRow,
            .dst = (uint8_t*)dst + first * outputRow,
            .sourceSize = srcSize - first / 4 * sourceRow, .outputSize = dstSize - first * outputRow,
            .sourceSlice = sourceSlice, .outputSlice = outputSlice,
            .slices = (size_t)r->imageExtent.depth * r->imageSubresource.layerCount};
        stripes[i].region.imageExtent.height = last - first;
        stripes[i].region.imageExtent.depth = 1;
        stripes[i].region.imageSubresource.layerCount = 1;
        if (i < 3) {
            started[i] = pthread_create(&threads[i], NULL, decodeStripe, &stripes[i]) == 0;
            if (!started[i]) decodeStripe(&stripes[i]);
        } else decodeStripe(&stripes[i]);
    }
    for (size_t i = 0; i < 3; i++) if (started[i]) pthread_join(threads[i], NULL);
    return stripes[0].ok && stripes[1].ok && stripes[2].ok && stripes[3].ok;
}
