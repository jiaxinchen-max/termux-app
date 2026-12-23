#define VK_USE_PLATFORM_XLIB_KHR
#include <vulkan/vulkan.h>
#include <X11/Xlib.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

/* Exercises the selected GLIBC ICD, not Android's loader directly. */
#define CHECK(call) do { VkResult result = (call); if (result != VK_SUCCESS) { \
    fprintf(stderr, "Vortek probe: %s failed VkResult=%d\n", #call, result); return 1; } } while (0)

static int present(VkInstance instance, VkPhysicalDevice gpu, VkDevice device,
                   uint32_t family, VkQueue queue) {
    Display *display = XOpenDisplay(NULL);
    if (!display) { fprintf(stderr, "Vortek probe: XOpenDisplay failed\n"); return 1; }
    Window window = XCreateSimpleWindow(display, DefaultRootWindow(display), 0, 0, 480, 320, 0, 0, 0);
    XStoreName(display, window, "Termux Vortek hardware presentation test");
    XMapWindow(display, window);
    XSync(display, False);
    usleep(200000);
    VkSurfaceKHR surface;
    VkXlibSurfaceCreateInfoKHR si = {.sType = VK_STRUCTURE_TYPE_XLIB_SURFACE_CREATE_INFO_KHR,
        .dpy = display, .window = window};
    CHECK(vkCreateXlibSurfaceKHR(instance, &si, NULL, &surface));
    VkBool32 supported = VK_FALSE;
    CHECK(vkGetPhysicalDeviceSurfaceSupportKHR(gpu, family, surface, &supported));
    if (!supported) return 1;
    VkSurfaceCapabilitiesKHR caps;
    CHECK(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu, surface, &caps));
    if (!(caps.supportedUsageFlags & VK_IMAGE_USAGE_TRANSFER_DST_BIT)) {
        fprintf(stderr, "Vortek probe: surface lacks transfer destination usage\n"); return 1;
    }
    uint32_t count = 0;
    CHECK(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, &count, NULL));
    if (!count || count > 256) return 1;
    VkSurfaceFormatKHR formats[256];
    CHECK(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, &count, formats));
    VkSurfaceFormatKHR format = formats[0];
    for (uint32_t i = 0; i < count; i++)
        if (formats[i].format == VK_FORMAT_B8G8R8A8_UNORM) format = formats[i];
    if (format.format == VK_FORMAT_UNDEFINED) format.format = VK_FORMAT_B8G8R8A8_UNORM;
    VkExtent2D extent = caps.currentExtent;
    if (extent.width == UINT32_MAX) extent = (VkExtent2D){480, 320};
    uint32_t images = caps.minImageCount + 1;
    if (caps.maxImageCount && images > caps.maxImageCount) images = caps.maxImageCount;
    VkCompositeAlphaFlagBitsKHR alpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    if (!(caps.supportedCompositeAlpha & alpha)) alpha = caps.supportedCompositeAlpha & -caps.supportedCompositeAlpha;
    VkSwapchainCreateInfoKHR sci = {.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR,
        .surface = surface, .minImageCount = images, .imageFormat = format.format,
        .imageColorSpace = format.colorSpace, .imageExtent = extent, .imageArrayLayers = 1,
        .imageUsage = VK_IMAGE_USAGE_TRANSFER_DST_BIT, .imageSharingMode = VK_SHARING_MODE_EXCLUSIVE,
        .preTransform = caps.currentTransform, .compositeAlpha = alpha,
        .presentMode = VK_PRESENT_MODE_FIFO_KHR, .clipped = VK_TRUE};
    VkSwapchainKHR swapchain;
    CHECK(vkCreateSwapchainKHR(device, &sci, NULL, &swapchain));
    CHECK(vkGetSwapchainImagesKHR(device, swapchain, &count, NULL));
    if (!count || count > 32) return 1;
    VkImage image[32];
    CHECK(vkGetSwapchainImagesKHR(device, swapchain, &count, image));
    VkCommandPool pool;
    VkCommandPoolCreateInfo pi = {.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, .queueFamilyIndex = family};
    CHECK(vkCreateCommandPool(device, &pi, NULL, &pool));
    VkCommandBuffer command;
    VkCommandBufferAllocateInfo ai = {.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool = pool, .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount = 1};
    CHECK(vkAllocateCommandBuffers(device, &ai, &command));
    VkSemaphore available, complete;
    VkSemaphoreCreateInfo semaphore = {.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    CHECK(vkCreateSemaphore(device, &semaphore, NULL, &available));
    CHECK(vkCreateSemaphore(device, &semaphore, NULL, &complete));
    for (int frame = 0; frame < 12; frame++) {
        uint32_t index;
        CHECK(vkAcquireNextImageKHR(device, swapchain, UINT64_MAX, available, VK_NULL_HANDLE, &index));
        if (index >= count) return 1;
        CHECK(vkResetCommandBuffer(command, 0));
        VkCommandBufferBeginInfo bi = {.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO};
        CHECK(vkBeginCommandBuffer(command, &bi));
        VkImageSubresourceRange range = {.aspectMask = VK_IMAGE_ASPECT_COLOR_BIT,
            .baseMipLevel = 0, .levelCount = 1, .baseArrayLayer = 0, .layerCount = 1};
        VkImageMemoryBarrier barrier = {.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER,
            .oldLayout = VK_IMAGE_LAYOUT_UNDEFINED, .newLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
            .srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED, .dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED,
            .dstAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT, .image = image[index], .subresourceRange = range};
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
            0, 0, NULL, 0, NULL, 1, &barrier);
        VkClearColorValue color = {.float32 = {0.05f, 0.75f, 0.25f, 1.0f}};
        vkCmdClearColorImage(command, image[index], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, &color, 1, &range);
        barrier.oldLayout = VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL;
        barrier.newLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;
        barrier.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
        barrier.dstAccessMask = 0;
        vkCmdPipelineBarrier(command, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT,
            0, 0, NULL, 0, NULL, 1, &barrier);
        CHECK(vkEndCommandBuffer(command));
        VkPipelineStageFlags wait = VK_PIPELINE_STAGE_TRANSFER_BIT;
        VkSubmitInfo submit = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO, .waitSemaphoreCount = 1,
            .pWaitSemaphores = &available, .pWaitDstStageMask = &wait, .commandBufferCount = 1,
            .pCommandBuffers = &command, .signalSemaphoreCount = 1, .pSignalSemaphores = &complete};
        CHECK(vkQueueSubmit(queue, 1, &submit, VK_NULL_HANDLE));
        VkPresentInfoKHR present = {.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR, .waitSemaphoreCount = 1,
            .pWaitSemaphores = &complete, .swapchainCount = 1, .pSwapchains = &swapchain, .pImageIndices = &index};
        CHECK(vkQueuePresentKHR(queue, &present));
        CHECK(vkQueueWaitIdle(queue));
        usleep(200000);
    }
    vkDestroySemaphore(device, available, NULL);
    vkDestroySemaphore(device, complete, NULL);
    vkDestroyCommandPool(device, pool, NULL);
    vkDestroySwapchainKHR(device, swapchain, NULL);
    vkDestroySurfaceKHR(instance, surface, NULL);
    XDestroyWindow(display, window);
    XCloseDisplay(display);
    puts("VORTEK_PRESENT_OK frames=12");
    return 0;
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IONBF, 0);
    int window = argc == 2 && !strcmp(argv[1], "--present");
    int dxvk2 = argc == 2 && !strcmp(argv[1], "--dxvk2");
    if (argc > 2 || (argc == 2 && !window && !dxvk2)) return 64;
    const char *extensions[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_XLIB_SURFACE_EXTENSION_NAME};
    VkApplicationInfo app = {.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO,
        .pApplicationName = "Termux Vortek probe", .apiVersion = VK_API_VERSION_1_0};
    VkInstanceCreateInfo ci = {.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app,
        .enabledExtensionCount = window ? 2 : 0, .ppEnabledExtensionNames = window ? extensions : NULL};
    VkInstance instance;
    CHECK(vkCreateInstance(&ci, NULL, &instance));
    uint32_t count = 0;
    CHECK(vkEnumeratePhysicalDevices(instance, &count, NULL));
    if (count != 1) { fprintf(stderr, "Vortek probe: expected one selected device, got %u\n", count); return 1; }
    VkPhysicalDevice gpu;
    CHECK(vkEnumeratePhysicalDevices(instance, &count, &gpu));
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(gpu, &properties);
    printf("Vortek device: %s api=%u.%u.%u vendor=0x%x type=%d\n", properties.deviceName,
        VK_VERSION_MAJOR(properties.apiVersion), VK_VERSION_MINOR(properties.apiVersion),
        VK_VERSION_PATCH(properties.apiVersion), properties.vendorID, properties.deviceType);
    if (!strstr(properties.deviceName, "Vortek") || properties.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU)
        return 1;
    VkPhysicalDeviceFeatures features;
    vkGetPhysicalDeviceFeatures(gpu, &features);
    printf("Vortek feature: shaderInt64=%u shaderFloat64=%u sparseBinding=%u\n",
        features.shaderInt64, features.shaderFloat64, features.sparseBinding);
    CHECK(vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, NULL));
    VkExtensionProperties *deviceExtensions = calloc(count ? count : 1, sizeof(*deviceExtensions));
    if (!deviceExtensions) return 1;
    CHECK(vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, deviceExtensions));
    int robustness2 = 0;
    for (uint32_t i = 0; i < count; i++) {
        printf("Vortek extension: %s\n", deviceExtensions[i].extensionName);
        if (!strcmp(deviceExtensions[i].extensionName, "VK_EXT_robustness2")) robustness2 = 1;
    }
    free(deviceExtensions);
    if (dxvk2 && !robustness2) {
        fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:VK_EXT_robustness2 selected=DXVK-2-or-newer\n");
        vkDestroyInstance(instance, NULL);
        return 2;
    }
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, NULL);
    if (!count || count > 256) return 1;
    VkQueueFamilyProperties queues[256];
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
    uint32_t family = 0;
    while (family < count && !(queues[family].queueFlags & VK_QUEUE_GRAPHICS_BIT)) family++;
    if (family == count) return 1;
    float priority = 1.0f;
    VkDeviceQueueCreateInfo qi = {.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueFamilyIndex = family, .queueCount = 1, .pQueuePriorities = &priority};
    const char *swapchain = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    VkDeviceCreateInfo di = {.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, .queueCreateInfoCount = 1,
        .pQueueCreateInfos = &qi, .enabledExtensionCount = window ? 1 : 0,
        .ppEnabledExtensionNames = window ? &swapchain : NULL};
    VkDevice device;
    CHECK(vkCreateDevice(gpu, &di, NULL, &device));
    VkBuffer buffer;
    VkBufferCreateInfo bi = {.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO, .size = 4096,
        .usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT, .sharingMode = VK_SHARING_MODE_EXCLUSIVE};
    CHECK(vkCreateBuffer(device, &bi, NULL, &buffer));
    VkMemoryRequirements requirements;
    vkGetBufferMemoryRequirements(device, buffer, &requirements);
    VkPhysicalDeviceMemoryProperties memory;
    vkGetPhysicalDeviceMemoryProperties(gpu, &memory);
    uint32_t type = 0;
    while (type < memory.memoryTypeCount && (!(requirements.memoryTypeBits & (1u << type)) ||
        !(memory.memoryTypes[type].propertyFlags & VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT))) type++;
    if (type == memory.memoryTypeCount) return 1;
    VkMemoryAllocateInfo mi = {.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize = requirements.size, .memoryTypeIndex = type};
    VkDeviceMemory allocation;
    CHECK(vkAllocateMemory(device, &mi, NULL, &allocation));
    CHECK(vkBindBufferMemory(device, buffer, allocation, 0));
    void *mapped;
    CHECK(vkMapMemory(device, allocation, 0, 4096, 0, &mapped));
    memset(mapped, 0x5a, 4096);
    vkUnmapMemory(device, allocation);
    VkQueue queue;
    vkGetDeviceQueue(device, family, 0, &queue);
    VkFence fence;
    VkFenceCreateInfo fi = {.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    CHECK(vkCreateFence(device, &fi, NULL, &fence));
    VkSubmitInfo submit = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO};
    CHECK(vkQueueSubmit(queue, 1, &submit, fence));
    CHECK(vkWaitForFences(device, 1, &fence, VK_TRUE, 5000000000ULL));
    vkDestroyFence(device, fence, NULL);
    vkDestroyBuffer(device, buffer, NULL);
    vkFreeMemory(device, allocation, NULL);
    puts("VORTEK_DEVICE_MEMORY_SUBMIT_OK");
    if (window && present(instance, gpu, device, family, queue)) return 1;
    CHECK(vkDeviceWaitIdle(device));
    vkDestroyDevice(device, NULL);
    vkDestroyInstance(instance, NULL);
    puts("VORTEK_PROBE_OK");
    return 0;
}
