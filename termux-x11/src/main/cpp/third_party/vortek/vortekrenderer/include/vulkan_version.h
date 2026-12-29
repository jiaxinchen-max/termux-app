#ifndef VORTEK_VULKAN_VERSION_H
#define VORTEK_VULKAN_VERSION_H

#include <vulkan/vulkan.h>

/* Cap, never promote. Missing EnumerateInstanceVersion denotes Vulkan 1.0. */
static inline VkResult vortekInstanceVersion(PFN_vkEnumerateInstanceVersion query,
                                             uint32_t maximum, uint32_t *version) {
    uint32_t native = VK_API_VERSION_1_0;
    VkResult result = query ? query(&native) : VK_SUCCESS;
    if (result != VK_SUCCESS) return result;
    *version = native < maximum ? native : maximum;
    return VK_SUCCESS;
}

static inline uint32_t vortekDeviceVersion(uint32_t native, uint32_t maximum) {
    return native < maximum ? native : maximum;
}

#endif
