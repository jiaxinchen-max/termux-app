"""Compile the actual device-destroy handler with a checked fake Vulkan device."""
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

class VortekNativeCleanupTest(unittest.TestCase):
    def test_decoder_is_destroyed_once_before_its_owner_device(self):
        if not shutil.which('cc'): self.skipTest('C compiler unavailable')
        root = Path(__file__).resolve().parents[4]
        source = (root / 'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer/src/request_handler.c').read_text()
        function = source.split('void vt_handle_vkDestroyDevice(VkContext* context) {',1)[1].split('\nvoid vt_handle_vkEnumerateInstanceVersion',1)[0]
        unit = r'''
#include <stdint.h>
#include <stdlib.h>
#include <assert.h>
typedef void *VkDevice;
typedef struct { VkDevice device; } TextureDecoder;
typedef struct { void *inputBuffer; int memoryPool; TextureDecoder *textureDecoder; } VkContext;
static int stage, freed;
static VkDevice owner = (void *)42;
static void vt_unserialize_vkDestroyDevice(VkDevice out,void *allocator,void *input,void *pool){(void)allocator;(void)input;(void)pool;*(uint64_t *)out=(uintptr_t)owner;}
static VkDevice VkObject_fromId(uint64_t id){return (void *)(uintptr_t)id;}
static void idle(VkDevice d){assert(d==owner);assert(stage==0);stage=1;}
static void TextureDecoder_destroy(TextureDecoder *decoder){assert(decoder->device==owner);assert(stage==1);stage=2;freed++;}
static void destroy(VkDevice d,void *a){(void)a;assert(d==owner);assert(stage==2);stage=3;}
static struct { void (*vkDeviceWaitIdle)(VkDevice); void (*vkDestroyDevice)(VkDevice,void *); } vulkanWrapper={idle,destroy};
void vt_handle_vkDestroyDevice(VkContext* context) {
''' + function + r'''
int main(void){
 TextureDecoder decoder={owner};VkContext c={.textureDecoder=&decoder};
 vt_handle_vkDestroyDevice(&c);assert(c.textureDecoder==NULL);assert(freed==1);assert(stage==3);
 /* A later device with no decoder must not destroy the old decoder again. */
 stage=2;vt_handle_vkDestroyDevice(&c);assert(freed==1);assert(stage==3);
 /* Another device does not own this decoder. */
 decoder.device=(void *)43;c.textureDecoder=&decoder;stage=2;
 vt_handle_vkDestroyDevice(&c);assert(c.textureDecoder==&decoder);assert(freed==1);
 return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory); (path/'test.c').write_text(unit)
            subprocess.run(['cc','-std=c11','-Wall','-Wextra','-Werror',str(path/'test.c'),'-o',str(path/'test')],check=True,capture_output=True)
            subprocess.run([str(path/'test')],check=True,timeout=3,capture_output=True)

if __name__ == '__main__': unittest.main()
