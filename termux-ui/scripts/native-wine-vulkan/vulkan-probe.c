/* Real loader/device/X11-or-Win32/swapchain probe. Uses existing Khronos headers. */
#define VK_NO_PROTOTYPES
#include "vulkan_core.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#ifdef _WIN32
#include <windows.h>
typedef struct { VkStructureType sType; const void *pNext; VkFlags flags; HINSTANCE hinstance; HWND hwnd; } SurfaceInfo;
#else
#include <dlfcn.h>
#include <X11/Xlib.h>
typedef struct { VkStructureType sType; const void *pNext; VkFlags flags; Display *dpy; Window window; } SurfaceInfo;
#endif
typedef VkResult (VKAPI_PTR *CreateSurface)(VkInstance, const SurfaceInfo *, const VkAllocationCallbacks *, VkSurfaceKHR *);
#define CHECK(call) do { VkResult r = (call); if (r != VK_SUCCESS) { fprintf(stderr, "%s: %d\n", #call, r); return 10; } } while (0)
#define LOAD(name) PFN_##name name = (PFN_##name)get(instance, #name); if (!name) { fprintf(stderr, "missing %s\n", #name); return 11; }

int main(int argc, char **argv)
{
    setvbuf(stdout, NULL, _IONBF, 0);
    int surface_test = argc < 2 || strcmp(argv[1], "--no-surface");
#ifdef _WIN32
    HMODULE library = LoadLibraryA("vulkan-1.dll");
    PFN_vkGetInstanceProcAddr get = library ? (PFN_vkGetInstanceProcAddr)GetProcAddress(library, "vkGetInstanceProcAddr") : NULL;
    const char *platform = "VK_KHR_win32_surface";
#else
    void *library = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_LOCAL);
    PFN_vkGetInstanceProcAddr get = library ? (PFN_vkGetInstanceProcAddr)dlsym(library, "vkGetInstanceProcAddr") : NULL;
    const char *platform = "VK_KHR_xlib_surface";
