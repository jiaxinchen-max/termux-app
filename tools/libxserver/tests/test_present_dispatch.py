"""Exercise the production async Present dispatcher with a synthetic transport."""
from pathlib import Path
import os
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]

class PresentDispatchTest(unittest.TestCase):
    def test_failures_remain_observable_by_a_following_acquire(self):
        source = (ROOT / 'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/request_handler.c').read_text()
        start = source.index('void vt_handle_vkQueuePresentKHR(')
        function = source[start:source.index('\nvoid ', start + 1)]
        harness = r'''
#include <assert.h>
#include <stdint.h>
#include <stdbool.h>
#include <stddef.h>
typedef int VkResult;
#define VK_SUCCESS 0
#define VK_TIMEOUT 2
#define VK_ERROR_DEVICE_LOST -4
#define VK_ERROR_SURFACE_LOST_KHR -1000000000
struct VkContext { int status; void *inputBuffer, *memoryPool; };
typedef struct VkContext VkContext;
typedef struct { void *device; bool presentFailed; } XWindowSwapchain;
typedef struct { unsigned swapchainCount, waitSemaphoreCount; void **pSwapchains; void *pWaitSemaphores; unsigned *pImageIndices; } VkPresentInfoKHR;
static VkPresentInfoKHR packet;
static int syncResult, waits, presents;
static void vt_unserialize_VkPresentInfoKHR(VkPresentInfoKHR *info, void *input, void *pool) {
 (void)input; (void)pool; *info=packet;
}
static VkResult XWindowSwapchain_waitPresent(XWindowSwapchain *chain,unsigned count,void *sems) {
 (void)chain; assert(count==2 && sems); waits++; return syncResult;
}
static VkResult XWindowSwapchain_presentImage(XWindowSwapchain *chain,unsigned index) {
 (void)chain; assert(index<=1); presents++; return VK_SUCCESS;
}
''' + function + r'''
int main(void) {
 VkContext context={0};
 XWindowSwapchain a={.device=(void*)1}, b={.device=(void*)1};
 void *chains[]={&a,&b}; unsigned indices[]={0,1};
 packet=(VkPresentInfoKHR){.swapchainCount=2,.waitSemaphoreCount=2,.pSwapchains=chains,.pWaitSemaphores=indices,.pImageIndices=indices};
 syncResult=VK_TIMEOUT; vt_handle_vkQueuePresentKHR(&context);
 assert(waits==1 && !presents && a.presentFailed && b.presentFailed);
 assert(context.status==VK_SUCCESS); /* Next Acquire must still be dispatched. */
 a.presentFailed=b.presentFailed=false; waits=presents=0; syncResult=VK_SUCCESS;
 vt_handle_vkQueuePresentKHR(&context);
 assert(waits==1 && presents==2 && !context.status); /* Consume semaphore batch once. */
 return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            src = Path(directory) / 'dispatch.c'
            src.write_text(harness)
            binary = Path(directory) / 'dispatch'
            subprocess.run([os.environ.get('CC', 'cc'), '-std=gnu11', '-Wall', '-Wextra', '-Werror',
                            str(src), '-o', str(binary)], check=True)
            subprocess.run([str(binary)], check=True)

if __name__ == '__main__':
    unittest.main()
