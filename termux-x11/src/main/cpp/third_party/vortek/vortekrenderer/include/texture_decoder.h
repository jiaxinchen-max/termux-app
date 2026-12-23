#ifndef VORTEK_TEXTURE_DECODER_H
#define VORTEK_TEXTURE_DECODER_H

#include "vortek.h"
#include "bc_codec.h"

typedef struct TextureDecoder_Image {
    VkImage image;
    VkFormat format;
    VkExtent3D extent;
    uint32_t mipLevels, layers;
    VkBuffer shadow;
    VkDeviceMemory shadowMemory;
} TextureDecoder_Image;

typedef struct TextureDecoder_BoundBuffer {
    int fd; /* owned duplicate: jobs never retain a ResourceMemory pointer */
    VkDeviceSize memoryOffset, allocationSize;
} TextureDecoder_BoundBuffer;

typedef struct TextureDecoder_Buffer {
    VkBuffer buffer;
    VkDeviceMemory memory;
    void* mapping;
    VkDeviceSize size;
} TextureDecoder_Buffer;

typedef struct TextureDecoder_Job TextureDecoder_Job;
typedef struct TextureDecoder_Command TextureDecoder_Command;

typedef struct TextureDecoder {
    SparseArray64 images, boundBuffers, commandPools, commands, storageBuffers;
    VkPhysicalDevice physicalDevice;
    VkDevice device;
    VkContext* context;
    uint32_t deviceSupportedFormats;
    uint32_t queueFamilyCount;
    VkQueueFlags* queueFlags;
    VkPhysicalDeviceMemoryProperties memoryProperties;
    VkPhysicalDeviceProperties properties;
    VkDescriptorSetLayout setLayout;
    VkPipelineLayout pipelineLayout;
    VkPipeline pipelines[2];
    TextureDecoder_Buffer luts[2];
    bool loggedCPU[16], loggedGPU[16];
} TextureDecoder;

TextureDecoder* TextureDecoder_create(VkContext*, VkPhysicalDevice, VkDevice, VkPhysicalDeviceFeatures*);
void TextureDecoder_destroy(TextureDecoder*);
VkResult TextureDecoder_prepareSubmit(TextureDecoder*, uint32_t, const VkSubmitInfo*);
VkResult TextureDecoder_prepareSubmit2(TextureDecoder*, uint32_t, const VkSubmitInfo2*);
void TextureDecoder_copyBufferToImage(TextureDecoder*, VkCommandBuffer, VkBuffer, VkImage, VkImageLayout, uint32_t, const VkBufferImageCopy*);
void TextureDecoder_copyBufferToImage2(TextureDecoder*, VkCommandBuffer, VkBuffer, VkImage, VkImageLayout, const VkCopyBufferToImageInfo2*);
void TextureDecoder_copyImageToBuffer(TextureDecoder*, VkCommandBuffer, VkImage, VkBuffer, uint32_t, const VkBufferImageCopy*);
void TextureDecoder_copyImageToBuffer2(TextureDecoder*, VkCommandBuffer, const VkCopyImageToBufferInfo2*);
void TextureDecoder_copyImage(TextureDecoder*, VkCommandBuffer, VkImage, VkImageLayout, VkImage, VkImageLayout, uint32_t, const VkImageCopy*);
void TextureDecoder_copyImage2(TextureDecoder*, VkCommandBuffer, const VkCopyImageInfo2*);
bool TextureDecoder_containsImage(TextureDecoder*, VkImage);
VkResult TextureDecoder_createImage(TextureDecoder*, VkImageCreateInfo*, VkImage*);
VkResult TextureDecoder_mapView(TextureDecoder*, VkImageViewCreateInfo*);
void TextureDecoder_destroyImage(TextureDecoder*, VkImage);
void TextureDecoder_addBoundBuffer(TextureDecoder*, ResourceMemory*, VkBuffer, VkDeviceSize);
void TextureDecoder_removeBoundBuffer(TextureDecoder*, VkBuffer);
bool TextureDecoder_isFormatSupported(TextureDecoder*, VkFormat);
void TextureDecoder_bufferUsage(TextureDecoder*, VkBuffer, VkBufferUsageFlags);
void TextureDecoder_beginCommand(TextureDecoder*, VkCommandBuffer, VkCommandBufferUsageFlags);
void TextureDecoder_addPool(TextureDecoder*, VkCommandPool, uint32_t);
void TextureDecoder_resetPool(TextureDecoder*, VkCommandPool, bool destroy);
void TextureDecoder_addCommand(TextureDecoder*, VkCommandBuffer, const VkCommandBufferAllocateInfo*);
void TextureDecoder_resetCommand(TextureDecoder*, VkCommandBuffer, bool destroy);
void TextureDecoder_computeStateUsed(TextureDecoder*, VkCommandBuffer);
void TextureDecoder_executeCommands(TextureDecoder*, VkCommandBuffer, uint32_t, const VkCommandBuffer*);
/* CPU decoding is only legal for host upload sources, never GPU-generated data. */
void TextureDecoder_gpuWriteBuffer(TextureDecoder*, VkCommandBuffer, VkBuffer);
VkResult TextureDecoder_commandResult(TextureDecoder*, VkCommandBuffer);
bool isCompressedFormat(VkFormat);
void TextureDecoder_formatProperties(VkPhysicalDevice, VkFormat, VkFormatProperties*);
VkResult getCompressedImageFormatProperties(VkPhysicalDevice, VkFormat, VkImageType, VkImageTiling, VkImageUsageFlags, VkImageCreateFlags, VkImageFormatProperties*);
VkResult getCompressedImageFormatProperties2(VkPhysicalDevice, const VkPhysicalDeviceImageFormatInfo2*, VkImageFormatProperties2*);
#endif
