# Vortek renderer import

The `vortekrenderer/` and `winlator/` directories are imported from
[`brunodev85/winlator-app`](https://github.com/brunodev85/winlator-app),
revision `a030f552f452158a2db64fdb32b490fa19c0b48d`.

They retain their upstream LGPL-2.1 license.  The complete upstream source
for this exact revision remains available from that repository.

Local integration includes the X11 swapchain and resource-memory paths.
The Android hardware-buffer reference returned by the Termux:X11 callback is
retained for the Vulkan image lifetime and released during swapchain
destruction.  The private framework symbol `AHardwareBuffer_getFd` is removed:
host-visible allocations use public Vulkan external-FD/DMA-BUF mechanisms,
while AHardwareBuffer remains used for X11 swapchain presentation.

Compatibility algorithms are directly integrated into the existing renderer:
CPU BC1–7 decoding (including signed BC4/5 and half-float BC6H), BC6H/BC7
compute decoding, per-format queries and mapped views, command-local staging,
compressed copy/readback shadow buffers, and specialized SPIR-V passes.

`ported/UPSTREAM.json` pins the additional sources and reproducible static build
inputs. `ported/README.md` describes local changes and runtime boundaries.
The BC decoder selects the MIT license option in `ported/bcdec.h`. The compute
shaders and lookup tables retain their MIT notices. The custom SPIRV-Tools and
SPIRV-Headers use Apache-2.0; full licenses accompany the static input archives.
No whole upstream Vulkan ICD or Mesa runtime is imported.
