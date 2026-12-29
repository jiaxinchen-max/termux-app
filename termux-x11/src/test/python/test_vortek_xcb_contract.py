"""Execute the production XCB WSI and extension enumerator, including failures."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
CLIENT = ROOT / 'termux-ui/scripts/native-wine-vulkan'
BROKER = ROOT / 'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/include'


class VortekXcbContractTest(unittest.TestCase):
    def run_c(self, source, x11=False, libraries=()):
        with tempfile.TemporaryDirectory(prefix='vortek-xcb-test-') as directory:
            path = Path(directory)
            (path / 'test.c').write_text(source)
            subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror',
                            '-I', str(CLIENT), '-idirafter', str(BROKER), str(path / 'test.c'),
                            '-o', str(path / 'test')] + (['-lxcb'] if x11 else []) + list(libraries), check=True)
            server = None
            try:
                env = os.environ.copy()
                if x11:
                    server = subprocess.Popen(['Xvfb', '-displayfd', '1', '-screen', '0',
                                               '640x480x24', '-nolisten', 'tcp'], stdout=subprocess.PIPE)
                    env['DISPLAY'] = ':' + server.stdout.readline().decode().strip()
                subprocess.run([str(path / 'test')], env=env, check=True, timeout=15)
            finally:
                if server:
                    server.terminate()
                    server.wait(timeout=5)
                    server.stdout.close()

    def test_xcb_window_queue_validation_surface_identity_and_allocation_failure(self):
        self.run_c(r'''
#define VK_USE_PLATFORM_XCB_KHR
#include <vulkan/vulkan.h>
#include <assert.h>
#include <stdlib.h>
#include <string.h>
static VkQueueFlags flags = VK_QUEUE_GRAPHICS_BIT;
static unsigned queueQueries, allocations;
static int failObject, failHandle;
typedef struct { uint64_t id; } VkObject;
static void vt_call_vkGetPhysicalDeviceQueueFamilyProperties(VkPhysicalDevice gpu,
        uint32_t *count, VkQueueFamilyProperties *queues) {
    (void)gpu;
    queueQueries++;
    if (queues) queues[0] = (VkQueueFamilyProperties){.queueFlags = flags, .queueCount = 1};
    *count = 1;
}
static VkObject *VkObject_create(VkObjectType type, uint64_t id) {
    assert(type == VK_OBJECT_TYPE_SURFACE_KHR);
    if (failObject) return NULL;
    VkObject *object = malloc(sizeof(*object));
    object->id = id; allocations++; return object;
}
static void *VkObject_toHandle(VkObject *object) { return failHandle ? NULL : object; }
static void VkObject_free(VkObject *object) { allocations--; free(object); }
#include "vortek-xcb-wsi.h"
int main(void) {
    int selected;
    xcb_connection_t *connection = xcb_connect(NULL, &selected);
    assert(!xcb_connection_has_error(connection));
    xcb_screen_t *screen = xcb_setup_roots_iterator(xcb_get_setup(connection)).data;
    VkPhysicalDevice gpu = (VkPhysicalDevice)(uintptr_t)1;
    assert(vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 0, connection, screen->root_visual));
    assert(!vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 1, connection, screen->root_visual));
    flags = VK_QUEUE_TRANSFER_BIT;
    assert(!vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 0, connection, screen->root_visual));
    unsigned before = queueQueries;
    assert(!vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 0, connection, 0));
    assert(!vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 0, NULL, screen->root_visual));
    assert(queueQueries == before);
    xcb_window_t window = xcb_generate_id(connection);
    xcb_create_window(connection, XCB_COPY_FROM_PARENT, window, screen->root, 0, 0, 32, 32, 0,
        XCB_WINDOW_CLASS_INPUT_OUTPUT, screen->root_visual, 0, NULL);
    xcb_flush(connection);
    VkXcbSurfaceCreateInfoKHR info = {.sType = VK_STRUCTURE_TYPE_XCB_SURFACE_CREATE_INFO_KHR,
        .connection = connection, .window = window};
    VkSurfaceKHR surface = VK_NULL_HANDLE;
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, &info, NULL, &surface) == VK_SUCCESS);
    assert(((VkObject*)surface)->id == window);
    VkObject_free((VkObject*)surface);
    failObject = 1;
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, &info, NULL, &surface) == VK_ERROR_OUT_OF_HOST_MEMORY);
    assert(!surface);
    failObject = 0; failHandle = 1;
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, &info, NULL, &surface) == VK_ERROR_OUT_OF_HOST_MEMORY);
    assert(!surface && allocations == 0);
    failHandle = 0;
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, NULL, NULL, &surface) == VK_ERROR_INITIALIZATION_FAILED);
    assert(!surface);
    xcb_destroy_window(connection, window);
    xcb_flush(connection);
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, &info, NULL, &surface) == VK_ERROR_SURFACE_LOST_KHR);
    assert(!surface);
    xcb_connection_t *broken = xcb_connect("127.0.0.1:6553", NULL);
    assert(xcb_connection_has_error(broken));
    assert(!vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(gpu, 0, broken, screen->root_visual));
    info.connection = broken;
    assert(vt_call_vkCreateXcbSurfaceKHR(NULL, &info, NULL, &surface) == VK_ERROR_SURFACE_LOST_KHR);
    xcb_disconnect(broken); xcb_disconnect(connection);
    assert(!allocations);
}
''', x11=True)

    def test_instance_extension_count_capacity_errors_and_native_growth(self):
        self.run_c(r'''
#include <assert.h>
#include "instance_extensions.h"
static unsigned calls;
static int failure, growing;
static VkResult native(const char *layer, uint32_t *count, VkExtensionProperties *out) {
    assert(!layer); calls++;
    if (failure) return VK_ERROR_INITIALIZATION_FAILED;
    if (!out) { *count = 4; return VK_SUCCESS; }
    assert(*count == 4); /* Count query must never allocate the caller's capacity. */
    const char *names[] = {"VK_KHR_android_surface", "VK_EXT_debug_utils",
        "VK_KHR_surface", "VK_KHR_xlib_surface"};
    for (unsigned i = 0; i < 4; i++) strcpy(out[i].extensionName, names[i]);
    *count = 4;
    if (growing) { growing--; return VK_INCOMPLETE; }
    return VK_SUCCESS;
}
int main(void) {
    uint32_t count;
    VkExtensionProperties *out;
    assert(vortekInstanceExtensions(native, 0, &count, &out) == VK_SUCCESS);
    assert(count == 4 && !out);
    assert(vortekInstanceExtensions(native, 1, &count, &out) == VK_INCOMPLETE);
    assert(count == 1 && !strcmp(out[0].extensionName, "VK_EXT_debug_utils")); free(out);
    assert(vortekInstanceExtensions(native, 999, &count, &out) == VK_SUCCESS);
    assert(count == 4);
    for (unsigned i = 0; i < 3; i++) assert(!strcmp(out[i+1].extensionName, vortekDesktopExtensions[i]));
    free(out);
    failure = 1;
    assert(vortekInstanceExtensions(native, 999, &count, &out) == VK_ERROR_INITIALIZATION_FAILED);
    assert(!count && !out);
    failure = 0; growing = 1;
    assert(vortekInstanceExtensions(native, 4, &count, &out) == VK_SUCCESS); free(out);
    growing = 9; calls = 0;
    assert(vortekInstanceExtensions(native, 4, &count, &out) == VK_INCOMPLETE);
    assert(!count && !out && calls == 6);
}
''')

    def test_final_present_confirmation_consumes_errors_and_reads_actual_pixels(self):
        source = r'''
#define _DEFAULT_SOURCE
#define main original_probe_main
#define vkCreateFence testCreateFence
#define vkAcquireNextImageKHR testAcquire
#define vkWaitForFences testWaitFence
#define vkDestroyFence testDestroyFence
#define vkDeviceWaitIdle testIdle
#include "PROBE_SOURCE"
#undef main
#include <assert.h>
static VkResult acquireResult, waitResult, createResult;
static unsigned acquired, waited, destroyed, idled;
VkResult testCreateFence(VkDevice device, const VkFenceCreateInfo *info,
        const VkAllocationCallbacks *allocator, VkFence *fence) {
    (void)device; (void)allocator; assert(info->sType == VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
    if (createResult != VK_SUCCESS) return createResult;
    *fence = (VkFence)(uintptr_t)1; return VK_SUCCESS;
}
VkResult testAcquire(VkDevice device, VkSwapchainKHR swapchain, uint64_t timeout,
        VkSemaphore semaphore, VkFence fence, uint32_t *index) {
    (void)device; (void)swapchain;
    assert(timeout == 5000000000ULL && !semaphore && fence); acquired++;
    if (acquireResult == VK_SUCCESS) *index = 0;
    return acquireResult;
}
VkResult testWaitFence(VkDevice device, uint32_t count, const VkFence *fences,
        VkBool32 all, uint64_t timeout) {
    (void)device;assert(count == 1 && *fences && all && timeout == 5000000000ULL);
    waited++;return waitResult;
}
void testDestroyFence(VkDevice device, VkFence fence, const VkAllocationCallbacks *allocator) {
    (void)device;(void)allocator;assert(fence);destroyed++;
}
VkResult testIdle(VkDevice device) { (void)device;idled++;return VK_SUCCESS; }
static void reset(void) {
    acquired = waited = destroyed = idled = 0;
    createResult = acquireResult = waitResult = VK_SUCCESS;
}
int main(void) {
    Display *display = XOpenDisplay(NULL);assert(display);
    Window window = XCreateSimpleWindow(display, DefaultRootWindow(display), 0, 0, 32, 32, 0, 0, 0);
    XMapWindow(display, window);XSync(display, False);
    GC gc = XCreateGC(display, window, 0, NULL);
    VkExtent2D extent = {32,32};
    unsigned long red = 0xff0000, green = 0xff00, blue = 0xff;
    reset();acquireResult = VK_ERROR_DEVICE_LOST; /* Last asynchronous Present was rejected. */
    assert(confirmPresent(NULL, NULL, NULL, 0, display, window, extent, red, green, blue));
    assert(acquired == 1 && !waited && destroyed == 1 && idled == 1);
    reset();waitResult = VK_TIMEOUT;
    assert(confirmPresent(NULL, NULL, NULL, 0, display, window, extent, red, green, blue));
    assert(acquired == 1 && waited == 1 && destroyed == 1 && idled == 1);
    reset();createResult = VK_ERROR_OUT_OF_HOST_MEMORY;
    assert(confirmPresent(NULL, NULL, NULL, 0, display, window, extent, red, green, blue));
    assert(!acquired && !waited && !destroyed && idled == 1);
    reset(); /* EAGAIN/deferred frame leaves the window black: it must fail. */
    assert(confirmPresent(NULL, NULL, NULL, 0, display, window, extent, red, green, blue));
    assert(destroyed == 1 && idled == 1);
    XSetForeground(display, gc, 0x20c040);XFillRectangle(display, window, gc, 0, 0, 32, 32);XSync(display, False);
    reset();assert(!confirmPresent(NULL, NULL, NULL, 0, display, window, extent, red, green, blue));
    assert(acquired == 1 && waited == 1 && destroyed == 1 && idled == 1);
    XFreeGC(display, gc);XDestroyWindow(display, window);XCloseDisplay(display);
    int selected; xcb_connection_t *connection = xcb_connect(NULL, &selected);
    assert(!xcb_connection_has_error(connection));
    xcb_screen_t *screen = xcb_setup_roots_iterator(xcb_get_setup(connection)).data;
    xcb_window_t xid = xcb_generate_id(connection);
    xcb_create_window(connection, XCB_COPY_FROM_PARENT, xid, screen->root, 0, 0,
        32, 32, 0, XCB_WINDOW_CLASS_INPUT_OUTPUT, screen->root_visual, 0, NULL);
    xcb_map_window(connection, xid);
    xcb_gcontext_t xgc = xcb_generate_id(connection);uint32_t pixel = 0x20c040;
    xcb_create_gc(connection, xgc, xid, XCB_GC_FOREGROUND, &pixel);
    xcb_rectangle_t rectangle = {0,0,32,32};
    xcb_poly_fill_rectangle(connection, xid, xgc, 1, &rectangle);xcb_flush(connection);
    reset();assert(!confirmPresent(NULL, NULL, connection, xid, NULL, 0, extent, red, green, blue));
    assert(destroyed == 1 && idled == 1);
    pixel = 0x40c020; /* R/B swapped is a failed presentation too. */
    xcb_change_gc(connection, xgc, XCB_GC_FOREGROUND, &pixel);
    xcb_poly_fill_rectangle(connection, xid, xgc, 1, &rectangle);xcb_flush(connection);
    reset();assert(confirmPresent(NULL, NULL, connection, xid, NULL, 0, extent, red, green, blue));
    xcb_free_gc(connection, xgc);xcb_destroy_window(connection, xid);xcb_flush(connection);
    reset();assert(confirmPresent(NULL, NULL, connection, xid, NULL, 0, extent, red, green, blue));
    assert(destroyed == 1 && idled == 1);
    xcb_disconnect(connection);
    assert(pixelMatches(0x20c040, red, green, blue));
    assert(!pixelMatches(0x20c040, 0, green, blue));
}
'''
        self.run_c(source.replace('PROBE_SOURCE', str(ROOT / 'tools/wine/vortek-probes/probe.c')),
                   x11=True, libraries=['-l:libvulkan.so.1', '-lX11'])

    def test_real_probe_fails_before_calling_missing_xcb_entries(self):
        source = r'''#define _DEFAULT_SOURCE
#define main original_probe_main
#define vkGetInstanceProcAddr testGetProc
#define vkDeviceWaitIdle testWaitIdle
#define vkEnumerateInstanceExtensionProperties testEnumerate
#include "PROBE_SOURCE"
#undef main
#include <assert.h>
static unsigned waits;
static VkResult version(uint32_t *v) { *v = VK_API_VERSION_1_3; return VK_SUCCESS; }
PFN_vkVoidFunction testGetProc(VkInstance instance, const char *name) {
    if (!instance && !strcmp(name, "vkEnumerateInstanceVersion")) return (PFN_vkVoidFunction)version;
    return NULL;
}
VkResult testWaitIdle(VkDevice device) { (void)device; waits++; return VK_SUCCESS; }
VkResult testEnumerate(const char *layer, uint32_t *count, VkExtensionProperties *out) {
    (void)layer;
    if (out) strcpy(out[0].extensionName, "VK_KHR_surface");
    *count = 1; return VK_SUCCESS;
}
int main(void) {
    assert(present((VkInstance)(uintptr_t)1, NULL, NULL, 0, NULL, 1, 1) == 1);
    assert(waits == 1);
    assert(probe(0, 1, 0) == 2);
    assert(waits == 1);
}
'''
        self.run_c(source.replace('PROBE_SOURCE', str(ROOT / 'tools/wine/vortek-probes/probe.c')),
                   libraries=['-l:libvulkan.so.1', '-lX11', '-lxcb'])


if __name__ == '__main__':
    unittest.main()
