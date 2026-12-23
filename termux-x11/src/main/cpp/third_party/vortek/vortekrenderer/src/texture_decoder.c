#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <limits.h>
#include "texture_decoder.h"
#include "vulkan_helper.h"
#include "../../ported/bc_luts.h"
#include "../../ported/bc_shaders.h"

/* Staging belongs to a recorded command buffer. Copies stay exactly where the
 * application recorded them, after its layout transitions and semaphore waits.
 * Reset/free destroys staging only when Vulkan permits freeing that command. */
struct TextureDecoder_Job {
    struct TextureDecoder_Job* next;
    TextureDecoder_Buffer input, output, parameters;
    VkDescriptorPool descriptorPool;
    VkBuffer source;
    int fd;
    VkDeviceSize sourceOffset, allocationSize;
    VkFormat format;
    VkBufferImageCopy region;
    size_t sourceBytes, outputBytes;
    bool gpu, decoded;
    void* cachedSource;
};

struct TextureDecoder_Command {
    VkCommandPool pool;
    VkCommandBufferLevel level;
    VkQueueFlags queueFlags;
    uint32_t computeStateUsed;
    bool simultaneous;
    VkResult error;
    TextureDecoder_Job* jobs;
    ArrayList secondary;
    ArrayList gpuWrites;
};

static TextureDecoder_Command* command(TextureDecoder* d, VkCommandBuffer cb) {
    return SparseArray64_get(&d->commands, (int64_t)cb);
}

static void destroyBuffer(TextureDecoder* d, TextureDecoder_Buffer* b) {
    if (b->mapping) vulkanWrapper.vkUnmapMemory(d->device, b->memory);
    if (b->buffer) vulkanWrapper.vkDestroyBuffer(d->device, b->buffer, NULL);
    if (b->memory) vulkanWrapper.vkFreeMemory(d->device, b->memory, NULL);
    memset(b, 0, sizeof(*b));
}

static VkResult createBuffer(TextureDecoder* d, TextureDecoder_Buffer* b,
                              size_t size, VkBufferUsageFlags usage, bool host) {
    const char* stage = "buffer-create";
    uint32_t type = UINT32_MAX;
    VkBufferCreateInfo ci = {.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO,
        .size = size, .usage = usage, .sharingMode = VK_SHARING_MODE_EXCLUSIVE};
    uint32_t families[d->queueFamilyCount ? d->queueFamilyCount : 1];
    if (!host && usage == (VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT) && d->queueFamilyCount > 1) {
        for(uint32_t i=0;i<d->queueFamilyCount;i++)families[i]=i;
        ci.sharingMode=VK_SHARING_MODE_CONCURRENT;ci.queueFamilyIndexCount=d->queueFamilyCount;ci.pQueueFamilyIndices=families;
    }
    VkResult result = vulkanWrapper.vkCreateBuffer(d->device, &ci, NULL, &b->buffer);
    if (result != VK_SUCCESS) goto fail;
    VkMemoryRequirements req;
    vulkanWrapper.vkGetBufferMemoryRequirements(d->device, b->buffer, &req);
    VkMemoryPropertyFlags required = host ? VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT : 0;
    stage = "buffer-memory-type";
    for (uint32_t i = 0; i < d->memoryProperties.memoryTypeCount; i++) {
        if ((req.memoryTypeBits & (1u << i)) &&
            (d->memoryProperties.memoryTypes[i].propertyFlags & required) == required) {
            type = i;
            if (host || (d->memoryProperties.memoryTypes[i].propertyFlags & VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT)) break;
        }
    }
    if (type == UINT32_MAX) { result = VK_ERROR_FEATURE_NOT_PRESENT; goto fail; }
    VkMemoryAllocateInfo ai = {.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize = req.size, .memoryTypeIndex = type};
    stage = "buffer-allocate";
    result = vulkanWrapper.vkAllocateMemory(d->device, &ai, NULL, &b->memory);
    if (result != VK_SUCCESS) goto fail;
    stage = "buffer-bind";
    result = vulkanWrapper.vkBindBufferMemory(d->device, b->buffer, b->memory, 0);
    if (result != VK_SUCCESS) goto fail;
    if (host) {
        stage = "buffer-map";
        result = vulkanWrapper.vkMapMemory(d->device, b->memory, 0, VK_WHOLE_SIZE, 0, &b->mapping);
        if (result != VK_SUCCESS) goto fail;
    }
    b->size = size;
    return VK_SUCCESS;
fail:
    if (d->failureLogs < 16) {
        d->failureLogs++;
        println("Vortek: BC buffer failed stage=%s result=%d bytes=%llu host=%d memory_type=%u",
            stage, result, (unsigned long long)size, host, type);
    }
    destroyBuffer(d, b);
    return result;
}

static void logUploadFailure(TextureDecoder* d, TextureDecoder_Command* c,
                             TextureDecoder_Job* j, const char* stage, VkResult result) {
    if (d->failureLogs >= 16) return;
    d->failureLogs++;
    println("Vortek: BC upload failed stage=%s result=%d format=%d decoder=%s queue_flags=0x%x level=%d simultaneous=%d compute_used=%d compute_reasons=0x%x offset=%llu source_bytes=%llu output_bytes=%llu",
        stage, result, j->format, j->gpu ? "GPU" : "CPU", c->queueFlags, c->level,
        c->simultaneous, !!c->computeStateUsed, c->computeStateUsed, (unsigned long long)j->region.bufferOffset,
        (unsigned long long)j->sourceBytes, (unsigned long long)j->outputBytes);
}

static VkDeviceSize mipOffset(const TextureDecoder_Image* image, uint32_t level) {
    BCFormat f;
    BCFormat_get(image->format, &f);
    VkDeviceSize offset = 0;
    for (uint32_t m = 0; m < level; m++) {
        VkDeviceSize w = MAX(1u, image->extent.width >> m);
        VkDeviceSize h = MAX(1u, image->extent.height >> m);
        VkDeviceSize z = MAX(1u, image->extent.depth >> m);
        VkDeviceSize size = ((w + 3) / 4) * ((h + 3) / 4);
        VkDeviceSize factors[] = {z, image->layers, f.blockBytes};
        for (size_t i = 0; i < 3; i++) {
            if (factors[i] && size > UINT64_MAX / factors[i]) return VK_WHOLE_SIZE;
            size *= factors[i];
        }
        if (offset > UINT64_MAX - size) return VK_WHOLE_SIZE;
        offset += size;
    }
    return offset;
}

static void commandError(TextureDecoder* d, VkCommandBuffer cb, VkResult error) {
    TextureDecoder_Command* c = command(d, cb);
    if (c && c->error == VK_SUCCESS) c->error = error;
    else if (!c) d->context->status = error;
}

static void shadowBarrier(VkCommandBuffer cb, VkBuffer buffer) {
    VkBufferMemoryBarrier b = {.sType = VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER,
        .srcAccessMask = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
        .dstAccessMask = VK_ACCESS_TRANSFER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT,
        .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
        .buffer = buffer, .size = VK_WHOLE_SIZE};
    vulkanWrapper.vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TRANSFER_BIT,
        VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 1, &b, 0, NULL);
}

