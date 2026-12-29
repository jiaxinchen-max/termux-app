#include "xwindow_swapchain.h"
#include "vulkan_helper.h"

#include <android/log.h>
#include <errno.h>
#include "../../../../../../../../termux-render/src/main/cpp/include/vortek_perf.h"

#define VORTEK_SWAPCHAIN_LOG(priority, ...) \
    __android_log_print(ANDROID_LOG_##priority, "VortekSwapchain", __VA_ARGS__)

void getWindowExtent(JMethods* jmethods, int windowId, VkExtent2D* extent) {
    static _Thread_local LoriePerf perf = { .stage = "window-size" };
    uint64_t start = loriePerfBegin(&perf);
    uint64_t packed = (uint64_t)(*jmethods->env)->CallLongMethod(jmethods->env, jmethods->obj,
                                                               jmethods->getWindowExtent, windowId);
    extent->width = (uint32_t)(packed >> 32);
    extent->height = (uint32_t)packed;
    loriePerfEnd(&perf, start, !packed);
}

static AHardwareBuffer* getWindowHardwareBuffer(JMethods* jmethods, int windowId, jboolean useHALPixelFormatBGRA8888) {
    jlong hardwareBufferPtr = (*jmethods->env)->CallLongMethod(jmethods->env, jmethods->obj, jmethods->getWindowHardwareBuffer, windowId, useHALPixelFormatBGRA8888);
    return (AHardwareBuffer*)hardwareBufferPtr;
}

static VkResult createImageMemory(VkDevice device, VkImage image, AHardwareBuffer* hardwareBuffer, VkDeviceMemory* pMemory) {
    VkAndroidHardwareBufferPropertiesANDROID ahbProperties = {0};
    ahbProperties.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    vulkanWrapper.vkGetAndroidHardwareBufferPropertiesANDROID(device, hardwareBuffer, &ahbProperties);

    VkImportAndroidHardwareBufferInfoANDROID memoryImportInfo = {0};
    memoryImportInfo.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    memoryImportInfo.buffer = hardwareBuffer;

    VkMemoryDedicatedAllocateInfo memoryDedicatedInfo = {0};
    memoryDedicatedInfo.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    memoryDedicatedInfo.pNext = &memoryImportInfo;
    memoryDedicatedInfo.image = image;
    memoryDedicatedInfo.buffer = VK_NULL_HANDLE;

    VkMemoryAllocateInfo memoryInfo = {0};
    memoryInfo.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    memoryInfo.pNext = &memoryDedicatedInfo;
    memoryInfo.allocationSize = ahbProperties.allocationSize;
    memoryInfo.memoryTypeIndex = getMemoryTypeIndex(ahbProperties.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);

    VkDeviceMemory memory;
    VkResult result = vulkanWrapper.vkAllocateMemory(device, &memoryInfo, NULL, &memory);
    if (result != VK_SUCCESS) return result;

    result = vulkanWrapper.vkBindImageMemory(device, image, memory, 0);
    if (result != VK_SUCCESS) return result;

    *pMemory = memory;
    return VK_SUCCESS;
}

static VkResult createImage(VkDevice device, XWindowSwapchain* swapchain, XWindowSwapchain_Image* swapchainImage) {
    jboolean useHALPixelFormatBGRA8888 = swapchain->imageFormat == VK_FORMAT_B8G8R8A8_UNORM || swapchain->imageFormat == VK_FORMAT_B8G8R8A8_SRGB;
    AHardwareBuffer* hardwareBuffer = getWindowHardwareBuffer(swapchain->jmethods, swapchain->windowId, useHALPixelFormatBGRA8888);
    if (!hardwareBuffer) {
        VORTEK_SWAPCHAIN_LOG(ERROR, "No Android Hardware Buffer for X window %d", swapchain->windowId);
        return VK_ERROR_SURFACE_LOST_KHR;
    }

    AHardwareBuffer_Desc ahbDesc = {0};
    AHardwareBuffer_describe(hardwareBuffer, &ahbDesc);

    VkExternalFormatANDROID externalFormatAndroid = {0};
    externalFormatAndroid.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    externalFormatAndroid.externalFormat = 0;

    VkExternalMemoryImageCreateInfo externalMemoryImageInfo = {0};
    externalMemoryImageInfo.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    externalMemoryImageInfo.pNext = &externalFormatAndroid;
    externalMemoryImageInfo.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;

    VkImageCreateInfo imageInfo = {0};
    imageInfo.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    imageInfo.pNext = &externalMemoryImageInfo;
    imageInfo.flags = VK_IMAGE_CREATE_ALIAS_BIT;
    imageInfo.imageType = VK_IMAGE_TYPE_2D;
    imageInfo.format = swapchain->imageFormat;
    imageInfo.extent.width = ahbDesc.width;
    imageInfo.extent.height = ahbDesc.height;
    imageInfo.extent.depth = 1;
    imageInfo.mipLevels = 1;
    imageInfo.arrayLayers = 1;
    imageInfo.samples = VK_SAMPLE_COUNT_1_BIT;
    imageInfo.tiling = VK_IMAGE_TILING_OPTIMAL;
    imageInfo.usage = swapchain->imageUsage;
    imageInfo.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    imageInfo.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    VkImage image;
    VkDeviceMemory memory;
    VkResult result;

    result = vulkanWrapper.vkCreateImage(device, &imageInfo, NULL, &image);
    if (result != VK_SUCCESS) {
        VORTEK_SWAPCHAIN_LOG(ERROR, "vkCreateImage for X window %d failed: %d", swapchain->windowId, result);
        (*swapchain->jmethods->env)->CallVoidMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                    swapchain->jmethods->releaseWindowHardwareBuffer,
                                                    (jlong) hardwareBuffer);
        return result;
    }

    result = createImageMemory(device, image, hardwareBuffer, &memory);
    if (result != VK_SUCCESS) {
        VORTEK_SWAPCHAIN_LOG(ERROR, "AHardwareBuffer import for X window %d failed: %d", swapchain->windowId, result);
        vulkanWrapper.vkDestroyImage(device, image, NULL);
        (*swapchain->jmethods->env)->CallVoidMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                    swapchain->jmethods->releaseWindowHardwareBuffer,
                                                    (jlong) hardwareBuffer);
        return result;
    }

    swapchainImage->image = image;
    swapchainImage->memory = memory;
    swapchainImage->hardwareBuffer = hardwareBuffer;
    return VK_SUCCESS;
}

