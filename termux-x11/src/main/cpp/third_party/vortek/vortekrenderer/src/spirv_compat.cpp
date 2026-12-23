// SPDX-License-Identifier: MIT
// Adapter for Lee Gao's Apache-2.0 SPIRV-Tools passes, pinned in ported/UPSTREAM.json.
#include "spirv_compat.h"
#include <cstdlib>
#include <cstring>
#include <vector>
#include <spirv-tools/optimizer.hpp>
#include <spirv-tools/libspirv.hpp>
#ifdef __ANDROID__
#include <android/log.h>
#define COMPAT_LOG(...) __android_log_print(ANDROID_LOG_INFO, "Vortek", __VA_ARGS__)
#else
#include <cstdio>
#define COMPAT_LOG(...) do { std::fprintf(stderr, __VA_ARGS__); std::fprintf(stderr, "\n"); } while (0)
#endif

int VortekSpirv_rewrite(const uint32_t* code, size_t bytes, unsigned flags, uint32_t** result, size_t* resultBytes) {
    if (!result || !resultBytes) return -1;
    *result = nullptr; *resultBytes = 0;
    if (!code || bytes < 20 || bytes % 4 || code[0] != 0x07230203 || (flags & ~3u)) return -1;
    if (code[1] > 0x00010600 || code[1] < 0x00010000) return -1;
    spv_target_env env = code[1] >= 0x00010600 ? SPV_ENV_VULKAN_1_3 :
        code[1] >= 0x00010500 ? SPV_ENV_VULKAN_1_2 :
        code[1] >= 0x00010400 ? SPV_ENV_VULKAN_1_1_SPIRV_1_4 : SPV_ENV_VULKAN_1_1;
    spvtools::Optimizer optimizer(env);
    optimizer.SetMessageConsumer([](spv_message_level_t level, const char*, const spv_position_t& pos, const char* msg) {
        if (level <= SPV_MSG_WARNING) COMPAT_LOG("SPIR-V compatibility level=%d word=%zu: %s", level, pos.index, msg);
    });
    if (flags & VORTEK_SPIRV_FIX_SPEC_COMPOSITE) optimizer.RegisterPass(spvtools::CreateFixMaliSpecConstantCompositePass());
    if (flags & VORTEK_SPIRV_OPTIMIZATION_BARRIER) optimizer.RegisterPass(spvtools::CreateMaliOptimizationBarrierPass());
    spvtools::OptimizerOptions options;
    // Feature enablement belongs to vkCreateDevice, not this module-only pass.
    // Accept valid layouts/local-size forms whose feature state is not carried
    // by SPIR-V; the native driver still checks enabled device features.
    spvtools::ValidatorOptions validation;
    validation.SetRelaxBlockLayout(true);
    validation.SetScalarBlockLayout(true);
    validation.SetUniformBufferStandardLayout(true);
    validation.SetAllowLocalSizeId(true);
    options.set_validator_options(validation);
    /* The spec-composite pass repairs malformed composites. Validate the repaired
     * module, instead of rejecting that exact input before the repair can run. */
    options.set_run_validator(!(flags & VORTEK_SPIRV_FIX_SPEC_COMPOSITE));
    std::vector<uint32_t> output;
    if (!optimizer.Run(code, bytes / 4, &output, options)) return -1;
    spvtools::SpirvTools validator(env);
    validator.SetMessageConsumer([](spv_message_level_t, const char*, const spv_position_t& pos, const char* msg) {
        COMPAT_LOG("SPIR-V compatibility validation word=%zu: %s", pos.index, msg);
    });
    if (!validator.Validate(output.data(), output.size(), validation)) return -1;
    auto* copy = static_cast<uint32_t*>(std::malloc(output.size() * sizeof(uint32_t)));
    if (!copy) return -1;
    std::memcpy(copy, output.data(), output.size() * sizeof(uint32_t));
    *result = copy; *resultBytes = output.size() * sizeof(uint32_t);
    return 0;
}
