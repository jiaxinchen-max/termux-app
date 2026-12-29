"""Compile production ICD/version helpers; no Vulkan driver or broker is required."""
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
INCLUDES = ROOT / 'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/include'
ICD = ROOT / 'termux-ui/scripts/native-wine-vulkan/vortek-icd-interface.h'


class VortekIcdContractTest(unittest.TestCase):
    def run_c(self, source):
        with tempfile.TemporaryDirectory(prefix='vortek-icd-test-') as folder:
            path = Path(folder)
            (path / 'test.c').write_text(source)
            subprocess.run(['cc', '-std=c11', '-Wall', '-Wextra', '-Werror',
                            '-I', str(INCLUDES), '-I', str(ICD.parent),
                            str(path / 'test.c'), '-o', str(path / 'test')], check=True)
            subprocess.run([str(path / 'test')], check=True, timeout=10)

    def test_versions_never_promote_devices_or_hide_loader_failure(self):
        self.run_c(r'''
#include <assert.h>
#include "vulkan_version.h"
static VkResult low(uint32_t *v) { *v = VK_API_VERSION_1_1; return VK_SUCCESS; }
static VkResult high(uint32_t *v) { *v = VK_API_VERSION_1_3; return VK_SUCCESS; }
static VkResult fail(uint32_t *v) { *v = 0; return VK_ERROR_INITIALIZATION_FAILED; }
int main(void) {
    uint32_t version = 99;
    assert(vortekInstanceVersion(NULL, VK_API_VERSION_1_3, &version) == VK_SUCCESS);
    assert(version == VK_API_VERSION_1_0);
    assert(vortekInstanceVersion(low, VK_API_VERSION_1_3, &version) == VK_SUCCESS);
    assert(version == VK_API_VERSION_1_1);
    assert(vortekInstanceVersion(high, VK_API_VERSION_1_2, &version) == VK_SUCCESS);
    assert(version == VK_API_VERSION_1_2);
    version = 99;
    assert(vortekInstanceVersion(fail, VK_API_VERSION_1_3, &version) == VK_ERROR_INITIALIZATION_FAILED);
    assert(version == 99);
    assert(vortekDeviceVersion(VK_API_VERSION_1_0, VK_API_VERSION_1_3) == VK_API_VERSION_1_0);
    assert(vortekDeviceVersion(VK_API_VERSION_1_3, VK_API_VERSION_1_2) == VK_API_VERSION_1_2);
    return 0;
}
''')

    def test_negotiation_and_lookup_obey_loader_contract_without_connecting(self):
        self.run_c(r'''
#include <assert.h>
#include <stdbool.h>
#include <stddef.h>
#include <string.h>
#include <vulkan/vulkan.h>
static void implementation(void) {}
static PFN_vkVoidFunction findVkDispatchFuncWithName(const char *name) {
    const char *implemented[] = {"vkCreateInstance", "vkGetInstanceProcAddr",
        "vkEnumerateInstanceVersion", "vkEnumerateInstanceExtensionProperties",
        "vkGetPhysicalDeviceProperties", "vkGetPhysicalDeviceProperties2KHR",
        "vkCreateDevice", "vkEnumerateDeviceExtensionProperties", "vkQueueSubmit"};
    for (unsigned i=0; i<sizeof(implemented)/sizeof(*implemented); i++)
        if (!strcmp(name, implemented[i])) return implementation;
    return NULL;
}
#include "vortek-icd-interface.h"
int main(void) {
    for (uint32_t offered=0; offered<100; offered++) {
        uint32_t accepted=offered;
        assert(vk_icdNegotiateLoaderICDInterfaceVersion(&accepted) == VK_SUCCESS);
        assert(accepted == (offered<5 ? offered : 5));
    }
    assert(vk_icdNegotiateLoaderICDInterfaceVersion(NULL) == VK_ERROR_INITIALIZATION_FAILED);
    VkInstance instance=(VkInstance)(uintptr_t)1;
    assert(vk_icdGetInstanceProcAddr(NULL, "vkCreateInstance"));
    assert(vk_icdGetInstanceProcAddr(NULL, "vkEnumerateInstanceVersion"));
    assert(!vk_icdGetInstanceProcAddr(NULL, "vkGetPhysicalDeviceProperties"));
    assert(!vk_icdGetInstanceProcAddr(instance, NULL));
    assert(!vk_icdGetPhysicalDeviceProcAddr(NULL, "vkGetPhysicalDeviceProperties"));
    assert(vk_icdGetPhysicalDeviceProcAddr(instance, "vkGetPhysicalDeviceProperties"));
    assert(vk_icdGetPhysicalDeviceProcAddr(instance, "vkGetPhysicalDeviceProperties2KHR"));
    assert(vk_icdGetPhysicalDeviceProcAddr(instance, "vkCreateDevice"));
    assert(!vk_icdGetPhysicalDeviceProcAddr(instance, "vkGetPhysicalDeviceUnknownEXT"));
    assert(!vk_icdGetPhysicalDeviceProcAddr(instance, "vkQueueSubmit"));
    assert(!vk_icdGetPhysicalDeviceProcAddr(instance, NULL));
    return 0;
}
''')


if __name__ == '__main__':
    unittest.main()
