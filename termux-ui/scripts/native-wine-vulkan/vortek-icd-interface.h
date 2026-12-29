#ifndef TERMUX_VORTEK_ICD_INTERFACE_H
#define TERMUX_VORTEK_ICD_INTERFACE_H

#include <stdatomic.h>

/* Interface 5 includes physical-device lookup and Vulkan 1.1 instance semantics.
 * Negotiation must work before any broker connection has been established. */
static atomic_uint vortekLoaderInterface;

VkResult vk_icdNegotiateLoaderICDInterfaceVersion(uint32_t *version) {
    if (!version) return VK_ERROR_INITIALIZATION_FAILED;
    if (*version > 5) *version = 5;
    atomic_store(&vortekLoaderInterface, *version);
    return VK_SUCCESS;
}

static bool vortekPhysicalCommand(const char *name) {
    return name && (!strncmp(name, "vkGetPhysicalDevice", 19) ||
        !strcmp(name, "vkCreateDevice") ||
        !strcmp(name, "vkEnumerateDeviceExtensionProperties") ||
        !strcmp(name, "vkEnumerateDeviceLayerProperties"));
}

PFN_vkVoidFunction vk_icdGetPhysicalDeviceProcAddr(VkInstance instance, const char *name) {
    if (!instance || !vortekPhysicalCommand(name)) return NULL;
    return findVkDispatchFuncWithName(name);
}

PFN_vkVoidFunction vk_icdGetInstanceProcAddr(VkInstance instance, const char *name) {
    if (!name) return NULL;
    if (!instance && strcmp(name, "vkCreateInstance") &&
        strcmp(name, "vkEnumerateInstanceVersion") &&
        strcmp(name, "vkEnumerateInstanceExtensionProperties") &&
        strcmp(name, "vkEnumerateInstanceLayerProperties") &&
        strcmp(name, "vkGetInstanceProcAddr")) return NULL;
    return findVkDispatchFuncWithName(name);
}

#endif
