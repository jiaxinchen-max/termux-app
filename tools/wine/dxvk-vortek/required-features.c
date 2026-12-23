#include <vulkan/vulkan.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* Query the selected ICD, then ask that same ICD to create a device with
 * DXVK 2.3.1's core requirements. Never infer support from the API version. */
static void feature(const char *name, VkBool32 value, int required, int *missing) {
    printf("feature.%s=%u required=%d\n", name, value, required);
    if (required && !value) {
        printf("DXVK_REQUIRED_FEATURE_MISSING:%s\n", name);
        ++*missing;
    }
}

int main(void) {
    setvbuf(stdout, NULL, _IONBF, 0);
    VkApplicationInfo app = {.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO,
        .pApplicationName = "Termux DXVK 2.3.1 capability test",
        .pEngineName = "DXVK", .engineVersion = VK_MAKE_VERSION(2, 3, 1),
        .apiVersion = VK_API_VERSION_1_3};
    VkInstanceCreateInfo instanceInfo = {.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO,
        .pApplicationInfo = &app};
    VkInstance instance = VK_NULL_HANDLE;
    VkResult result = vkCreateInstance(&instanceInfo, NULL, &instance);
    printf("vkCreateInstance=%d\n", result);
    if (result != VK_SUCCESS) return 1;
    uint32_t count = 0;
    result = vkEnumeratePhysicalDevices(instance, &count, NULL);
    if (result != VK_SUCCESS || !count || count > 256) {
        vkDestroyInstance(instance, NULL);
        return 1;
    }
    VkPhysicalDevice *devices = calloc(count, sizeof(*devices));
    if (!devices) { vkDestroyInstance(instance, NULL); return 1; }
    result = vkEnumeratePhysicalDevices(instance, &count, devices);
    if (result != VK_SUCCESS || !count) {
        free(devices); vkDestroyInstance(instance, NULL); return 1;
    }
    VkPhysicalDevice gpu = devices[0];
    free(devices);
    VkPhysicalDeviceProperties props;
    vkGetPhysicalDeviceProperties(gpu, &props);
    printf("device=%s api=%u.%u.%u driver=%u vendor=0x%x\n", props.deviceName,
        VK_VERSION_MAJOR(props.apiVersion), VK_VERSION_MINOR(props.apiVersion),
        VK_VERSION_PATCH(props.apiVersion), props.driverVersion, props.vendorID);
    VkPhysicalDeviceVulkan13Features f13 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES};
    VkPhysicalDeviceVulkan12Features f12 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES, .pNext = &f13};
    VkPhysicalDeviceFeatures2 features = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext = &f12};
    vkGetPhysicalDeviceFeatures2(gpu, &features);
    int missing = 0;
    feature("robustBufferAccess", features.features.robustBufferAccess, 1, &missing);
    feature("vulkanMemoryModel", f12.vulkanMemoryModel, 1, &missing);
    feature("hostQueryReset", f12.hostQueryReset, 1, &missing);
    feature("timelineSemaphore", f12.timelineSemaphore, 1, &missing);
    feature("synchronization2", f13.synchronization2, 1, &missing);
    feature("dynamicRendering", f13.dynamicRendering, 1, &missing);
    feature("shaderInt64", features.features.shaderInt64, 0, &missing);
    /* Older native ICDs can implement extension structures while ignoring
     * the promoted aggregate structures. Keep both reports; never OR them
     * into an invented support result. */
    VkPhysicalDeviceDynamicRenderingFeatures dynamic = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DYNAMIC_RENDERING_FEATURES};
    VkPhysicalDeviceSynchronization2Features sync = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SYNCHRONIZATION_2_FEATURES,
        .pNext = &dynamic};
    VkPhysicalDeviceTimelineSemaphoreFeatures timeline = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_TIMELINE_SEMAPHORE_FEATURES,
        .pNext = &sync};
    VkPhysicalDeviceHostQueryResetFeatures host = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_HOST_QUERY_RESET_FEATURES,
        .pNext = &timeline};
    VkPhysicalDeviceVulkanMemoryModelFeatures memory = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_MEMORY_MODEL_FEATURES,
        .pNext = &host};
    VkPhysicalDeviceFeatures2 individual = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2, .pNext = &memory};
    vkGetPhysicalDeviceFeatures2(gpu, &individual);
    printf("individual.vulkanMemoryModel=%u\nindividual.hostQueryReset=%u\n"
        "individual.timelineSemaphore=%u\nindividual.synchronization2=%u\n"
        "individual.dynamicRendering=%u\n", memory.vulkanMemoryModel,
        host.hostQueryReset, timeline.timelineSemaphore,
        sync.synchronization2, dynamic.dynamicRendering);
    count = 0;
    result = vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, NULL);
    if (result != VK_SUCCESS || count > 4096) {
        vkDestroyInstance(instance, NULL); return 1;
    }
    VkExtensionProperties *extensions = calloc(count ? count : 1, sizeof(*extensions));
    if (!extensions) { vkDestroyInstance(instance, NULL); return 1; }
    result = vkEnumerateDeviceExtensionProperties(gpu, NULL, &count, extensions);
    int robustness2 = 0;
    if (result == VK_SUCCESS)
        for (uint32_t i = 0; i < count; ++i) {
            printf("extension.%s=1\n", extensions[i].extensionName);
            if (!strcmp(extensions[i].extensionName, VK_EXT_ROBUSTNESS_2_EXTENSION_NAME))
                robustness2 = 1;
        }
    free(extensions);
    if (result != VK_SUCCESS) { vkDestroyInstance(instance, NULL); return 1; }
    printf("extension.VK_EXT_robustness2=%d\n", robustness2);
    VkPhysicalDeviceRobustness2FeaturesEXT robust = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_ROBUSTNESS_2_FEATURES_EXT};
    if (robustness2) {
        VkPhysicalDeviceFeatures2 query = {.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2,
            .pNext = &robust};
        vkGetPhysicalDeviceFeatures2(gpu, &query);
    }
    feature("robustBufferAccess2", robust.robustBufferAccess2, 0, &missing);
    feature("nullDescriptor", robust.nullDescriptor, 0, &missing);

    count = 0;
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, NULL);
    if (!count || count > 256) { vkDestroyInstance(instance, NULL); return 1; }
    VkQueueFamilyProperties *queues = calloc(count, sizeof(*queues));
    if (!queues) { vkDestroyInstance(instance, NULL); return 1; }
    vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
    uint32_t family = 0;
    while (family < count && (!(queues[family].queueFlags & VK_QUEUE_GRAPHICS_BIT)
            || !queues[family].queueCount)) ++family;
    free(queues);
    if (family == count) { vkDestroyInstance(instance, NULL); return 1; }
    float priority = 1.0f;
    VkDeviceQueueCreateInfo queueInfo = {.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO,
        .queueFamilyIndex = family, .queueCount = 1, .pQueuePriorities = &priority};
    /* This is an actual request, not an altered support report. A conforming
     * ICD rejects an unsupported feature with VK_ERROR_FEATURE_NOT_PRESENT. */
    VkPhysicalDeviceVulkan13Features request13 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_3_FEATURES,
        .synchronization2 = VK_TRUE, .dynamicRendering = VK_TRUE};
    VkPhysicalDeviceVulkan12Features request12 = {
        .sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_VULKAN_1_2_FEATURES,
        .pNext = &request13, .vulkanMemoryModel = VK_TRUE,
        .hostQueryReset = VK_TRUE, .timelineSemaphore = VK_TRUE};
    VkPhysicalDeviceFeatures requestCore = {.robustBufferAccess = VK_TRUE};
    VkDeviceCreateInfo deviceInfo = {.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO,
        .pNext = &request12, .queueCreateInfoCount = 1, .pQueueCreateInfos = &queueInfo,
        .pEnabledFeatures = &requestCore};
    VkDevice device = VK_NULL_HANDLE;
    result = vkCreateDevice(gpu, &deviceInfo, NULL, &device);
    printf("vkCreateDevice.required=%d missing=%d\n", result, missing);
    if (result == VK_SUCCESS) vkDestroyDevice(device, NULL);
    vkDestroyInstance(instance, NULL);
    if (missing) return 2;
    if (result != VK_SUCCESS) return 1;
    puts("DXVK231_CORE_DEVICE_CREATE_OK_RENDERING_NOT_TESTED");
    return 0;
}