#endif
    if (!get) { fprintf(stderr, "Vulkan loader unavailable\n"); return 12; }
    VkInstance instance = VK_NULL_HANDLE;
    LOAD(vkCreateInstance);
    const char *extensions[] = {"VK_KHR_surface", platform};
    VkApplicationInfo application = {VK_STRUCTURE_TYPE_APPLICATION_INFO};
    application.pApplicationName = "IDAP Vulkan compatibility probe";
    application.apiVersion = VK_MAKE_VERSION(1, 1, 0);
    VkInstanceCreateInfo create = {VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    create.pApplicationInfo = &application;
    create.enabledExtensionCount = surface_test ? 2 : 0;
    create.ppEnabledExtensionNames = extensions;
    CHECK(vkCreateInstance(&create, NULL, &instance));
    LOAD(vkEnumeratePhysicalDevices); LOAD(vkGetPhysicalDeviceProperties); LOAD(vkDestroyInstance);
    uint32_t count = 0;
    CHECK(vkEnumeratePhysicalDevices(instance, &count, NULL));
    if (!count || count > 64) return 13;
    VkPhysicalDevice physical[64];
    CHECK(vkEnumeratePhysicalDevices(instance, &count, physical));
    VkPhysicalDeviceProperties properties;
    vkGetPhysicalDeviceProperties(physical[0], &properties);
    printf("GPU=%s vendor=%x device=%x api=%u.%u.%u driver=%u\n", properties.deviceName,
           properties.vendorID, properties.deviceID, VK_VERSION_MAJOR(properties.apiVersion),
           VK_VERSION_MINOR(properties.apiVersion), VK_VERSION_PATCH(properties.apiVersion), properties.driverVersion);
    if (!surface_test) { vkDestroyInstance(instance, NULL); puts("DEVICE_ENUMERATION_SUCCEEDED"); return 0; }
    SurfaceInfo surface_info = {0};
#ifdef _WIN32
    HINSTANCE module = GetModuleHandleA(NULL);
    WNDCLASSA cls = {0}; cls.lpfnWndProc = DefWindowProcA; cls.hInstance = module; cls.lpszClassName = "IdapVulkanProbe";
    if (!RegisterClassA(&cls)) return 14;
    HWND window = CreateWindowA(cls.lpszClassName, "IDAP Vulkan probe", WS_OVERLAPPEDWINDOW | WS_VISIBLE,
                                0, 0, 320, 240, NULL, NULL, module, NULL);
    surface_info.sType = (VkStructureType)1000009000;
    surface_info.hinstance = module; surface_info.hwnd = window;
    CreateSurface create_surface = (CreateSurface)get(instance, "vkCreateWin32SurfaceKHR");
#else
    Display *display = XOpenDisplay(NULL);
    if (!display) { fprintf(stderr, "X11 display unavailable\n"); return 14; }
    Window window = XCreateSimpleWindow(display, DefaultRootWindow(display), 0, 0, 320, 240, 0, 0, 0);
    XMapWindow(display, window); XSync(display, False);
    surface_info.sType = (VkStructureType)1000004000;
    surface_info.dpy = display; surface_info.window = window;
    CreateSurface create_surface = (CreateSurface)get(instance, "vkCreateXlibSurfaceKHR");
#endif
    if (!create_surface || !window) return 15;
    VkSurfaceKHR surface;
    CHECK(create_surface(instance, &surface_info, NULL, &surface));
    puts("SURFACE_CREATE_SUCCEEDED");
    LOAD(vkGetPhysicalDeviceQueueFamilyProperties); LOAD(vkGetPhysicalDeviceSurfaceSupportKHR);
    LOAD(vkGetPhysicalDeviceSurfaceCapabilitiesKHR); LOAD(vkGetPhysicalDeviceSurfaceFormatsKHR);
    LOAD(vkCreateDevice); LOAD(vkDestroyDevice); LOAD(vkDestroySurfaceKHR);
    uint32_t families = 0, family = UINT32_MAX;
    vkGetPhysicalDeviceQueueFamilyProperties(physical[0], &families, NULL);
    if (!families || families > 128) return 16;
    VkQueueFamilyProperties queues[128];
    vkGetPhysicalDeviceQueueFamilyProperties(physical[0], &families, queues);
    for (uint32_t i = 0; i < families; i++) {
        VkBool32 present = VK_FALSE;
        CHECK(vkGetPhysicalDeviceSurfaceSupportKHR(physical[0], i, surface, &present));
        if (present && (queues[i].queueFlags & VK_QUEUE_GRAPHICS_BIT)) { family = i; break; }
    }
    if (family == UINT32_MAX) return 17;
    float priority = 1.0f;
    VkDeviceQueueCreateInfo queue_info = {VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO};
    queue_info.queueFamilyIndex = family; queue_info.queueCount = 1; queue_info.pQueuePriorities = &priority;
    VkDeviceCreateInfo device_info = {VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO};
    device_info.queueCreateInfoCount = 1; device_info.pQueueCreateInfos = &queue_info;
    const char *swapchain_extension = "VK_KHR_swapchain";
    device_info.enabledExtensionCount = 1; device_info.ppEnabledExtensionNames = &swapchain_extension;
    VkDevice device;
    CHECK(vkCreateDevice(physical[0], &device_info, NULL, &device));
    LOAD(vkCreateSwapchainKHR); LOAD(vkDestroySwapchainKHR); LOAD(vkGetSwapchainImagesKHR);
    VkSurfaceCapabilitiesKHR caps;
    CHECK(vkGetPhysicalDeviceSurfaceCapabilitiesKHR(physical[0], surface, &caps));
    uint32_t format_count = 0;
    CHECK(vkGetPhysicalDeviceSurfaceFormatsKHR(physical[0], surface, &format_count, NULL));
    if (!format_count || format_count > 256) return 18;
    VkSurfaceFormatKHR formats[256];
    CHECK(vkGetPhysicalDeviceSurfaceFormatsKHR(physical[0], surface, &format_count, formats));
    VkSwapchainCreateInfoKHR swap = {VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR};
    swap.surface = surface; swap.minImageCount = caps.minImageCount;
    swap.imageFormat = formats[0].format == VK_FORMAT_UNDEFINED ? VK_FORMAT_B8G8R8A8_UNORM : formats[0].format;
    swap.imageColorSpace = formats[0].colorSpace;
    swap.imageExtent = caps.currentExtent;
    if (swap.imageExtent.width == UINT32_MAX) { swap.imageExtent.width = 320; swap.imageExtent.height = 240; }
    swap.imageArrayLayers = 1; swap.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    swap.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE; swap.preTransform = caps.currentTransform;
    swap.compositeAlpha = (VkCompositeAlphaFlagBitsKHR)(caps.supportedCompositeAlpha & (~caps.supportedCompositeAlpha + 1));
    swap.presentMode = VK_PRESENT_MODE_FIFO_KHR; swap.clipped = VK_TRUE;
    VkSwapchainKHR swapchain;
    CHECK(vkCreateSwapchainKHR(device, &swap, NULL, &swapchain));
    uint32_t images = 0;
    CHECK(vkGetSwapchainImagesKHR(device, swapchain, &images, NULL));
    if (!images) return 19;
    printf("SWAPCHAIN_CREATE_SUCCEEDED images=%u size=%ux%u\n", images, swap.imageExtent.width, swap.imageExtent.height);
    /* This probe creates a swapchain; it does not claim to test game rendering or presentation. */
    vkDestroySwapchainKHR(device, swapchain, NULL); vkDestroyDevice(device, NULL);
    vkDestroySurfaceKHR(instance, surface, NULL); vkDestroyInstance(instance, NULL);
#ifdef _WIN32
    DestroyWindow(window);
#else
    XDestroyWindow(display, window); XCloseDisplay(display);
#endif
    return 0;
}
