"""Fault injection at the built-in Xorg enqueue boundary, using production code."""
from pathlib import Path
import os
import shlex
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class BrokerPresentTest(unittest.TestCase):
    def test_enqueue_failure_releases_pending_references(self):
        source = (ROOT / 'termux-x11/src/main/cpp/lorie/vulkan_broker.c').read_text()
        function = source[source.index('int vulkanBrokerNotifyWindowContent('):]
        harness = r'''
#include <assert.h>
#include <errno.h>
#include <pthread.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdlib.h>
typedef unsigned XID;
typedef struct { int unused; } AHardwareBuffer;
struct BrokerWindowBuffer {
 struct BrokerWindowBuffer *next;
 bool released;
 unsigned windowId, presentRefs;
 AHardwareBuffer *hardwareBuffer;
 void *lorieBuffer;
};
struct WindowContentRequest { XID windowId; struct BrokerWindowBuffer *record; };
static struct { pthread_mutex_t lock; struct BrokerWindowBuffer *windowBuffers; }
 broker = { .lock = PTHREAD_MUTEX_INITIALIZER };
static struct { int (*present)(uint32_t, AHardwareBuffer *); } *windowProvider;
static bool running = true, failAllocation, failQueue, releaseDuringQueue;
static unsigned wakes, destroyed;
static void *queued;
static bool vulkanBrokerIsRunning(void) { return running; }
static void lorieWakeServer(void) { wakes++; }
static void unlinkWindowBufferLocked(struct BrokerWindowBuffer *record) {
 assert(broker.windowBuffers == record); broker.windowBuffers = record->next;
}
static void destroyWindowBuffer(void *buffer) { (void)buffer; destroyed++; }
static bool notifyWindowContentOnXorgThread(void *client, void *closure) {
 (void)client; (void)closure; return true;
}
static bool QueueWorkProc(bool (*work)(void *,void *), void *client, void *closure) {
 (void)work; (void)client;
 if (releaseDuringQueue) broker.windowBuffers->released = true;
 if (failQueue) return false;
 queued = closure; return true;
}
static void *testCalloc(size_t count, size_t size) {
 return failAllocation ? NULL : calloc(count, size);
}
#define calloc testCalloc
#define BROKER_LOG(...) ((void)0)
''' + function + r'''
int main(void) {
 AHardwareBuffer buffer = {0};
 struct BrokerWindowBuffer *record = malloc(sizeof(*record));
 *record = (struct BrokerWindowBuffer){.windowId=7,.hardwareBuffer=&buffer};
 broker.windowBuffers = record;
 running = false;
 assert(vulkanBrokerNotifyWindowContent(7,&buffer) == -EPIPE);
 running = true;
 assert(vulkanBrokerNotifyWindowContent(7,NULL) == -EINVAL);
 assert(vulkanBrokerNotifyWindowContent(8,&buffer) == -ENOENT);
 failAllocation = true;
 assert(vulkanBrokerNotifyWindowContent(7,&buffer) == -ENOMEM);
 assert(record->presentRefs == 0 && !wakes && !destroyed);
 failAllocation = false; failQueue = true;
 assert(vulkanBrokerNotifyWindowContent(7,&buffer) == -ENOMEM);
 assert(record->presentRefs == 0 && !wakes && !destroyed);
 failQueue = false;
 assert(vulkanBrokerNotifyWindowContent(7,&buffer) == 0);
 assert(record->presentRefs == 1 && wakes == 1 && queued);
 free(queued); record->presentRefs--; /* Synthetic completion. */
 failQueue = true; releaseDuringQueue = true;
 assert(vulkanBrokerNotifyWindowContent(7,&buffer) == -ENOMEM);
 assert(!broker.windowBuffers && destroyed == 1 && wakes == 1);
 return 0;
}
'''
        with tempfile.TemporaryDirectory() as directory:
            src = Path(directory) / 'broker.c'
            src.write_text(harness)
            binary = Path(directory) / 'broker'
            subprocess.run([os.environ.get('CC', 'cc'), '-std=gnu11', '-Wall', '-Wextra',
                            '-Werror', '-pthread', *shlex.split(os.environ.get('TEST_SANITIZERS', '')),
                            str(src), '-o', str(binary)], check=True)
            subprocess.run([str(binary)], check=True)


if __name__ == '__main__':
    unittest.main()