static bool validRegion(const TextureDecoder_Image* image, const VkImageSubresourceLayers* sub,
                         VkOffset3D offset, VkExtent3D extent) {
    if (sub->aspectMask != VK_IMAGE_ASPECT_COLOR_BIT || sub->mipLevel >= image->mipLevels ||
        !sub->layerCount || sub->baseArrayLayer >= image->layers ||
        sub->layerCount > image->layers - sub->baseArrayLayer ||
        offset.x < 0 || offset.y < 0 || offset.z < 0 || offset.x % 4 || offset.y % 4 ||
        !extent.width || !extent.height || !extent.depth) return false;
    uint32_t w = MAX(1u, image->extent.width >> sub->mipLevel);
    uint32_t h = MAX(1u, image->extent.height >> sub->mipLevel);
    uint32_t z = MAX(1u, image->extent.depth >> sub->mipLevel);
    return (uint32_t)offset.x < w && extent.width <= w - offset.x &&
        (uint32_t)offset.y < h && extent.height <= h - offset.y &&
        (uint32_t)offset.z < z && extent.depth <= z - offset.z &&
        (!(extent.width % 4) || offset.x + extent.width == w) &&
        (!(extent.height % 4) || offset.y + extent.height == h);
}

/* Preserve encoded blocks for readback: the app's buffer is sized for BC,
 * not the much larger decoded pixels. Each shadow access carries its own
 * transfer dependency; application image-only barriers do not cover buffers. */
static void copyShadow(VkCommandBuffer cb, const TextureDecoder_Image* image,
                        VkBuffer buffer, const VkBufferImageCopy* r, bool toImage) {
    BCFormat f;
    BCFormat_get(image->format, &f);
    uint32_t m = r->imageSubresource.mipLevel;
    VkDeviceSize row = (((VkDeviceSize)MAX(1u, image->extent.width >> m) + 3) / 4) * f.blockBytes;
    VkDeviceSize height = ((VkDeviceSize)MAX(1u, image->extent.height >> m) + 3) / 4;
    VkDeviceSize depth = MAX(1u, image->extent.depth >> m);
    VkDeviceSize bufferRow = ((VkDeviceSize)(r->bufferRowLength ? r->bufferRowLength : r->imageExtent.width) + 3) / 4 * f.blockBytes;
    VkDeviceSize bufferHeight = ((VkDeviceSize)(r->bufferImageHeight ? r->bufferImageHeight : r->imageExtent.height) + 3) / 4;
    VkDeviceSize bytes = ((VkDeviceSize)r->imageExtent.width + 3) / 4 * f.blockBytes;
    VkDeviceSize rows = ((VkDeviceSize)r->imageExtent.height + 3) / 4;
    VkDeviceSize start = mipOffset(image, m) + (r->imageOffset.y / 4) * row + (r->imageOffset.x / 4) * f.blockBytes;
    shadowBarrier(cb, image->shadow);
    for (uint32_t l = 0; l < r->imageSubresource.layerCount; l++) {
        for (uint32_t z = 0; z < r->imageExtent.depth; z++) {
            for (VkDeviceSize y = 0; y < rows; y++) {
                VkDeviceSize encoded = start + (((VkDeviceSize)r->imageSubresource.baseArrayLayer + l) * depth + r->imageOffset.z + z) * row * height + y * row;
                VkDeviceSize external = r->bufferOffset + (((VkDeviceSize)l * r->imageExtent.depth + z) * bufferHeight + y) * bufferRow;
                VkBufferCopy copy = {.srcOffset = toImage ? external : encoded,
                    .dstOffset = toImage ? encoded : external, .size = bytes};
                vulkanWrapper.vkCmdCopyBuffer(cb, toImage ? buffer : image->shadow,
                    toImage ? image->shadow : buffer, 1, &copy);
            }
        }
    }
}

void TextureDecoder_copyImageToBuffer(TextureDecoder* d, VkCommandBuffer cb, VkImage src,
                                      VkBuffer dst, uint32_t count, const VkBufferImageCopy* regions) {
    TextureDecoder_Image* image = SparseArray64_get(&d->images, (int64_t)src);
    if (!image) { commandError(d, cb, VK_ERROR_FORMAT_NOT_SUPPORTED); return; }
    for (uint32_t i = 0; i < count; i++) {
        size_t bytes, decoded;
        if (!validRegion(image, &regions[i].imageSubresource, regions[i].imageOffset, regions[i].imageExtent) ||
            !BCFormat_layout(image->format, &regions[i], &bytes, &decoded)) {
            commandError(d, cb, VK_ERROR_FORMAT_NOT_SUPPORTED); return;
        }
        copyShadow(cb, image, dst, &regions[i], false);
    }
    TextureDecoder_gpuWriteBuffer(d, cb, dst);
}

void TextureDecoder_copyImageToBuffer2(TextureDecoder* d, VkCommandBuffer cb,
                                       const VkCopyImageToBufferInfo2* info) {
    if (info->pNext) { commandError(d, cb, VK_ERROR_FEATURE_NOT_PRESENT); return; }
    for (uint32_t i = 0; i < info->regionCount; i++) {
        const VkBufferImageCopy2* r = &info->pRegions[i];
        if (r->pNext) { commandError(d, cb, VK_ERROR_FEATURE_NOT_PRESENT); return; }
        VkBufferImageCopy copy = {.bufferOffset = r->bufferOffset, .bufferRowLength = r->bufferRowLength,
            .bufferImageHeight = r->bufferImageHeight, .imageSubresource = r->imageSubresource,
            .imageOffset = r->imageOffset, .imageExtent = r->imageExtent};
        TextureDecoder_copyImageToBuffer(d, cb, info->srcImage, info->dstBuffer, 1, &copy);
    }
}

