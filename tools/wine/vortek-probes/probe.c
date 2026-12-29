#define VK_USE_PLATFORM_XLIB_KHR
#define VK_USE_PLATFORM_XCB_KHR
#include <vulkan/vulkan.h>
#include <X11/Xlib.h>
#include <X11/Xutil.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

/* Exercises the selected GLIBC ICD, not Android's loader directly. */
#define CHECK(call) do { VkResult result = (call); if (result != VK_SUCCESS) { \
    fprintf(stderr, "Vortek probe: %s failed VkResult=%d\n", #call, result); goto cleanup; } } while (0)

static int pixelMatches(unsigned long pixel, unsigned long red,
                        unsigned long green, unsigned long blue) {
    const unsigned long masks[] = {red, green, blue};
    const unsigned expected[] = {32, 192, 64};
    for (unsigned i = 0; i < 3; ++i) {
        if (!masks[i]) return 0;
        unsigned value = (uint64_t)(pixel & masks[i]) * 255 / masks[i];
        if (value + 1 < expected[i] || value > expected[i] + 1) return 0;
    }
    return 1;
}

/* The bridge's Present is asynchronous. A final Acquire consumes the result
 * of the last Present on the same ordered request stream. Readback also rejects
 * a temporarily unrealized window whose presentation was deferred with EAGAIN. */
static int confirmPresent(VkDevice device, VkSwapchainKHR swapchain,
                          xcb_connection_t *connection, xcb_window_t xwindow,
                          Display *display, Window window, VkExtent2D extent,
                          unsigned long red, unsigned long green, unsigned long blue) {
    int status = 1;
    VkFence fence = VK_NULL_HANDLE;
    VkFenceCreateInfo fi = {.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    CHECK(vkCreateFence(device, &fi, NULL, &fence));
    uint32_t index;
    CHECK(vkAcquireNextImageKHR(device, swapchain, 5000000000ULL,
                               VK_NULL_HANDLE, fence, &index));
    CHECK(vkWaitForFences(device, 1, &fence, VK_TRUE, 5000000000ULL));
    unsigned long pixel = 0;
    if (connection) {
        xcb_generic_error_t *error = NULL;
        xcb_get_image_reply_t *image = xcb_get_image_reply(connection,
            xcb_get_image(connection, XCB_IMAGE_FORMAT_Z_PIXMAP, xwindow,
                extent.width / 2, extent.height / 2, 1, 1, UINT32_MAX), &error);
        if (error || !image || xcb_get_image_data_length(image) < 4 ||
                (image->depth != 24 && image->depth != 32)) {
            free(error); free(image);
            fprintf(stderr, "Vortek probe: XCB readback failed\n");
            goto cleanup;
        }
        const uint8_t *bytes = xcb_get_image_data(image);
        int lsb = xcb_get_setup(connection)->image_byte_order == XCB_IMAGE_ORDER_LSB_FIRST;
        for (unsigned i = 0; i < 4; ++i) pixel |= (unsigned long)bytes[i] << (8 * (lsb ? i : 3 - i));
        free(image);
    } else {
        XImage *image = XGetImage(display, window, extent.width / 2,
            extent.height / 2, 1, 1, AllPlanes, ZPixmap);
        if (!image) { fprintf(stderr, "Vortek probe: Xlib readback failed\n"); goto cleanup; }
        pixel = XGetPixel(image, 0, 0);
        XDestroyImage(image);
    }
    if (!pixelMatches(pixel, red, green, blue)) {
        fprintf(stderr, "Vortek probe: presented pixel mismatch: 0x%lx\n", pixel);
        goto cleanup;
    }
    status = 0;
cleanup:
    /* The final acquire can have queued a fence signal even if waiting failed. */
    vkDeviceWaitIdle(device);
    if (fence) vkDestroyFence(device, fence, NULL);
    return status;
}

static int present(VkInstance instance, VkPhysicalDevice gpu, VkDevice device,
                   uint32_t family, VkQueue queue, int xcb, unsigned frames) {
    int status = 1;
    Display *display = NULL;
    Window window = 0;
    xcb_connection_t *connection = NULL;
    xcb_window_t xwindow = 0;
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    VkSwapchainKHR swapchain = VK_NULL_HANDLE;
    VkCommandPool pool = VK_NULL_HANDLE;
    VkSemaphore available = VK_NULL_HANDLE, complete = VK_NULL_HANDLE;
    unsigned long red = 0, green = 0, blue = 0;
    if (xcb) {
        PFN_vkCreateXcbSurfaceKHR create = (PFN_vkCreateXcbSurfaceKHR)
            vkGetInstanceProcAddr(instance, "vkCreateXcbSurfaceKHR");
        PFN_vkGetPhysicalDeviceXcbPresentationSupportKHR support =
            (PFN_vkGetPhysicalDeviceXcbPresentationSupportKHR)
            vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceXcbPresentationSupportKHR");
        if (!create || !support) {
            fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:XCB-entry-points\n");
            goto cleanup;
        }
        int selected = 0;
        connection = xcb_connect(NULL, &selected);
        if (!connection || xcb_connection_has_error(connection)) {
            fprintf(stderr, "Vortek probe: XCB connection failed\n"); goto cleanup;
        }
        xcb_screen_iterator_t screens = xcb_setup_roots_iterator(xcb_get_setup(connection));
        while (selected-- > 0 && screens.rem) xcb_screen_next(&screens);
        if (!screens.rem) goto cleanup;
        xcb_screen_t *screen = screens.data;
        for (xcb_depth_iterator_t d = xcb_screen_allowed_depths_iterator(screen); d.rem; xcb_depth_next(&d)) {
            for (xcb_visualtype_iterator_t v = xcb_depth_visuals_iterator(d.data); v.rem; xcb_visualtype_next(&v)) {
                if (v.data->visual_id == screen->root_visual) {
                    red = v.data->red_mask; green = v.data->green_mask; blue = v.data->blue_mask;
                }
            }
        }
        if (!support(gpu, family, connection, screen->root_visual)) {
            fprintf(stderr, "Vortek probe: XCB queue/visual unsupported\n"); goto cleanup;
        }
        xwindow = xcb_generate_id(connection);
        xcb_generic_error_t *error = xcb_request_check(connection, xcb_create_window_checked(
            connection, XCB_COPY_FROM_PARENT, xwindow, screen->root, 0, 0, 480, 320, 0,
            XCB_WINDOW_CLASS_INPUT_OUTPUT, screen->root_visual, 0, NULL));
        if (error) { free(error); xwindow = 0; goto cleanup; }
        const char *title = "Termux Vortek XCB hardware presentation test";
        xcb_change_property(connection, XCB_PROP_MODE_REPLACE, xwindow, XCB_ATOM_WM_NAME,
            XCB_ATOM_STRING, 8, strlen(title), title);
        error = xcb_request_check(connection, xcb_map_window_checked(connection, xwindow));
        if (error) { free(error); goto cleanup; }
        xcb_flush(connection);
        VkXcbSurfaceCreateInfoKHR si = {.sType = VK_STRUCTURE_TYPE_XCB_SURFACE_CREATE_INFO_KHR,
            .connection = connection, .window = xwindow};
        CHECK(create(instance, &si, NULL, &surface));
    } else {
        display = XOpenDisplay(NULL);
        if (!display) { fprintf(stderr, "Vortek probe: XOpenDisplay failed\n"); goto cleanup; }
        Visual *visual = DefaultVisual(display, DefaultScreen(display));
        red = visual->red_mask; green = visual->green_mask; blue = visual->blue_mask;
        window = XCreateSimpleWindow(display, DefaultRootWindow(display), 0, 0, 480, 320, 0, 0, 0);
        XStoreName(display, window, "Termux Vortek hardware presentation test");
        XMapWindow(display, window);
        XSync(display, False);
        VkXlibSurfaceCreateInfoKHR si = {.sType = VK_STRUCTURE_TYPE_XLIB_SURFACE_CREATE_INFO_KHR,
            .dpy = display, .window = window};
        CHECK(vkCreateXlibSurfaceKHR(instance, &si, NULL, &surface));
    }
    usleep(200000);
    VkBool32 supported = VK_FALSE;
    CHECK(vkGetPhysicalDeviceSurfaceSupportKHR(gpu, family, surface, &supported));
    if (!supported) goto cleanup;
    VkSurfaceCapabilitiesKHR caps;
    CHECK(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(gpu, surface, &caps));
    if (!(caps.supportedUsageFlags & VK_IMAGE_USAGE_TRANSFER_DST_BIT)) {
        fprintf(stderr, "Vortek probe: surface lacks transfer destination usage\n"); goto cleanup;
    }
    uint32_t count = 0;
    CHECK(vkGetPhysicalDeviceSurfaceFormatsKHR(gpu, surface, &count, NULL));
    if (!count || count > 256) goto cleanup;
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
    CHECK(vkCreateSwapchainKHR(device, &sci, NULL, &swapchain));
    CHECK(vkGetSwapchainImagesKHR(device, swapchain, &count, NULL));
    if (!count || count > 32) goto cleanup;
    VkImage image[32];
    CHECK(vkGetSwapchainImagesKHR(device, swapchain, &count, image));
    VkCommandPoolCreateInfo pi = {.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO,
        .flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT, .queueFamilyIndex = family};
    CHECK(vkCreateCommandPool(device, &pi, NULL, &pool));
    VkCommandBuffer command;
    VkCommandBufferAllocateInfo ai = {.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO,
        .commandPool = pool, .level = VK_COMMAND_BUFFER_LEVEL_PRIMARY, .commandBufferCount = 1};
    CHECK(vkAllocateCommandBuffers(device, &ai, &command));
    VkSemaphoreCreateInfo semaphore = {.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO};
    CHECK(vkCreateSemaphore(device, &semaphore, NULL, &available));
    CHECK(vkCreateSemaphore(device, &semaphore, NULL, &complete));
    for (unsigned frame = 0; frame < frames; frame++) {
        uint32_t index;
        CHECK(vkAcquireNextImageKHR(device, swapchain, 5000000000ULL, available, VK_NULL_HANDLE, &index));
        if (index >= count) goto cleanup;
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
        VkClearColorValue color = {.float32 = {32.0f / 255, 192.0f / 255, 64.0f / 255, 1.0f}};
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
    if (confirmPresent(device, swapchain, connection, xwindow, display, window,
                       extent, red, green, blue)) goto cleanup;
    status = 0;
cleanup:
    /* A submitted frame may still reference every object below after a later
     * operation fails. Drain the device before releasing partial resources. */
    vkDeviceWaitIdle(device);
    if (available) vkDestroySemaphore(device, available, NULL);
    if (complete) vkDestroySemaphore(device, complete, NULL);
    if (pool) vkDestroyCommandPool(device, pool, NULL);
    if (swapchain) vkDestroySwapchainKHR(device, swapchain, NULL);
    if (surface) vkDestroySurfaceKHR(instance, surface, NULL);
    if (window) XDestroyWindow(display, window);
    if (display) XCloseDisplay(display);
    if (xwindow) { xcb_destroy_window(connection, xwindow); xcb_flush(connection); }
    if (connection) xcb_disconnect(connection);
    if (!status) printf(xcb ? "VORTEK_XCB_PRESENT_OK frames=%u\n" : "VORTEK_PRESENT_OK frames=%u\n", frames);
    return status;
}

static int probe(int window, int zink, int dxvk2) {
    int status = 1;
    VkInstance instance = VK_NULL_HANDLE;
    VkDevice device = VK_NULL_HANDLE;
    VkBuffer buffer = VK_NULL_HANDLE;
    VkDeviceMemory allocation = VK_NULL_HANDLE;
    VkFence fence = VK_NULL_HANDLE;
    VkExtensionProperties *deviceExtensions = NULL;
    int xcb = zink || window == 2;
    window = window || zink;
    const char *engine = zink ? "mesa zink" : dxvk2 ? "DXVK" : NULL;
    uint32_t loaderVersion = VK_API_VERSION_1_0;
    PFN_vkEnumerateInstanceVersion enumerateVersion = (PFN_vkEnumerateInstanceVersion)
        vkGetInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceVersion");
    if (enumerateVersion) CHECK(enumerateVersion(&loaderVersion));
    printf("Vortek instance API: %u.%u.%u engine=%s\n", VK_VERSION_MAJOR(loaderVersion),
        VK_VERSION_MINOR(loaderVersion), VK_VERSION_PATCH(loaderVersion), engine ? engine : "probe");
    if ((zink || dxvk2) && loaderVersion < VK_API_VERSION_1_1) {
        fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:Vulkan-1.1-instance\n"); status = 2; goto cleanup;
    }
    const char *extensions[] = {VK_KHR_SURFACE_EXTENSION_NAME,
        xcb ? VK_KHR_XCB_SURFACE_EXTENSION_NAME : VK_KHR_XLIB_SURFACE_EXTENSION_NAME};
    if (window) {
        uint32_t availableCount = 0;
        CHECK(vkEnumerateInstanceExtensionProperties(NULL, &availableCount, NULL));
        VkExtensionProperties *available = calloc(availableCount ? availableCount : 1, sizeof(*available));
        if (!available) goto cleanup;
        VkResult enumerated = vkEnumerateInstanceExtensionProperties(NULL, &availableCount, available);
        int found[2] = {0};
        if (enumerated == VK_SUCCESS)
            for (uint32_t i = 0; i < availableCount; i++)
                for (unsigned j = 0; j < 2; j++)
                    if (!strcmp(available[i].extensionName, extensions[j])) found[j] = 1;
        free(available);
        if (!found[0] || !found[1]) {
            fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:%s\n", !found[0] ? extensions[0] : extensions[1]);
            status = 2; goto cleanup;
        }
    }
    VkApplicationInfo app = {.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO,
        .pApplicationName = "Termux Vortek probe", .pEngineName = engine,
        .engineVersion = dxvk2 ? VK_MAKE_VERSION(2, 0, 0) : 0,
        .apiVersion = loaderVersion < VK_API_VERSION_1_3 ? loaderVersion : VK_API_VERSION_1_3};
    VkInstanceCreateInfo ci = {.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO, .pApplicationInfo = &app,
        .enabledExtensionCount = window ? 2 : 0, .ppEnabledExtensionNames = window ? extensions : NULL};
    CHECK(vkCreateInstance(&ci, NULL, &instance));
    uint32_t count = 0;
    CHECK(vkEnumeratePhysicalDevices(instance, &count, NULL));
    if (count != 1) { fprintf(stderr, "Vortek probe: expected one selected device, got %u\n", count); goto cleanup; }
    VkPhysicalDevice gpu;
    CHECK(vkEnumeratePhysicalDevices(instance, &count, &gpu));
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(gpu, &properties);
    printf("Vortek device: %s api=%u.%u.%u vendor=0x%x type=%d\n", properties.deviceName,
        VK_VERSION_MAJOR(properties.apiVersion), VK_VERSION_MINOR(properties.apiVersion),
        VK_VERSION_PATCH(properties.apiVersion), properties.vendorID, properties.deviceType);
    if (!strstr(properties.deviceName, "Vortek") || properties.deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU)
        goto cleanup;
    VkPhysicalDeviceFeatures features;
    vkGetPhysicalDeviceFeatures(gpu, &features);
    printf("Vortek feature: shaderInt64=%u shaderFloat64=%u sparseBinding=%u\n",
        features.shaderInt64, features.shaderFloat64, features.sparseBinding);
    CHECK(vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, NULL));
    deviceExtensions = calloc(count ? count : 1, sizeof(*deviceExtensions));
    if (!deviceExtensions) goto cleanup;
    CHECK(vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, deviceExtensions));
    int robustness2 = 0;
    const char *required[] = {"VK_KHR_maintenance1", "VK_KHR_create_renderpass2",
        "VK_KHR_imageless_framebuffer", "VK_KHR_descriptor_update_template"};
    const uint32_t promoted[] = {VK_API_VERSION_1_1, VK_API_VERSION_1_2,
        VK_API_VERSION_1_2, VK_API_VERSION_1_1};
    int supported[4] = {0};
    for (uint32_t i = 0; i < count; i++) {
        printf("Vortek extension: %s\n", deviceExtensions[i].extensionName);
        if (!strcmp(deviceExtensions[i].extensionName, "VK_EXT_robustness2")) robustness2 = 1;
        for (unsigned j = 0; j < 4; j++)
            if (!strcmp(deviceExtensions[i].extensionName, required[j])) supported[j] = 1;
    }
    free(deviceExtensions); deviceExtensions = NULL;
    if (zink) {
        printf("Vortek Zink requirements: engine=mesa-zink Mesa=24.1.7 descriptors=lazy\n");
        int missing = 0;
        for (unsigned j = 0; j < 4; j++) {
            if (!supported[j] && properties.apiVersion < promoted[j]) {
                fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:%s selected=Zink-24.1.7\n", required[j]);
                missing = 1;
            }
        }
        if (missing) { status = 2; goto cleanup; }
    }
    if (dxvk2 && !robustness2) {
        fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:VK_EXT_robustness2 selected=DXVK-2-or-newer\n");
        status = 2; goto cleanup;
    }
    if (zink || dxvk2) {
        VkPhysicalDeviceRobustness2FeaturesEXT rb2 = {.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_FEATURES_EXT};
        VkPhysicalDeviceTimelineSemaphoreFeatures timeline = {.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES,
            .pNext = robustness2 ? &rb2 : NULL};
        VkPhysicalDeviceImagelessFramebufferFeatures imageless = {.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_IMAGELESS_FRAMEBUFFER_FEATURES,
            .pNext = &timeline};
        VkPhysicalDeviceFeatures2 queried = {.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext = &imageless};
        PFN_vkGetPhysicalDeviceFeatures2 getFeatures = (PFN_vkGetPhysicalDeviceFeatures2)vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2");
        if (!getFeatures) getFeatures = (PFN_vkGetPhysicalDeviceFeatures2)vkGetInstanceProcAddr(instance, "vkGetPhysicalDeviceFeatures2KHR");
        if (!getFeatures) { status = 2; goto cleanup; }
        getFeatures(gpu, &queried);
        printf("Vortek feature: imagelessFramebuffer=%u timelineSemaphore=%u nullDescriptor=%u robustBufferAccess2=%u\n",
            imageless.imagelessFramebuffer, timeline.timelineSemaphore, rb2.nullDescriptor, rb2.robustBufferAccess2);
        if ((zink && (!imageless.imagelessFramebuffer || !timeline.timelineSemaphore)) ||
            (dxvk2 && (!rb2.nullDescriptor || !rb2.robustBufferAccess2))) {
            fprintf(stderr, "VORTEK_REQUIREMENT_MISSING:feature-chain selected=%s\n", dxvk2 ? "DXVK-2-or-newer" : "Zink-24.1.7");
            status = 2; goto cleanup;
        }
    }
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, NULL);
    if (!count || count > 256) goto cleanup;
    VkQueueFamilyProperties queues[256];
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
    uint32_t family = 0;
    while (family < count && !(queues[family].queueFlags & VK_QUEUE_GRAPHICS_BIT)) family++;
    if (family == count) goto cleanup;
    float priority = 1.0f;
    VkDeviceQueueCreateInfo qi = {.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueFamilyIndex = family, .queueCount = 1, .pQueuePriorities = &priority};
    const char *swapchain = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    VkDeviceCreateInfo di = {.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO, .queueCreateInfoCount = 1,
        .pQueueCreateInfos = &qi, .enabledExtensionCount = window ? 1 : 0,
        .ppEnabledExtensionNames = window ? &swapchain : NULL};
    CHECK(vkCreateDevice(gpu, &di, NULL, &device));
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
    if (type == memory.memoryTypeCount) goto cleanup;
    VkMemoryAllocateInfo mi = {.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO,
        .allocationSize = requirements.size, .memoryTypeIndex = type};
    CHECK(vkAllocateMemory(device, &mi, NULL, &allocation));
    CHECK(vkBindBufferMemory(device, buffer, allocation, 0));
    void *mapped;
    CHECK(vkMapMemory(device, allocation, 0, 4096, 0, &mapped));
    memset(mapped, 0x5a, 4096);
    vkUnmapMemory(device, allocation);
    VkQueue queue;
    vkGetDeviceQueue(device, family, 0, &queue);
    VkFenceCreateInfo fi = {.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO};
    CHECK(vkCreateFence(device, &fi, NULL, &fence));
    VkSubmitInfo submit = {.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO};
    CHECK(vkQueueSubmit(queue, 1, &submit, fence));
    CHECK(vkWaitForFences(device, 1, &fence, VK_TRUE, 5000000000ULL));
    vkDestroyFence(device, fence, NULL); fence = VK_NULL_HANDLE;
    vkDestroyBuffer(device, buffer, NULL); buffer = VK_NULL_HANDLE;
    vkFreeMemory(device, allocation, NULL); allocation = VK_NULL_HANDLE;
    puts("VORTEK_DEVICE_MEMORY_SUBMIT_OK");
    if (window && present(instance, gpu, device, family, queue, xcb, zink ? 1 : 12)) goto cleanup;
    CHECK(vkDeviceWaitIdle(device));
    status = 0;
cleanup:
    free(deviceExtensions);
    if (device) {
        vkDeviceWaitIdle(device);
        if (fence) vkDestroyFence(device, fence, NULL);
        if (buffer) vkDestroyBuffer(device, buffer, NULL);
        if (allocation) vkFreeMemory(device, allocation, NULL);
        vkDestroyDevice(device, NULL);
    }
    if (instance) vkDestroyInstance(instance, NULL);
    if (!status) puts("VORTEK_PROBE_OK");
    return status;
}

int main(int argc, char **argv) {
    setvbuf(stdout, NULL, _IONBF, 0);
    if (argc == 1) return probe(0, 0, 0);
    if (argc != 2) return 64;
    if (!strcmp(argv[1], "--present")) return probe(1, 0, 0);
    if (!strcmp(argv[1], "--present-xcb")) return probe(2, 0, 0);
    if (!strcmp(argv[1], "--dxvk2")) return probe(0, 0, 1);
    if (!strcmp(argv[1], "--zink")) return probe(0, 1, 0);
    if (!strcmp(argv[1], "--zink-dxvk2")) {
        /* Each engine has a different extension filter in the Vortek server. */
        int result = probe(0, 1, 0);
        return result ? result : probe(0, 0, 1);
    }
    return 64;
}
