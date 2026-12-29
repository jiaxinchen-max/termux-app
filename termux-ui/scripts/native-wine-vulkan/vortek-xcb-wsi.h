#ifndef TERMUX_VORTEK_XCB_WSI_H
#define TERMUX_VORTEK_XCB_WSI_H

#include <xcb/xcb.h>

/* The broker presents its XID-backed images on a graphics queue. Neither a
 * live X connection nor an arbitrary queue alone establishes WSI support. */
static VkBool32 vortekGraphicsQueue(VkPhysicalDevice gpu, uint32_t family) {
    uint32_t count = 0;
    vt_call_vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, NULL);
    if (family >= count) return VK_FALSE;
    VkQueueFamilyProperties *queues = calloc(count, sizeof(*queues));
    if (!queues) return VK_FALSE;
    vt_call_vkGetPhysicalDeviceQueueFamilyProperties(gpu, &count, queues);
    VkBool32 supported = family < count && queues[family].queueCount &&
        (queues[family].queueFlags & VK_QUEUE_GRAPHICS_BIT);
    free(queues);
    return supported;
}

static VkBool32 vortekXcbVisual(xcb_connection_t *connection, xcb_visualid_t id) {
    if (!connection || xcb_connection_has_error(connection)) return VK_FALSE;
    const xcb_setup_t *setup = xcb_get_setup(connection);
    if (!setup) return VK_FALSE;
    for (xcb_screen_iterator_t screen = xcb_setup_roots_iterator(setup);
         screen.rem; xcb_screen_next(&screen)) {
        for (xcb_depth_iterator_t depth = xcb_screen_allowed_depths_iterator(screen.data);
             depth.rem; xcb_depth_next(&depth)) {
            if (depth.data->depth != 24 && depth.data->depth != 32) continue;
            for (xcb_visualtype_iterator_t visual = xcb_depth_visuals_iterator(depth.data);
                 visual.rem; xcb_visualtype_next(&visual)) {
                const xcb_visualtype_t *v = visual.data;
                if (v->visual_id == id && v->_class == XCB_VISUAL_CLASS_TRUE_COLOR &&
                    v->red_mask == 0xff0000 && v->green_mask == 0xff00 && v->blue_mask == 0xff)
                    return VK_TRUE;
            }
        }
    }
    return VK_FALSE;
}

VkBool32 vt_call_vkGetPhysicalDeviceXcbPresentationSupportKHR(VkPhysicalDevice gpu,
        uint32_t family, xcb_connection_t *connection, xcb_visualid_t visual) {
    return vortekXcbVisual(connection, visual) && vortekGraphicsQueue(gpu, family);
}

VkResult vt_call_vkCreateXcbSurfaceKHR(VkInstance instance,
        const VkXcbSurfaceCreateInfoKHR *info, const VkAllocationCallbacks *allocator,
        VkSurfaceKHR *surface) {
    (void)instance;
    (void)allocator;
    if (!surface) return VK_ERROR_INITIALIZATION_FAILED;
    *surface = VK_NULL_HANDLE;
    if (!info || info->sType != VK_STRUCTURE_TYPE_XCB_SURFACE_CREATE_INFO_KHR || info->flags)
        return VK_ERROR_INITIALIZATION_FAILED;
    if (!info->connection || xcb_connection_has_error(info->connection) || !info->window)
        return VK_ERROR_SURFACE_LOST_KHR;
    xcb_generic_error_t *error = NULL;
    xcb_get_window_attributes_reply_t *attributes = xcb_get_window_attributes_reply(
        info->connection, xcb_get_window_attributes(info->connection, info->window), &error);
    VkBool32 valid = !error && attributes && attributes->_class == XCB_WINDOW_CLASS_INPUT_OUTPUT &&
        vortekXcbVisual(info->connection, attributes->visual);
    free(error);
    free(attributes);
    if (!valid) return VK_ERROR_SURFACE_LOST_KHR;
    VkObject *object = VkObject_create(VK_OBJECT_TYPE_SURFACE_KHR, info->window);
    if (!object) return VK_ERROR_OUT_OF_HOST_MEMORY;
    *surface = VkObject_toHandle(object);
    if (!*surface) {
        VkObject_free(object);
        return VK_ERROR_OUT_OF_HOST_MEMORY;
    }
    return VK_SUCCESS;
}

#endif