void TextureDecoder_copyImage(TextureDecoder* d, VkCommandBuffer cb, VkImage src, VkImageLayout srcLayout,
                              VkImage dst, VkImageLayout dstLayout, uint32_t count, const VkImageCopy* regions) {
    TextureDecoder_Image* a = SparseArray64_get(&d->images, (int64_t)src);
    TextureDecoder_Image* b = SparseArray64_get(&d->images, (int64_t)dst);
    BCFormat fa, fb;
    if (!a || !b || !BCFormat_get(a->format, &fa) || !BCFormat_get(b->format, &fb) ||
        fa.codec != fb.codec || fa.opaque != fb.opaque || fa.isSigned != fb.isSigned) {
        commandError(d, cb, VK_ERROR_FORMAT_NOT_SUPPORTED); return;
    }
    for (uint32_t i = 0; i < count; i++) {
        const VkImageCopy* r = &regions[i];
        if (!validRegion(a, &r->srcSubresource, r->srcOffset, r->extent) ||
            !validRegion(b, &r->dstSubresource, r->dstOffset, r->extent) ||
            r->srcSubresource.layerCount != r->dstSubresource.layerCount) {
            commandError(d, cb, VK_ERROR_FORMAT_NOT_SUPPORTED); return;
        }
        VkDeviceSize ar = (((VkDeviceSize)MAX(1u, a->extent.width >> r->srcSubresource.mipLevel) + 3) / 4) * fa.blockBytes;
        VkDeviceSize br = (((VkDeviceSize)MAX(1u, b->extent.width >> r->dstSubresource.mipLevel) + 3) / 4) * fb.blockBytes;
        VkDeviceSize ah = ((VkDeviceSize)MAX(1u, a->extent.height >> r->srcSubresource.mipLevel) + 3) / 4;
        VkDeviceSize bh = ((VkDeviceSize)MAX(1u, b->extent.height >> r->dstSubresource.mipLevel) + 3) / 4;
        VkDeviceSize ad = MAX(1u, a->extent.depth >> r->srcSubresource.mipLevel);
        VkDeviceSize bd = MAX(1u, b->extent.depth >> r->dstSubresource.mipLevel);
        shadowBarrier(cb, a->shadow);
        shadowBarrier(cb, b->shadow);
        for (uint32_t l = 0; l < r->srcSubresource.layerCount; l++) {
            for (uint32_t z = 0; z < r->extent.depth; z++) {
                for (uint32_t y = 0; y < (r->extent.height + 3) / 4; y++) {
                    VkBufferCopy copy = {
                        .srcOffset = mipOffset(a, r->srcSubresource.mipLevel) + ((((VkDeviceSize)r->srcSubresource.baseArrayLayer + l) * ad + r->srcOffset.z + z) * ah + r->srcOffset.y / 4 + y) * ar + (r->srcOffset.x / 4) * fa.blockBytes,
                        .dstOffset = mipOffset(b, r->dstSubresource.mipLevel) + ((((VkDeviceSize)r->dstSubresource.baseArrayLayer + l) * bd + r->dstOffset.z + z) * bh + r->dstOffset.y / 4 + y) * br + (r->dstOffset.x / 4) * fb.blockBytes,
                        .size = ((VkDeviceSize)r->extent.width + 3) / 4 * fa.blockBytes};
                    vulkanWrapper.vkCmdCopyBuffer(cb, a->shadow, b->shadow, 1, &copy);
                }
            }
        }
    }
    vulkanWrapper.vkCmdCopyImage(cb, src, srcLayout, dst, dstLayout, count, regions);
}

void TextureDecoder_copyImage2(TextureDecoder* d, VkCommandBuffer cb, const VkCopyImageInfo2* info) {
    if (info->pNext) { commandError(d, cb, VK_ERROR_FEATURE_NOT_PRESENT); return; }
    for (uint32_t i = 0; i < info->regionCount; i++) {
        const VkImageCopy2* r = &info->pRegions[i];
        if (r->pNext) { commandError(d, cb, VK_ERROR_FEATURE_NOT_PRESENT); return; }
        VkImageCopy copy = {.srcSubresource = r->srcSubresource, .srcOffset = r->srcOffset,
            .dstSubresource = r->dstSubresource, .dstOffset = r->dstOffset, .extent = r->extent};
        TextureDecoder_copyImage(d, cb, info->srcImage, info->srcImageLayout,
            info->dstImage, info->dstImageLayout, 1, &copy);
    }
}

static void destroyJob(TextureDecoder* d, TextureDecoder_Job* j) {
    if (j->descriptorPool) vulkanWrapper.vkDestroyDescriptorPool(d->device, j->descriptorPool, NULL);
    destroyBuffer(d, &j->input);
    destroyBuffer(d, &j->output);
    destroyBuffer(d, &j->parameters);
    if (j->fd >= 0) close(j->fd);
    free(j->cachedSource);
    free(j);
}

static void clearCommand(TextureDecoder* d, TextureDecoder_Command* c) {
    while (c->jobs) {
        TextureDecoder_Job* next = c->jobs->next;
        destroyJob(d, c->jobs);
        c->jobs = next;
    }
    free(c->secondary.elements);
    free(c->gpuWrites.elements);
    c->secondary = (ArrayList){0};
    c->gpuWrites = (ArrayList){0};
    c->computeStateUsed = false;
    c->error = VK_SUCCESS;
}

void TextureDecoder_bufferUsage(TextureDecoder* d, VkBuffer buffer, VkBufferUsageFlags usage) {
    if (usage & VK_BUFFER_USAGE_STORAGE_BUFFER_BIT) SparseArray64_put(&d->storageBuffers,(int64_t)buffer,(void*)1);
    else SparseArray64_remove(&d->storageBuffers,(int64_t)buffer);
}
void TextureDecoder_beginCommand(TextureDecoder* d, VkCommandBuffer cb, VkCommandBufferUsageFlags flags) {
    TextureDecoder_resetCommand(d,cb,false);
    TextureDecoder_Command* c=command(d,cb);
    if(c)c->simultaneous=(flags & VK_COMMAND_BUFFER_USAGE_SIMULTANEOUS_USE_BIT)!=0;
}

void TextureDecoder_addPool(TextureDecoder* d, VkCommandPool pool, uint32_t family) {
    /* Store a nonzero value, including for an invalid family. */
    VkQueueFlags flags = family < d->queueFamilyCount ? d->queueFlags[family] : 0;
    SparseArray64_put(&d->commandPools, (int64_t)pool, (void*)(uintptr_t)(flags + 1));
}

void TextureDecoder_addCommand(TextureDecoder* d, VkCommandBuffer cb, const VkCommandBufferAllocateInfo* ai) {
    TextureDecoder_Command* c = calloc(1, sizeof(*c));
    if (!c) { d->context->status = VK_ERROR_OUT_OF_HOST_MEMORY; return; }
    c->pool = ai->commandPool;
    c->level = ai->level;
    uintptr_t entry = (uintptr_t)SparseArray64_get(&d->commandPools, (int64_t)ai->commandPool);
    c->queueFlags = entry ? entry - 1 : 0;
    SparseArray64_put(&d->commands, (int64_t)cb, c);
}

void TextureDecoder_resetCommand(TextureDecoder* d, VkCommandBuffer cb, bool destroy) {
    TextureDecoder_Command* c = command(d, cb);
    if (!c) return;
    clearCommand(d, c);
    if (destroy) { SparseArray64_remove(&d->commands, (int64_t)cb); free(c); }
}

void TextureDecoder_resetPool(TextureDecoder* d, VkCommandPool pool, bool destroy) {
    for (int i = d->commands.size - 1; i >= 0; i--) {
        TextureDecoder_Command* c = d->commands.entries[i].value;
        if (c->pool == pool) TextureDecoder_resetCommand(d, (VkCommandBuffer)d->commands.entries[i].key, destroy);
    }
    if (destroy) SparseArray64_remove(&d->commandPools, (int64_t)pool);
}

void TextureDecoder_computeStateUsed(TextureDecoder* d, VkCommandBuffer cb, TextureDecoder_ComputeState reason) {
    TextureDecoder_Command* c = command(d, cb);
    if (c) c->computeStateUsed |= reason;
}

