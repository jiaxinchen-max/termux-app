# Vortek compatibility ports

Pinned sources, original SHA-256 hashes and local changes are recorded in
`UPSTREAM.json`. This directory ports algorithms into the existing renderer;
it does not contain or load the upstream Vulkan ICD/Mesa runtime.

- `bcdec.h`: Sergii Kudlai's bcdec, MIT license option (notice at the end of the
  source), as shipped by bionic-vulkan-wrapper v0.0.5r5. ARM signed-char casts are
  explicit. The renderer uses its BC1–7 block algorithms.
- `bc6.comp`, `bc7.comp`, `s3tc.comp`, `bitextract.h`: Hans-Kristian Arntzen's MIT-licensed
  compute decoders, adapted upstream by Lee Gao. Original notices are retained.
  Local changes fix edge workgroup synchronization, retain sRGB encoded bytes
  for sRGB image sampling, and return zero for reserved modes.
- `bc_luts.h`: only the lookup constants and their population helpers from that
  release's `wrapper_private.h`, without any Mesa runtime dependencies.
- `compute_shader_mode.h`: upstream build-generated default include (a commented
  define), retaining storage-buffer output during shader regeneration.
- `bc_shaders.h`: generated Vulkan 1.1 bytecode. Regenerate with
  `python tools/vortek/generate-bc-shaders.py --glslang /path/to/glslangValidator`
  using glslang 15.2.0 (Debian package 15.1.0+1.4.309.0-1).
- `spirv-tools-*.tar.xz`: Android API 26 static build inputs, built on the remote
  component compiler with NDK 25.1.8937393. Source is the pinned SPIRV-Tools fork
  and SPIRV-Headers. Both use Apache-2.0; the full Tools license accompanies each
  archive. Only headers and static libraries are included, not executables or
  tests. Rebuild with `tools/vortek/build-spirv-tools.sh ABI /absolute/output.tar.xz`.
  CMake verifies each archive checksum and unpacks it into the build directory.
  These archives are not Android runtime assets and are not copied into APKs.

## Runtime boundaries

BC1–7 CPU decode preserves UNORM/SNORM/sRGB/HDR semantics. Large CPU uploads
use up to four joined workers with disjoint block-row stripes. CPU uploads read
host-backed buffers at submission time; buffers usable as shader storage or
explicitly written by GPU commands are rejected by this path. Output staging
belongs to its recorded command buffer, survives repeated submissions, and is
released on reset/free/pool/device cleanup. A changed source on resubmission
waits for previous readers before rewriting CPU staging. An unchanged source
reuses its immutable decoded output. This is a command-local cache. The old
unused `com.winlator` disk-cache path is not used by the Termux implementation.

Each emulated image owns compressed shadow storage. Uploads preserve original
blocks, image-to-image copies update both the decoded image and compressed
shadow, and image-to-buffer copies return compressed blocks at the requested
mip/layer/3D offset and row stride (including v2 copy commands). Copies that
reinterpret a different BC codec or cross native/emulated block representations
fail explicitly. Extra memory is the encoded texture size, in addition to the
decoded image and upload staging. Shadow transfers carry their own dependencies.
View-format lists are mapped consistently during creation and query2; extension
chains with no defined mapped semantics (such as external image memory) fail
instead of claiming success for a different image.

BC1–7 GPU decode runs at the original copy position, in a primary command
buffer on a compute-capable queue, before the application uses compute state or
push constants. It copies the source into private storage, dispatches, then
copies the decoded bytes into the image with explicit buffer barriers. It
supports single-layer 2D copies with offsets, mip levels, row stride and edges.
Array/3D/secondary/simultaneous-use uploads use the CPU algorithm, requiring a host-backed source. Eligible GPU uploads do not require a shared FD, including BC1–5 sources written by earlier GPU commands. Once a GPU job
starts recording, errors abort that submission; no hidden backend/D3D switch
is made. Raw compressed-block reinterpretation, sparse/linear mapped compressed
images and storage/attachment emulation are not advertised.

The existing ShaderInspector runs the spec-composite repair on proprietary
Mali, and optimization barriers on proprietary Mali/Qualcomm. Source/driver/
engine/pass information is logged. Results are validated and failure is explicit.
No clip/geometry shader deletion or additional feature claims are imported.

## Executable verification

- `python -m unittest discover -s termux-ui/src/test/python -p test_vortek_bc_codec.py`
- Set `VORTEK_SPIRV_SOURCE` and `VORTEK_SPIRV_BUILD` to the pinned source and host
  build, then run `test_vortek_spirv_compat.py` with unittest discovery.
- Set `GLSLANG` to glslangValidator/glslang, `VORTEK_TEST_OUT`, `JAVA_HOME` and a real `VK_DRIVER_FILES`, then run
  `tools/vortek/test-decoder.sh` for GPU/CPU image readback comparisons and
  lifecycle/failure checks. Set `ANDROID_NDK_HOME`, pass `android`, then copy the
  executable to a test device and run it. This does not require installing APKs.

Adreno or Lavapipe results do not establish Mali-specific driver behavior or
performance. Real Mali validation remains separate.

## BC1–5 GPU upload follow-up

The S3TC port retains upstream workgroup/block loading and uses integer palettes
from the accompanying MIT-licensed bcdec for byte-exact CPU/GPU comparisons.
It stores encoded sRGB bytes and signed BC4/5 bytes, without float UNORM packing
or extra linearization. All edge invocations reach the shared-memory barrier.
A private transfer destination supplies storage input; application buffer usage
is unchanged. Buffer and upload failures report bounded stage-specific logs,
including output mapping, missing source binding/FD and invalid source range.

The Vulkan executable tests GPU-written sources with no shared FD, nonzero
source offsets, repeated submissions, partial mips and row stride for all BC
formats. Error injection distinguishes output mapping from source tracking
failures and checks that transfer-only queues never dispatch compute.
Standalone decoder verification does not establish full Wine game compatibility.

## Application command-state isolation

BC1–7 decode parameters live in an immutable, job-owned 48-byte std140 uniform
buffer at binding 3. Decoder dispatches never push constants into the application
command buffer. Graphics pipeline/descriptors/constants are checked by drawing
and reading pixels after GPU BC uploads through the real RPC handlers. Genuine
compute bindings/constants remain guarded (reason bits: pipeline=1, sets=2,
constants=4, push descriptors=8). ExecuteCommands invalidates primary binding
state; secondary resource and error tracking remains separate. Transfer-only,
simultaneous-use and secondary-buffer restrictions remain in place.
