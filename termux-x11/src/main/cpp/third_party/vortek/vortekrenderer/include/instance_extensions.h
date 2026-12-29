#ifndef TERMUX_VORTEK_INSTANCE_EXTENSIONS_H
#define TERMUX_VORTEK_INSTANCE_EXTENSIONS_H

#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>

/* These WSI extensions are implemented by the client/broker XID path, not by
 * Android's ICD. Use the same list for enumeration and instance consumption. */
static const char *const vortekDesktopExtensions[] = {
    "VK_KHR_surface", "VK_KHR_xlib_surface", "VK_KHR_xcb_surface"
};

static VkResult vortekInstanceExtensions(PFN_vkEnumerateInstanceExtensionProperties enumerate,
        uint32_t capacity, uint32_t *count, VkExtensionProperties **properties) {
    *count = 0;
    *properties = NULL;
    uint32_t nativeCount = 0;
    VkExtensionProperties *all = NULL;
    VkResult result = VK_INCOMPLETE;
    for (unsigned attempt = 0; attempt < 3; attempt++) {
        result = enumerate(NULL, &nativeCount, NULL);
        if (result != VK_SUCCESS) return result;
        if (nativeCount > UINT32_MAX - 3 ||
            (uint64_t)nativeCount + 3 > SIZE_MAX / sizeof(*all))
            return VK_ERROR_OUT_OF_HOST_MEMORY;
        all = calloc((size_t)nativeCount + 3, sizeof(*all));
        if (!all) return VK_ERROR_OUT_OF_HOST_MEMORY;
        result = enumerate(NULL, &nativeCount, all);
        if (result == VK_SUCCESS) break;
        free(all);
        all = NULL;
        if (result != VK_INCOMPLETE) return result;
    }
    if (!all) return result;
    uint32_t total = 0;
    for (uint32_t i = 0; i < nativeCount; i++) {
        if (!strcmp(all[i].extensionName, "VK_KHR_android_surface")) continue;
        bool desktop = false;
        for (unsigned j = 0; j < 3; j++)
            if (!strcmp(all[i].extensionName, vortekDesktopExtensions[j])) desktop = true;
        if (!desktop) all[total++] = all[i];
    }
    for (unsigned j = 0; j < 3; j++) {
        memset(&all[total], 0, sizeof(*all));
        strcpy(all[total].extensionName, vortekDesktopExtensions[j]);
        all[total++].specVersion = 1;
    }
    if (!capacity) {
        *count = total;
        free(all);
        return VK_SUCCESS;
    }
    *count = capacity < total ? capacity : total;
    *properties = all;
    return capacity < total ? VK_INCOMPLETE : VK_SUCCESS;
}

#endif