void TextureDecoder_gpuWriteBuffer(TextureDecoder* d, VkCommandBuffer cb, VkBuffer buffer) {
    TextureDecoder_Command* c = command(d, cb);
    if (c && ArrayList_indexOf(&c->gpuWrites, (void*)buffer) < 0) ArrayList_add(&c->gpuWrites, (void*)buffer);
}

void TextureDecoder_executeCommands(TextureDecoder* d, VkCommandBuffer cb, uint32_t count, const VkCommandBuffer* secondary) {
    TextureDecoder_Command* c = command(d, cb);
    if (!c) return;
    /* ExecuteCommands invalidates primary state; secondary bindings are not
     * inherited. Later application compute calls will mark fresh state again.
     * Keep secondary jobs/errors below, independently of binding validity. */
    if (count) c->computeStateUsed = 0;
    for (uint32_t i = 0; i < count; i++) ArrayList_add(&c->secondary, secondary[i]);
}

VkResult TextureDecoder_commandResult(TextureDecoder* d, VkCommandBuffer cb) {
    TextureDecoder_Command* c = command(d, cb);
    return c ? c->error : VK_SUCCESS;
}

static VkResult initCompute(TextureDecoder* d) {
    VkPhysicalDeviceLimits* l = &d->properties.limits;
    if (l->maxComputeWorkGroupInvocations < 64 ||
        l->maxComputeWorkGroupSize[0] < 8 || l->maxComputeWorkGroupSize[1] < 8) return VK_ERROR_FEATURE_NOT_PRESENT;
    VkDescriptorSetLayoutBinding bindings[] = {
        {.binding=0, .descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, .descriptorCount=1, .stageFlags=VK_SHADER_STAGE_COMPUTE_BIT},
        {.binding=1, .descriptorType=VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, .descriptorCount=1, .stageFlags=VK_SHADER_STAGE_COMPUTE_BIT},
        {.binding=2, .descriptorType=VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, .descriptorCount=1, .stageFlags=VK_SHADER_STAGE_COMPUTE_BIT},
        {.binding=3, .descriptorType=VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, .descriptorCount=1, .stageFlags=VK_SHADER_STAGE_COMPUTE_BIT}};
    VkDescriptorSetLayoutCreateInfo si = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO, .bindingCount=4, .pBindings=bindings};
    VkResult result = vulkanWrapper.vkCreateDescriptorSetLayout(d->device, &si, NULL, &d->setLayout);
    if (result != VK_SUCCESS) return result;
    VkPipelineLayoutCreateInfo li = {.sType=VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO, .setLayoutCount=1, .pSetLayouts=&d->setLayout};
    result = vulkanWrapper.vkCreatePipelineLayout(d->device, &li, NULL, &d->pipelineLayout);
    if (result != VK_SUCCESS) return result;
    for (int i = 0; i < 3; i++) {
        if (i < 2) {
            size_t size = i == 0 ? sizeof(Bc6Constants) : sizeof(Bc7Constants);
            result = createBuffer(d, &d->luts[i], size, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, true);
            if (result != VK_SUCCESS) return result;
            if (i == 0) populate_bc6_decoding_constants(d->luts[i].mapping);
            else populate_bc7_decoding_constants(d->luts[i].mapping);
        }
        VkShaderModuleCreateInfo mi = {.sType=VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO,
            .codeSize=i == 0 ? sizeof(vortek_bc6_spv) : i == 1 ? sizeof(vortek_bc7_spv) : sizeof(vortek_s3tc_spv),
            .pCode=i == 0 ? vortek_bc6_spv : i == 1 ? vortek_bc7_spv : vortek_s3tc_spv};
        VkShaderModule module;
        result = vulkanWrapper.vkCreateShaderModule(d->device, &mi, NULL, &module);
        if (result != VK_SUCCESS) return result;
        VkComputePipelineCreateInfo pi = {.sType=VK_STRUCTURE_TYPE_COMPUTE_PIPELINE_CREATE_INFO, .layout=d->pipelineLayout,
            .stage={.sType=VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO, .stage=VK_SHADER_STAGE_COMPUTE_BIT, .module=module, .pName="main"}};
        result = vulkanWrapper.vkCreateComputePipelines(d->device, VK_NULL_HANDLE, 1, &pi, NULL, &d->pipelines[i]);
        vulkanWrapper.vkDestroyShaderModule(d->device, module, NULL);
        if (result != VK_SUCCESS) return result;
    }
    return VK_SUCCESS;
}

static void destroyCompute(TextureDecoder* d) {
    for (int i = 0; i < 3; i++) {
        if (d->pipelines[i]) vulkanWrapper.vkDestroyPipeline(d->device, d->pipelines[i], NULL);
        d->pipelines[i] = VK_NULL_HANDLE;
        if (i < 2) destroyBuffer(d, &d->luts[i]);
    }
    if (d->pipelineLayout) vulkanWrapper.vkDestroyPipelineLayout(d->device, d->pipelineLayout, NULL);
    if (d->setLayout) vulkanWrapper.vkDestroyDescriptorSetLayout(d->device, d->setLayout, NULL);
    d->pipelineLayout = VK_NULL_HANDLE;
    d->setLayout = VK_NULL_HANDLE;
}

static bool nativeFormat(VkPhysicalDevice physical, VkFormat format) {
    VkFormatProperties p = {0};
    vulkanWrapper.vkGetPhysicalDeviceFormatProperties(physical, format, &p);
    return (p.optimalTilingFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT) != 0;
}

TextureDecoder* TextureDecoder_create(VkContext* context, VkPhysicalDevice physical, VkDevice device, VkPhysicalDeviceFeatures* features) {
    (void)features;
    uint32_t native = 0;
    for (VkFormat f = VK_FORMAT_BC1_RGB_UNORM_BLOCK; f <= VK_FORMAT_BC7_SRGB_BLOCK; f++)
        if (nativeFormat(physical, f)) native |= 1u << (f - VK_FORMAT_BC1_RGB_UNORM_BLOCK);
    if (native == 0xffff) return NULL;
    TextureDecoder* d = calloc(1, sizeof(*d));
    if (!d) { context->status = VK_ERROR_OUT_OF_HOST_MEMORY; return NULL; }
    d->context = context; d->device = device; d->physicalDevice = physical; d->deviceSupportedFormats = native;
    vulkanWrapper.vkGetPhysicalDeviceMemoryProperties(physical, &d->memoryProperties);
    vulkanWrapper.vkGetPhysicalDeviceProperties(physical, &d->properties);
    vulkanWrapper.vkGetPhysicalDeviceQueueFamilyProperties(physical, &d->queueFamilyCount, NULL);
    VkQueueFamilyProperties* queues = calloc(d->queueFamilyCount, sizeof(*queues));
    d->queueFlags = calloc(d->queueFamilyCount, sizeof(*d->queueFlags));
    if (!queues || !d->queueFlags) { free(queues); TextureDecoder_destroy(d); context->status=VK_ERROR_OUT_OF_HOST_MEMORY; return NULL; }
    vulkanWrapper.vkGetPhysicalDeviceQueueFamilyProperties(physical, &d->queueFamilyCount, queues);
    bool compute = false;
    for (uint32_t i = 0; i < d->queueFamilyCount; i++) { d->queueFlags[i] = queues[i].queueFlags; compute |= (queues[i].queueFlags & VK_QUEUE_COMPUTE_BIT) != 0; }
    free(queues);
    VkResult result = compute ? initCompute(d) : VK_ERROR_FEATURE_NOT_PRESENT;
    if (result != VK_SUCCESS) {
        destroyCompute(d);
        println("Vortek: BC compute unavailable at initialization (%d); CPU upload decoder active", result);
    }
    println("Vortek: BC1-7 decoder device=%s native_mask=0x%x BC1-5_compute=%d BC6/7_compute=%d", d->properties.deviceName, native,
        d->pipelines[2] != VK_NULL_HANDLE, d->pipelines[0] != VK_NULL_HANDLE && d->pipelines[1] != VK_NULL_HANDLE);
    return d;
}

