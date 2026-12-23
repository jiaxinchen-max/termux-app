/* D3D9 GPU clear/readback without a visible Android presentation surface.
 * This tests the actual selected DLL and GPU; it does not prove texture
 * sampling, null-descriptor substitutes or full-game correctness. */
#define COBJMACROS
#include <windows.h>
#include <d3d9.h>
#include <stdio.h>

int main(void) {
    int exitCode = 1;
    const char *stage = "create_window";
    HRESULT result = E_FAIL;
    IDirect3D9 *api = NULL;
    IDirect3DDevice9 *device = NULL;
    IDirect3DSurface9 *target = NULL, *readback = NULL;
    WNDCLASSA wc = {0};
    wc.lpfnWndProc = DefWindowProcA;
    wc.hInstance = GetModuleHandleA(NULL);
    wc.lpszClassName = "TermuxDxvkRenderProbe";
    if (!RegisterClassA(&wc)) return 1;
    HWND window = CreateWindowA(wc.lpszClassName, "DXVK clear/readback", WS_POPUP,
        0, 0, 64, 64, NULL, NULL, wc.hInstance, NULL);
    if (!window) goto done;
    stage = "Direct3DCreate9";
    api = Direct3DCreate9(D3D_SDK_VERSION);
    if (!api) goto done;
    D3DPRESENT_PARAMETERS pp = {0};
    pp.Windowed = TRUE;
    pp.hDeviceWindow = window;
    pp.SwapEffect = D3DSWAPEFFECT_DISCARD;
    pp.BackBufferWidth = pp.BackBufferHeight = 64;
    pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    stage = "CreateDevice";
    result = IDirect3D9_CreateDevice(api, 0, D3DDEVTYPE_HAL, window,
        D3DCREATE_HARDWARE_VERTEXPROCESSING, &pp, &device);
    if (FAILED(result)) goto done;
    stage = "CreateRenderTarget";
    result = IDirect3DDevice9_CreateRenderTarget(device, 32, 32, D3DFMT_A8R8G8B8,
        D3DMULTISAMPLE_NONE, 0, FALSE, &target, NULL);
    if (FAILED(result)) goto done;
    stage = "SetRenderTarget";
    result = IDirect3DDevice9_SetRenderTarget(device, 0, target);
    if (FAILED(result)) goto done;
    stage = "Clear";
    result = IDirect3DDevice9_Clear(device, 0, NULL, D3DCLEAR_TARGET,
        D3DCOLOR_ARGB(255, 30, 80, 180), 1.0f, 0);
    if (FAILED(result)) goto done;
    stage = "CreateOffscreenPlainSurface";
    result = IDirect3DDevice9_CreateOffscreenPlainSurface(device, 32, 32,
        D3DFMT_A8R8G8B8, D3DPOOL_SYSTEMMEM, &readback, NULL);
    if (FAILED(result)) goto done;
    stage = "GetRenderTargetData";
    result = IDirect3DDevice9_GetRenderTargetData(device, target, readback);
    if (FAILED(result)) goto done;
    D3DLOCKED_RECT pixels;
    stage = "LockRect";
    result = IDirect3DSurface9_LockRect(readback, &pixels, NULL, D3DLOCK_READONLY);
    if (FAILED(result)) goto done;
    unsigned mismatches = 0;
    for (unsigned y = 0; y < 32; ++y) {
        const DWORD *row = (const DWORD *)((const BYTE *)pixels.pBits + y * pixels.Pitch);
        for (unsigned x = 0; x < 32; ++x)
            if (row[x] != D3DCOLOR_ARGB(255, 30, 80, 180)) ++mismatches;
    }
    IDirect3DSurface9_UnlockRect(readback);
    printf("D3D9_READBACK pixels=1024 mismatches=%u\n", mismatches);
    if (!mismatches) {
        puts("D3D9_CLEAR_READBACK_OK_PRESENT_AND_SAMPLING_NOT_TESTED");
        exitCode = 0;
    }
done:
    if (exitCode) fprintf(stderr, "D3D9_READBACK_FAILED stage=%s hr=0x%08lx\n",
        stage, (unsigned long)result);
    if (readback) IDirect3DSurface9_Release(readback);
    if (target) IDirect3DSurface9_Release(target);
    if (device) IDirect3DDevice9_Release(device);
    if (api) IDirect3D9_Release(api);
    if (window) DestroyWindow(window);
    UnregisterClassA(wc.lpszClassName, wc.hInstance);
    return exitCode;
}