int getSurfaceMinImageCount() {
    return 1;
}

VkSurfaceFormatKHR* getSurfaceFormats(uint32_t* formatCount) {
    static const VkFormat supportedFormats[] = {VK_FORMAT_R8G8B8A8_UNORM, VK_FORMAT_R8G8B8A8_SRGB, VK_FORMAT_B8G8R8A8_UNORM, VK_FORMAT_B8G8R8A8_SRGB};
    int supportedFormatCount = ARRAY_SIZE(supportedFormats);
    VkSurfaceFormatKHR* surfaceFormats = calloc(supportedFormatCount, sizeof(VkSurfaceFormatKHR));

    if (formatCount) *formatCount = supportedFormatCount;

    for (int i = 0; i < supportedFormatCount; i++) {
        surfaceFormats[i].format = supportedFormats[i];
        surfaceFormats[i].colorSpace = VK_COLOR_SPACE_SRGB_NONLINEAR_KHR;
    }

    return surfaceFormats;
}

XWindowSwapchain* XWindowSwapchain_create(VkDevice device, uint32_t graphicsQueueIndex, VkSwapchainCreateInfoKHR* swapchainInfo, JMethods* jmethods, int windowId) {
    XWindowSwapchain* swapchain = calloc(1, sizeof(XWindowSwapchain));
    if (!swapchain) return NULL;
    swapchain->device = device;
    swapchain->windowId = windowId;
    swapchain->imageCount = swapchainInfo->minImageCount;
    swapchain->images = calloc(swapchain->imageCount, sizeof(XWindowSwapchain_Image));
    swapchain->imageFormat = swapchainInfo->imageFormat;
    swapchain->imageUsage = swapchainInfo->imageUsage;
    memcpy(&swapchain->imageExtent, &swapchainInfo->imageExtent, sizeof(VkExtent2D));
    swapchain->jmethods = jmethods;

    VkResult result;
    for (int i = 0; i < swapchain->imageCount; i++) {
        result = createImage(device, swapchain, &swapchain->images[i]);
        if (result != VK_SUCCESS) goto error;
    }

    vulkanWrapper.vkGetDeviceQueue(device, graphicsQueueIndex, 0, &swapchain->queue);
    return swapchain;

error:
    XWindowSwapchain_destroy(device, swapchain);
    return NULL;
}

void XWindowSwapchain_destroy(VkDevice device, XWindowSwapchain* swapchain) {
    if (!swapchain) return;
    /* Resource destruction must not race GPU work, including a timed-out present. */
    if (swapchain->presentPending) (void)vulkanWrapper.vkDeviceWaitIdle(device);
    if (swapchain->presentFence) vulkanWrapper.vkDestroyFence(device, swapchain->presentFence, NULL);
    for (int i = 0; i < swapchain->imageCount; i++) {
        if (swapchain->images[i].image) vulkanWrapper.vkDestroyImage(device, swapchain->images[i].image, NULL);
        if (swapchain->images[i].memory) vulkanWrapper.vkFreeMemory(device, swapchain->images[i].memory, NULL);
        if (swapchain->images[i].hardwareBuffer)
            (*swapchain->jmethods->env)->CallVoidMethod(swapchain->jmethods->env, swapchain->jmethods->obj,
                                                        swapchain->jmethods->releaseWindowHardwareBuffer,
                                                        (jlong) swapchain->images[i].hardwareBuffer);
    }

    MEMFREE(swapchain->images);
    MEMFREE(swapchain);
}