void TextureDecoder_destroy(TextureDecoder* d) {
    if (!d) return;
    for (int i=d->commands.size-1; i>=0; i--) TextureDecoder_resetCommand(d, (VkCommandBuffer)d->commands.entries[i].key, true);
    for (int i=0; i<d->boundBuffers.size; i++) {
        TextureDecoder_BoundBuffer* b = d->boundBuffers.entries[i].value;
        if (b->fd >= 0) close(b->fd);
    }
    for(int i=0;i<d->images.size;i++) {
        TextureDecoder_Image* image=d->images.entries[i].value;
        TextureDecoder_Buffer shadow={.buffer=image->shadow,.memory=image->shadowMemory};destroyBuffer(d,&shadow);
    }
    /* Images are owned by the application's device, not decoder staging. */
    SparseArray64_free(&d->images, true);
    SparseArray64_free(&d->boundBuffers, true);
    SparseArray64_free(&d->commands, false);
    SparseArray64_free(&d->storageBuffers, false);
    SparseArray64_free(&d->commandPools, false);
    destroyCompute(d);
    free(d->queueFlags);
    free(d);
}

static VkResult recordCompute(TextureDecoder* d, VkCommandBuffer cb, TextureDecoder_Job* j) {
    int index = j->format <= VK_FORMAT_BC5_SNORM_BLOCK ? 2 : j->format <= VK_FORMAT_BC6H_SFLOAT_BLOCK ? 0 : 1;
    VkResult result = createBuffer(d, &j->input, j->sourceBytes, VK_BUFFER_USAGE_TRANSFER_DST_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT, false);
    if (result != VK_SUCCESS) return result;
    /* Immutable per-job parameters survive resubmission without touching the
     * application's push-constant storage. std140 rounds eleven scalars to 48. */
    result = createBuffer(d, &j->parameters, 48, VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT, true);
    if (result != VK_SUCCESS) return result;
    const VkBufferImageCopy* r = &j->region;
    uint32_t parameters[12] = {j->format, r->bufferRowLength ? r->bufferRowLength : r->imageExtent.width,
        r->bufferImageHeight ? r->bufferImageHeight : r->imageExtent.height, 0, 0, r->imageExtent.width, r->imageExtent.height, j->sourceBytes, 0, 0, 0, 0};
    memcpy(j->parameters.mapping, parameters, sizeof(parameters));
    VkDescriptorPoolSize sizes[] = {{VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, 2}, {VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 2}};
    VkDescriptorPoolCreateInfo poolInfo = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO, .maxSets=1, .poolSizeCount=2, .pPoolSizes=sizes};
    result = vulkanWrapper.vkCreateDescriptorPool(d->device, &poolInfo, NULL, &j->descriptorPool);
    if (result != VK_SUCCESS) return result;
    VkDescriptorSetAllocateInfo ai = {.sType=VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO, .descriptorPool=j->descriptorPool, .descriptorSetCount=1, .pSetLayouts=&d->setLayout};
    VkDescriptorSet set;
    result = vulkanWrapper.vkAllocateDescriptorSets(d->device, &ai, &set);
    if (result != VK_SUCCESS) return result;
    VkDescriptorBufferInfo buffers[] = {{j->input.buffer, 0, j->sourceBytes}, {j->output.buffer, 0, j->outputBytes},
        {0}, {j->parameters.buffer, 0, j->parameters.size}};
    if (index < 2) buffers[2] = (VkDescriptorBufferInfo){d->luts[index].buffer, 0, d->luts[index].size};
    VkWriteDescriptorSet writes[4] = {0};
    for (int i=0; i<4; i++) writes[i] = (VkWriteDescriptorSet){.sType=VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET, .dstSet=set, .dstBinding=i,
        .descriptorCount=1, .descriptorType=i >= 2 ? VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER : VK_DESCRIPTOR_TYPE_STORAGE_BUFFER, .pBufferInfo=&buffers[i]};
    /* BC1-5 has no LUT at binding 2, but still needs parameters at binding 3. */
    if (index == 2) writes[2] = writes[3];
    vulkanWrapper.vkUpdateDescriptorSets(d->device, index < 2 ? 4 : 3, writes, 0, NULL);
    /* Replaying a command must not overwrite staging still read by an earlier
     * execution on this queue. Source image synchronization remains the app's. */
    VkBufferMemoryBarrier reuse[2] = {
        {.sType=VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER, .srcAccessMask=VK_ACCESS_SHADER_READ_BIT, .dstAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,
         .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .buffer=j->input.buffer, .size=VK_WHOLE_SIZE},
        {.sType=VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER, .srcAccessMask=VK_ACCESS_TRANSFER_READ_BIT, .dstAccessMask=VK_ACCESS_SHADER_WRITE_BIT,
         .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .buffer=j->output.buffer, .size=VK_WHOLE_SIZE}};
    vulkanWrapper.vkCmdPipelineBarrier(cb,VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
        VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,0,0,NULL,2,reuse,0,NULL);
    VkBufferCopy copy = {.srcOffset=j->region.bufferOffset, .size=j->sourceBytes};
    vulkanWrapper.vkCmdCopyBuffer(cb, j->source, j->input.buffer, 1, &copy);
    VkBufferMemoryBarrier barrier = {.sType=VK_STRUCTURE_TYPE_BUFFER_MEMORY_BARRIER, .srcAccessMask=VK_ACCESS_TRANSFER_WRITE_BIT,
        .dstAccessMask=VK_ACCESS_SHADER_READ_BIT, .srcQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED,
        .buffer=j->input.buffer, .size=VK_WHOLE_SIZE};
    vulkanWrapper.vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, 0, 0, NULL, 1, &barrier, 0, NULL);
    vulkanWrapper.vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_COMPUTE, d->pipelines[index]);
    vulkanWrapper.vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_COMPUTE, d->pipelineLayout, 0, 1, &set, 0, NULL);
    vulkanWrapper.vkCmdDispatch(cb, (r->imageExtent.width+7)/8, (r->imageExtent.height+7)/8, 1);
    barrier.srcAccessMask=VK_ACCESS_SHADER_WRITE_BIT; barrier.dstAccessMask=VK_ACCESS_TRANSFER_READ_BIT; barrier.buffer=j->output.buffer;
    vulkanWrapper.vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_COMPUTE_SHADER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, 0, NULL, 1, &barrier, 0, NULL);
    return VK_SUCCESS;
}

