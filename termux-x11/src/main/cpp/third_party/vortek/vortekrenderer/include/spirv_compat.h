#ifndef VORTEK_SPIRV_COMPAT_H
#define VORTEK_SPIRV_COMPAT_H
#include <stddef.h>
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif
#define VORTEK_SPIRV_FIX_SPEC_COMPOSITE 1u
#define VORTEK_SPIRV_OPTIMIZATION_BARRIER 2u
/* malloc-owned result. Failure never publishes a partial rewrite. */
int VortekSpirv_rewrite(const uint32_t*, size_t bytes, unsigned flags, uint32_t** result, size_t* resultBytes);
#ifdef __cplusplus
}
#endif
#endif