VkResult XWindowSwapchain_acquireNextImage(XWindowSwapchain* swapchain, uint64_t timeout, VkSemaphore signalSemaphore, VkFence fence, uint32_t* imageIndex) {
    if (!swapchain || swapchain->presentFailed) return VK_ERROR_DEVICE_LOST;
    if (swapchain->presentResult < 0) return swapchain->presentResult;
    VkExtent2D windowSize;
    getWindowExtent(swapchain->jmethods, swapchain->windowId, &windowSize);
    if (!windowSize.width || !windowSize.height) return VK_ERROR_SURFACE_LOST_KHR;
    if (swapchain->imageExtent.width != windowSize.width || swapchain->imageExtent.height != windowSize.height)
        return VK_ERROR_OUT_OF_DATE_KHR;
    if (signalSemaphore || fence) {
        VkSubmitInfo submitInfo = {0};
        submitInfo.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
        if (signalSemaphore) {
            submitInfo.pSignalSemaphores = &signalSemaphore;
            submitInfo.signalSemaphoreCount = 1;
        }

        VkResult result = vulkanWrapper.vkQueueSubmit(swapchain->queue, 1, &submitInfo, fence);
        if (result != VK_SUCCESS) return result;
    }

    *imageIndex = swapchain->nextImageIndex++ % (uint32_t)swapchain->imageCount;
    return VK_SUCCESS;
}

/* The WSI serializer carries the present wait semaphores. Consume them once on
 * this device's graphics queue, then wait for a real GPU fence before exposing
 * the AHB to another process. A socket ACK alone cannot provide this ordering. */
VkResult XWindowSwapchain_waitPresent(XWindowSwapchain *swapchain, uint32_t count,
                                     const VkSemaphore *semaphores) {
    if (!swapchain || swapchain->presentFailed || count > 4096 || (count && !semaphores))
        return VK_ERROR_DEVICE_LOST;
    static _Thread_local LoriePerf perf = { .stage = "present-gpu-wait" };
    uint64_t start = loriePerfBegin(&perf);
    VkResult result;
    if (!swapchain->presentFence) {
        VkFenceCreateInfo info = { .sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO };
        result = vulkanWrapper.vkCreateFence(swapchain->device, &info, NULL, &swapchain->presentFence);
    } else result = vulkanWrapper.vkResetFences(swapchain->device, 1, &swapchain->presentFence);
    if (result != VK_SUCCESS) { loriePerfEnd(&perf, start, 1); return result; }
    VkPipelineStageFlags stages[count ? count : 1];
    for (uint32_t i = 0; i < count; ++i) stages[i] = VK_PIPELINE_STAGE_ALL_COMMANDS_BIT;
    VkSubmitInfo submit = { .sType = VK_STRUCTURE_TYPE_SUBMIT_INFO,
        .waitSemaphoreCount = count, .pWaitSemaphores = semaphores, .pWaitDstStageMask = stages };
    result = vulkanWrapper.vkQueueSubmit(swapchain->queue, 1, &submit, swapchain->presentFence);
    if (result == VK_SUCCESS) {
        swapchain->presentPending = true;
        result = vulkanWrapper.vkWaitForFences(swapchain->device, 1, &swapchain->presentFence,
                                              VK_TRUE, UINT64_C(5000000000));
        if (result == VK_SUCCESS || result == VK_ERROR_DEVICE_LOST) swapchain->presentPending = false;
    }
    if (result != VK_SUCCESS) {
        swapchain->presentFailed = true;
        VORTEK_SWAPCHAIN_LOG(ERROR, "GPU present synchronization failed: %d", result);
    }
    loriePerfEnd(&perf, start, result != VK_SUCCESS);
    return result;
}

VkResult XWindowSwapchain_presentImage(XWindowSwapchain* swapchain, uint32_t imageIndex) {
    if (!swapchain || imageIndex >= (uint32_t)swapchain->imageCount) return VK_ERROR_SURFACE_LOST_KHR;
    if (swapchain->presentResult < 0) return swapchain->presentResult;
    static _Thread_local LoriePerf perf = { .stage = "window-present" };
    uint64_t start = loriePerfBegin(&perf);
    int status = (*swapchain->jmethods->env)->CallIntMethod(swapchain->jmethods->env,
        swapchain->jmethods->obj, swapchain->jmethods->updateWindowContent, swapchain->windowId,
        (jlong)swapchain->images[imageIndex].hardwareBuffer);
    loriePerfEnd(&perf, start, status < 0 && status != -EAGAIN);
    /* The client batches Present without a reply. Latch failures so the next
     * Acquire can report them; stopping the request thread here would strand it. */
    if (status == 0) return VK_SUCCESS;
    if (status == -EAGAIN) return VK_NOT_READY;
    VkResult result = status == -ESTALE ? VK_ERROR_OUT_OF_DATE_KHR :
        status == -ENOENT ? VK_ERROR_SURFACE_LOST_KHR :
        status == -ENOMEM ? VK_ERROR_OUT_OF_HOST_MEMORY : VK_ERROR_DEVICE_LOST;
    swapchain->presentResult = result;
    VORTEK_SWAPCHAIN_LOG(ERROR, "Window %d present rejected: status=%d result=%d", swapchain->windowId, status, result);
    return result;
}