void TextureDecoder_copyBufferToImage(TextureDecoder* d, VkCommandBuffer cb, VkBuffer src, VkImage dst, VkImageLayout layout, uint32_t count, const VkBufferImageCopy* regions) {
    TextureDecoder_Command* c = command(d, cb);
    TextureDecoder_Image* image = SparseArray64_get(&d->images, (int64_t)dst);
    if (!c || !image) { d->context->status = VK_ERROR_INITIALIZATION_FAILED; return; }
    for (uint32_t i=0; i<count && c->error == VK_SUCCESS; i++) {
        TextureDecoder_Job* j = calloc(1, sizeof(*j));
        if (!j) { c->error=VK_ERROR_OUT_OF_HOST_MEMORY; break; }
        j->fd=-1; j->source=src; j->format=image->format; j->region=regions[i];
        if (!validRegion(image, &j->region.imageSubresource, j->region.imageOffset, j->region.imageExtent) ||
            !BCFormat_layout(j->format, &j->region, &j->sourceBytes, &j->outputBytes)) {
            c->error=VK_ERROR_FORMAT_NOT_SUPPORTED; logUploadFailure(d,c,j,"region-layout",c->error); destroyJob(d,j); break;
        }
        int p = j->format <= VK_FORMAT_BC5_SNORM_BLOCK ? 2 : j->format <= VK_FORMAT_BC6H_SFLOAT_BLOCK ? 0 : 1;
        VkPhysicalDeviceLimits* l=&d->properties.limits;
        j->gpu = d->pipelines[p] &&
            c->level == VK_COMMAND_BUFFER_LEVEL_PRIMARY && !c->simultaneous && (c->queueFlags & VK_QUEUE_COMPUTE_BIT) && !c->computeStateUsed &&
            j->region.imageExtent.depth == 1 && j->region.imageSubresource.layerCount == 1 &&
            j->sourceBytes <= l->maxStorageBufferRange && j->outputBytes <= l->maxStorageBufferRange &&
            (j->region.imageExtent.width+7)/8 <= l->maxComputeWorkGroupCount[0] &&
            (j->region.imageExtent.height+7)/8 <= l->maxComputeWorkGroupCount[1];
        const char* stage = "output-buffer";
        VkResult result = createBuffer(d, &j->output, j->outputBytes,
            VK_BUFFER_USAGE_TRANSFER_SRC_BIT | (j->gpu ? VK_BUFFER_USAGE_STORAGE_BUFFER_BIT : 0), !j->gpu);
        if (result == VK_SUCCESS && j->gpu) { stage="gpu-record"; result = recordCompute(d, cb, j); }
        if (result == VK_SUCCESS && !j->gpu && SparseArray64_get(&d->storageBuffers,(int64_t)src)) {
            stage="cpu-storage-source"; result=VK_ERROR_FEATURE_NOT_PRESENT;
        }
        if (result == VK_SUCCESS && !j->gpu) {
            TextureDecoder_BoundBuffer* b=SparseArray64_get(&d->boundBuffers, (int64_t)src);
            if (!b) { stage="source-binding-missing"; result=VK_ERROR_MEMORY_MAP_FAILED; }
            else if (b->fd < 0) { stage="source-fd-missing"; result=VK_ERROR_MEMORY_MAP_FAILED; }
            else if (b->memoryOffset > b->allocationSize ||
                j->region.bufferOffset > b->allocationSize - b->memoryOffset ||
                j->sourceBytes > b->allocationSize - b->memoryOffset - j->region.bufferOffset) {
                stage="source-range"; result=VK_ERROR_MEMORY_MAP_FAILED;
            }
            else {
                j->fd=dup(b->fd); j->allocationSize=b->allocationSize; j->sourceOffset=b->memoryOffset+j->region.bufferOffset;
                if (j->fd < 0) { stage="source-fd-duplicate"; result=VK_ERROR_OUT_OF_HOST_MEMORY; }
            }
        }
        if (result != VK_SUCCESS) { c->error=result; logUploadFailure(d,c,j,stage,result); destroyJob(d,j); break; }
        copyShadow(cb,image,src,&j->region,true);
        VkBufferImageCopy copy=j->region;
        copy.bufferOffset=0; copy.bufferRowLength=0; copy.bufferImageHeight=0;
        vulkanWrapper.vkCmdCopyBufferToImage(cb, j->output.buffer, dst, layout, 1, &copy);
        j->next=c->jobs; c->jobs=j;
        uint32_t fi=j->format-VK_FORMAT_BC1_RGB_UNORM_BLOCK;
        bool* logged=j->gpu ? d->loggedGPU : d->loggedCPU;
        if (!logged[fi]) { BCFormat f; BCFormat_get(j->format,&f); println("Vortek: BC upload format=%d target=%d decoder=%s",j->format,f.target,j->gpu ? "GPU" : "CPU"); logged[fi]=true; }
    }
}

void TextureDecoder_copyBufferToImage2(TextureDecoder* d, VkCommandBuffer cb, VkBuffer src, VkImage dst, VkImageLayout layout, const VkCopyBufferToImageInfo2* info) {
    if (info->pNext) { commandError(d, cb, VK_ERROR_FEATURE_NOT_PRESENT); return; }
    for (uint32_t i=0;i<info->regionCount;i++) {
        const VkBufferImageCopy2* r=&info->pRegions[i];
        if (r->pNext) { TextureDecoder_Command* c=command(d,cb); if(c)c->error=VK_ERROR_FEATURE_NOT_PRESENT; return; }
        VkBufferImageCopy copy={.bufferOffset=r->bufferOffset,.bufferRowLength=r->bufferRowLength,.bufferImageHeight=r->bufferImageHeight,
            .imageSubresource=r->imageSubresource,.imageOffset=r->imageOffset,.imageExtent=r->imageExtent};
        TextureDecoder_copyBufferToImage(d,cb,src,dst,layout,1,&copy);
    }
}

/* A GPU-written source cannot be read early by the host. We deliberately fail
 * the CPU-only path rather than decoding stale contents before semaphore waits.
 * Eligible GPU jobs read the buffer at the original command position. */
static bool gpuWritten(TextureDecoder* d, VkCommandBuffer cb, VkBuffer buffer, unsigned depth) {
    TextureDecoder_Command* c=command(d,cb);
    if (!c || depth > 1) return true;
    if (ArrayList_indexOf(&c->gpuWrites,(void*)buffer)>=0) return true;
    for(int i=0;i<c->secondary.size;i++) if(gpuWritten(d,c->secondary.elements[i],buffer,depth+1))return true;
    return false;
}

