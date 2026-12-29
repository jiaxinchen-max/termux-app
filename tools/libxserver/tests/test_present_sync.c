#include "xwindow_swapchain.h"
#include "vulkan_wrapper.h"
#include <assert.h>
#include <stdio.h>
#include <errno.h>
#include <stdarg.h>
VulkanWrapper vulkanWrapper;
static unsigned sequence;
static bool timeout;
static VkResult createFence(VkDevice device,const VkFenceCreateInfo *info,const VkAllocationCallbacks *alloc,VkFence *fence) {
    (void)device;(void)alloc;assert(info->sType==VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);assert(sequence++==0);*fence=(VkFence)9;return VK_SUCCESS;
}
static VkResult resetFences(VkDevice device,uint32_t count,const VkFence *fence) {
    (void)device;assert(count==1 && *fence==(VkFence)9);assert(sequence++==0);return VK_SUCCESS;
}
static VkResult submit(VkQueue queue,uint32_t count,const VkSubmitInfo *info,VkFence fence) {
    assert(sequence++==1 && queue==(VkQueue)5 && count==1 && fence==(VkFence)9);
    assert(info->waitSemaphoreCount==2 && info->pWaitSemaphores[0]==(VkSemaphore)1 && info->pWaitSemaphores[1]==(VkSemaphore)2);
    assert(info->pWaitDstStageMask[0]==VK_PIPELINE_STAGE_ALL_COMMANDS_BIT);
    return VK_SUCCESS;
}
static VkResult waitFence(VkDevice device,uint32_t count,const VkFence *fence,VkBool32 all,uint64_t duration) {
    (void)device;assert(sequence++==2 && count==1 && *fence==(VkFence)9 && all && duration==5000000000ULL);
    return timeout?VK_TIMEOUT:VK_SUCCESS;
}
int __android_log_print(int priority,const char *tag,const char *format,...) { (void)priority;(void)tag;(void)format;return 0; }
static uint64_t extent;
static unsigned extentCalls, presentCalls;
static int presentStatus;
static jlong windowExtent(JNIEnv *env, jobject object, jmethodID method, ...) {
    (void)env; (void)object; (void)method; extentCalls++; return (jlong)extent;
}
static jint windowPresent(JNIEnv *env, jobject object, jmethodID method, ...) {
    (void)env; (void)object; (void)method; presentCalls++; return presentStatus;
}
static void checkWindowCallbacks(void) {
    const struct JNINativeInterface_ functions={.CallLongMethod=windowExtent,.CallIntMethod=windowPresent};
    JNIEnv env=&functions;
    JMethods methods={.env=&env};
    XWindowSwapchain_Image images[2]={0};
    XWindowSwapchain sc={.imageCount=2,.images=images,.jmethods=&methods,.imageExtent={1366,768}};
    extent=((uint64_t)1366<<32)|768;
    uint32_t index=99;
    assert(XWindowSwapchain_acquireNextImage(&sc,0,0,0,&index)==VK_SUCCESS && index==0 && extentCalls==1);
    assert(XWindowSwapchain_acquireNextImage(&sc,0,0,0,&index)==VK_SUCCESS && index==1 && extentCalls==2);
    extent=((uint64_t)1920<<32)|1080;
    assert(XWindowSwapchain_acquireNextImage(&sc,0,0,0,&index)==VK_ERROR_OUT_OF_DATE_KHR && index==1);
    extent=0;
    assert(XWindowSwapchain_acquireNextImage(&sc,0,0,0,&index)==VK_ERROR_SURFACE_LOST_KHR);
    extent=((uint64_t)1366<<32)|768;
    presentStatus=-EAGAIN;
    assert(XWindowSwapchain_presentImage(&sc,0)==VK_NOT_READY && sc.presentResult==VK_SUCCESS);
    presentStatus=0;
    assert(XWindowSwapchain_presentImage(&sc,0)==VK_SUCCESS);
    const int errors[]={-ESTALE,-ENOENT,-ENOMEM,-EPIPE,-EIO};
    const VkResult results[]={VK_ERROR_OUT_OF_DATE_KHR,VK_ERROR_SURFACE_LOST_KHR,VK_ERROR_OUT_OF_HOST_MEMORY,VK_ERROR_DEVICE_LOST,VK_ERROR_DEVICE_LOST};
    for(unsigned i=0;i<sizeof(errors)/sizeof(errors[0]);i++) {
        sc.presentResult=VK_SUCCESS;presentStatus=errors[i];
        assert(XWindowSwapchain_presentImage(&sc,0)==results[i]);
        unsigned calls=presentCalls, queries=extentCalls;
        assert(XWindowSwapchain_acquireNextImage(&sc,0,0,0,&index)==results[i]);
        assert(XWindowSwapchain_presentImage(&sc,0)==results[i]);
        assert(calls==presentCalls && queries==extentCalls);
    }
}
int main(void) {
    checkWindowCallbacks();
    vulkanWrapper.vkCreateFence=createFence;vulkanWrapper.vkResetFences=resetFences;
    vulkanWrapper.vkQueueSubmit=submit;vulkanWrapper.vkWaitForFences=waitFence;
    XWindowSwapchain swapchain={.queue=(VkQueue)5,.device=(VkDevice)7};
    VkSemaphore semaphores[]={(VkSemaphore)1,(VkSemaphore)2};
    assert(XWindowSwapchain_waitPresent(&swapchain,2,semaphores)==VK_SUCCESS && sequence==3 && !swapchain.presentPending);
    sequence=0;assert(XWindowSwapchain_waitPresent(&swapchain,2,semaphores)==VK_SUCCESS && sequence==3);
    sequence=0;timeout=true;assert(XWindowSwapchain_waitPresent(&swapchain,2,semaphores)==VK_TIMEOUT);
    assert(swapchain.presentPending && swapchain.presentFailed);
    sequence=0;assert(XWindowSwapchain_waitPresent(&swapchain,2,semaphores)==VK_ERROR_DEVICE_LOST && sequence==0);
    puts("Vortek semaphore/fence/reuse tests: PASS");
}