static bool anyGpuWrite(TextureDecoder* d, VkBuffer buffer) {
    for(int i=0;i<d->commands.size;i++) {
        TextureDecoder_Command* c=d->commands.entries[i].value;
        if(ArrayList_indexOf(&c->gpuWrites,(void*)buffer)>=0)return true;
    }
    return false;
}

static VkResult prepareCommand(TextureDecoder* d, VkCommandBuffer cb, unsigned depth) {
    TextureDecoder_Command* c=command(d,cb);
    if(!c) return VK_SUCCESS;
    if(depth>1)return VK_ERROR_VALIDATION_FAILED_EXT;
    if(c->error != VK_SUCCESS)return c->error;
    for(TextureDecoder_Job* j=c->jobs;j;j=j->next) {
        if(j->gpu)continue;
        if(gpuWritten(d,cb,j->source,0) || anyGpuWrite(d,j->source)) {
            println("Vortek: BC CPU source is GPU-written; no valid CPU upload path format=%d",j->format);
            return VK_ERROR_FEATURE_NOT_PRESENT;
        }
        void* data=mmap(NULL,j->allocationSize,PROT_READ,MAP_SHARED,j->fd,0);
        if(data==MAP_FAILED){logUploadFailure(d,c,j,"source-map",VK_ERROR_MEMORY_MAP_FAILED);return VK_ERROR_MEMORY_MAP_FAILED;}
        const void* src=(uint8_t*)data+j->sourceOffset;
        if(j->decoded && j->cachedSource && memcmp(j->cachedSource,src,j->sourceBytes)==0) {
            munmap(data,j->allocationSize);
            continue; /* immutable output can safely be used by simultaneous submits */
        }
        if(j->decoded) {
            /* A resubmitted CPU upload may have a new source. Complete previous
             * readers before rewriting its persistent staging. New jobs do not
             * stall the device. There is no second graphics submission. */
            VkResult idle=vulkanWrapper.vkDeviceWaitIdle(d->device);
            if(idle!=VK_SUCCESS){munmap(data,j->allocationSize);return idle;}
        }
        bool ok=BCCodec_decode(j->format,&j->region,src,j->sourceBytes,j->output.mapping,j->outputBytes);
        if(ok) {
            if(!j->cachedSource)j->cachedSource=malloc(j->sourceBytes);
            if(j->cachedSource)memcpy(j->cachedSource,src,j->sourceBytes);
            j->decoded=true;
        }
        munmap(data,j->allocationSize);
        if(!ok)return VK_ERROR_FORMAT_NOT_SUPPORTED;
    }
    for(int i=0;i<c->secondary.size;i++) {
        VkResult result=prepareCommand(d,c->secondary.elements[i],depth+1);
        if(result != VK_SUCCESS)return result;
    }
    return VK_SUCCESS;
}

VkResult TextureDecoder_prepareSubmit(TextureDecoder* d, uint32_t count, const VkSubmitInfo* submits) {
    for(uint32_t i=0;i<count;i++)for(uint32_t k=0;k<submits[i].commandBufferCount;k++) {
        VkResult r=prepareCommand(d,submits[i].pCommandBuffers[k],0); if(r!=VK_SUCCESS)return r;
    }
    return VK_SUCCESS;
}
VkResult TextureDecoder_prepareSubmit2(TextureDecoder* d, uint32_t count, const VkSubmitInfo2* submits) {
    for(uint32_t i=0;i<count;i++)for(uint32_t k=0;k<submits[i].commandBufferInfoCount;k++) {
        VkResult r=prepareCommand(d,submits[i].pCommandBufferInfos[k].commandBuffer,0);if(r!=VK_SUCCESS)return r;
    }
    return VK_SUCCESS;
}

bool TextureDecoder_containsImage(TextureDecoder* d, VkImage image) { return SparseArray64_get(&d->images,(int64_t)image)!=NULL; }
bool TextureDecoder_isFormatSupported(TextureDecoder* d, VkFormat f) {
    return BCFormat_get(f,NULL) && !(d->deviceSupportedFormats & (1u << (f-VK_FORMAT_BC1_RGB_UNORM_BLOCK)));
}

/* Storage/attachment/block-texel/sparse semantics cannot be synthesized by a
 * decompressed sampled image. Do not advertise unimplemented usages. */
static const VkImageUsageFlags emulatedUsage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
static VkImageCreateFlags mappedFlags(VkImageCreateFlags flags) { return flags & ~VK_IMAGE_CREATE_BLOCK_TEXEL_VIEW_COMPATIBLE_BIT; }
static bool flagsSupported(VkImageCreateFlags flags) {
    return !(flags & ~(VK_IMAGE_CREATE_MUTABLE_FORMAT_BIT | VK_IMAGE_CREATE_CUBE_COMPATIBLE_BIT | VK_IMAGE_CREATE_EXTENDED_USAGE_BIT));
}

VkResult getCompressedImageFormatProperties(VkPhysicalDevice physical, VkFormat format, VkImageType type, VkImageTiling tiling, VkImageUsageFlags usage, VkImageCreateFlags flags, VkImageFormatProperties* p) {
    BCFormat f;
    if(!BCFormat_get(format,&f) || tiling != VK_IMAGE_TILING_OPTIMAL || (usage & ~emulatedUsage) || !flagsSupported(flags)) return VK_ERROR_FORMAT_NOT_SUPPORTED;
    VkResult result=vulkanWrapper.vkGetPhysicalDeviceImageFormatProperties(physical,f.target,type,tiling,usage,mappedFlags(flags),p);
    if(result==VK_SUCCESS)p->sampleCounts &= VK_SAMPLE_COUNT_1_BIT;
    return result;
}

/* Only view lists have defined compressed-to-decoded extension semantics.
 * External-memory and other chains must not claim success for a different image. */
static VkResult mapFormatList(VkFormat format, const void* next,
                              VkImageFormatListCreateInfo* mapped, VkFormat** storage) {
    *storage = NULL;
    if (!next) return VK_SUCCESS;
    const VkImageFormatListCreateInfo* list = next;
    if (list->sType != VK_STRUCTURE_TYPE_IMAGE_FORMAT_LIST_CREATE_INFO || list->pNext)
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    *mapped = *list;
    if (!list->viewFormatCount) return VK_SUCCESS;
    *storage = calloc(list->viewFormatCount, sizeof(**storage));
    if (!*storage) return VK_ERROR_OUT_OF_HOST_MEMORY;
    BCFormat f;
    BCFormat_get(format, &f);
    for (uint32_t i = 0; i < list->viewFormatCount; i++) {
        BCFormat view;
        if (!BCFormat_get(list->pViewFormats[i], &view) || view.codec != f.codec ||
            view.isSigned != f.isSigned || view.opaque != f.opaque) {
            free(*storage); *storage = NULL;
            return VK_ERROR_FORMAT_NOT_SUPPORTED;
        }
        (*storage)[i] = view.target;
    }
    mapped->pViewFormats = *storage;
    return VK_SUCCESS;
}

VkResult getCompressedImageFormatProperties2(VkPhysicalDevice physical,
        const VkPhysicalDeviceImageFormatInfo2* info, VkImageFormatProperties2* props) {
    BCFormat f;
    if (!BCFormat_get(info->format, &f) || info->tiling != VK_IMAGE_TILING_OPTIMAL ||
        (info->usage & ~emulatedUsage) || !flagsSupported(info->flags) || props->pNext)
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    VkImageFormatListCreateInfo list = {0};
    VkFormat* formats;
    VkResult result = mapFormatList(info->format, info->pNext, &list, &formats);
    if (result != VK_SUCCESS) return result;
    VkPhysicalDeviceImageFormatInfo2 mapped = *info;
    mapped.format = f.target;
    mapped.flags = mappedFlags(info->flags);
    mapped.pNext = info->pNext ? &list : NULL;
    result = vulkanWrapper.vkGetPhysicalDeviceImageFormatProperties2(physical, &mapped, props);
    free(formats);
    if (result == VK_SUCCESS) props->imageFormatProperties.sampleCounts &= VK_SAMPLE_COUNT_1_BIT;
    return result;
}

void TextureDecoder_formatProperties(VkPhysicalDevice physical, VkFormat format, VkFormatProperties* p) {
    BCFormat f;
    if(!BCFormat_get(format,&f) || nativeFormat(physical,format))return;
    VkFormatProperties target={0};vulkanWrapper.vkGetPhysicalDeviceFormatProperties(physical,f.target,&target);
    p->linearTilingFeatures=0;p->bufferFeatures=0;
    p->optimalTilingFeatures=target.optimalTilingFeatures & (VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT |
        VK_FORMAT_FEATURE_BLIT_SRC_BIT | VK_FORMAT_FEATURE_TRANSFER_SRC_BIT | VK_FORMAT_FEATURE_TRANSFER_DST_BIT);
}

VkResult TextureDecoder_createImage(TextureDecoder* d, VkImageCreateInfo* info, VkImage* image) {
    *image=VK_NULL_HANDLE;
    BCFormat f;
    VkImageFormatProperties props;
    VkResult result=getCompressedImageFormatProperties(d->physicalDevice,info->format,info->imageType,info->tiling,info->usage,info->flags,&props);
    if(result!=VK_SUCCESS || info->samples!=VK_SAMPLE_COUNT_1_BIT || !BCFormat_get(info->format,&f)) return VK_ERROR_FORMAT_NOT_SUPPORTED;
    if (!info->mipLevels || info->mipLevels > 32 || info->mipLevels > props.maxMipLevels ||
        !info->arrayLayers || info->arrayLayers > props.maxArrayLayers ||
        !info->extent.width || info->extent.width > props.maxExtent.width ||
        !info->extent.height || info->extent.height > props.maxExtent.height ||
        !info->extent.depth || info->extent.depth > props.maxExtent.depth)
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    TextureDecoder_Image* tracked=calloc(1,sizeof(*tracked));
    if(!tracked)return VK_ERROR_OUT_OF_HOST_MEMORY;
    tracked->format=info->format;tracked->extent=info->extent;tracked->mipLevels=info->mipLevels;tracked->layers=info->arrayLayers;
    VkImageCreateInfo mapped=*info;mapped.format=f.target;mapped.flags=mappedFlags(info->flags);
    VkImageFormatListCreateInfo list = {0};
    VkFormat* formats;
    result = mapFormatList(info->format, info->pNext, &list, &formats);
    if (result != VK_SUCCESS) { free(tracked); return result; }
    mapped.pNext = info->pNext ? &list : NULL;
    VkDeviceSize shadowSize = mipOffset(tracked, tracked->mipLevels);
    if (shadowSize == VK_WHOLE_SIZE || shadowSize > SIZE_MAX || shadowSize > props.maxResourceSize) {
        free(formats); free(tracked); return VK_ERROR_OUT_OF_DEVICE_MEMORY;
    }
    result=vulkanWrapper.vkCreateImage(d->device,&mapped,NULL,image);
    free(formats);
    if(result!=VK_SUCCESS){free(tracked);return result;}
    TextureDecoder_Buffer shadow={0};
    result=createBuffer(d,&shadow,shadowSize,VK_BUFFER_USAGE_TRANSFER_SRC_BIT|VK_BUFFER_USAGE_TRANSFER_DST_BIT,false);
    if(result!=VK_SUCCESS){vulkanWrapper.vkDestroyImage(d->device,*image,NULL);*image=VK_NULL_HANDLE;free(tracked);return result;}
    tracked->shadow=shadow.buffer;tracked->shadowMemory=shadow.memory;
    tracked->image=*image;SparseArray64_put(&d->images,(int64_t)*image,tracked);
    return VK_SUCCESS;
}

VkResult TextureDecoder_mapView(TextureDecoder* d, VkImageViewCreateInfo* view) {
    TextureDecoder_Image* image=SparseArray64_get(&d->images,(int64_t)view->image);
    if(!image)return VK_SUCCESS;
    BCFormat src,dst;
    if(!BCFormat_get(image->format,&src) || !BCFormat_get(view->format,&dst) || src.codec!=dst.codec || src.isSigned!=dst.isSigned || src.opaque!=dst.opaque)
        return VK_ERROR_FORMAT_NOT_SUPPORTED;
    view->format=dst.target;return VK_SUCCESS;
}

void TextureDecoder_destroyImage(TextureDecoder* d, VkImage image) {
    TextureDecoder_Image* tracked=SparseArray64_remove(&d->images,(int64_t)image);
    if(tracked){TextureDecoder_Buffer shadow={.buffer=tracked->shadow,.memory=tracked->shadowMemory};destroyBuffer(d,&shadow);free(tracked);}
    vulkanWrapper.vkDestroyImage(d->device,image,NULL);
}
void TextureDecoder_removeBoundBuffer(TextureDecoder* d, VkBuffer buffer) {
    TextureDecoder_BoundBuffer* b=SparseArray64_remove(&d->boundBuffers,(int64_t)buffer);
    if(b){if(b->fd>=0)close(b->fd);free(b);}
}
void TextureDecoder_addBoundBuffer(TextureDecoder* d, ResourceMemory* memory, VkBuffer buffer, VkDeviceSize offset) {
    TextureDecoder_removeBoundBuffer(d,buffer);
    if(!memory || memory->allocationSize>SIZE_MAX)return;
    TextureDecoder_BoundBuffer* b=calloc(1,sizeof(*b));if(!b){d->context->status=VK_ERROR_OUT_OF_HOST_MEMORY;return;}
    b->fd=memory->fd>=0 ? dup(memory->fd) : -1;b->memoryOffset=offset;b->allocationSize=memory->allocationSize;
    if(memory->fd>=0 && b->fd<0){free(b);d->context->status=VK_ERROR_OUT_OF_HOST_MEMORY;return;}
    SparseArray64_put(&d->boundBuffers,(int64_t)buffer,b);
}

bool isCompressedFormat(VkFormat f) {
    return (f>=VK_FORMAT_BC1_RGB_UNORM_BLOCK && f<=VK_FORMAT_ASTC_12x12_SRGB_BLOCK);
}
