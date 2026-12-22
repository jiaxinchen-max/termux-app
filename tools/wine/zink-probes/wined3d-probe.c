/* Execute with builtin d3d9 and WINE_D3D_CONFIG=renderer=gl; inspect Wine's backend log. */
#define COBJMACROS
#include <windows.h>
#include <d3d9.h>
#include <stdio.h>

static int fail(const char *stage, HRESULT result) {
    fprintf(stderr, "WINED3D_PROBE_FAILED stage=%s hresult=0x%08lx\n", stage, (unsigned long)result);
    return 1;
}
int main(void) {
    WNDCLASSA wc = {0}; wc.lpfnWndProc = DefWindowProcA;
    wc.hInstance = GetModuleHandleA(NULL); wc.lpszClassName = "TermuxZinkD3dProbe";
    if (!RegisterClassA(&wc)) return fail("register_window", E_FAIL);
    HWND window = CreateWindowA(wc.lpszClassName, "Zink WineD3D probe", WS_OVERLAPPEDWINDOW,
        50, 50, 480, 320, NULL, NULL, wc.hInstance, NULL);
    if (!window) return fail("create_window", E_FAIL);
    IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION);
    if (!d3d) return fail("create_d3d9", E_FAIL);
    D3DADAPTER_IDENTIFIER9 adapter = {0};
    HRESULT result = IDirect3D9_GetAdapterIdentifier(d3d, D3DADAPTER_DEFAULT, 0, &adapter);
    if (FAILED(result)) return fail("adapter", result);
    printf("WineD3D driver=%s\nWineD3D renderer=%s\n", adapter.Driver, adapter.Description);
    fflush(stdout);
    D3DPRESENT_PARAMETERS pp = {0}; pp.Windowed = TRUE;
    pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.hDeviceWindow = window;
    pp.BackBufferWidth = 400; pp.BackBufferHeight = 240; pp.BackBufferFormat = D3DFMT_UNKNOWN;
    IDirect3DDevice9 *device = NULL;
    result = IDirect3D9_CreateDevice(d3d, D3DADAPTER_DEFAULT, D3DDEVTYPE_HAL, window,
        D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &device);
    if (FAILED(result)) return fail("create_device", result);
    ShowWindow(window, SW_SHOW); UpdateWindow(window);
    for (int i = 0; i < 12; ++i) {
        MSG message;
        while (PeekMessageA(&message, NULL, 0, 0, PM_REMOVE)) {
            TranslateMessage(&message); DispatchMessageA(&message);
        }
        result = IDirect3DDevice9_Clear(device, 0, NULL, D3DCLEAR_TARGET, D3DCOLOR_XRGB(30, 80, 180), 1.0f, 0);
        if (FAILED(result)) return fail("clear", result);
        result = IDirect3DDevice9_Present(device, NULL, NULL, NULL, NULL);
        if (FAILED(result)) return fail("present", result);
        Sleep(30);
    }
    IDirect3DDevice9_Release(device); IDirect3D9_Release(d3d);
    DestroyWindow(window); UnregisterClassA(wc.lpszClassName, wc.hInstance);
    puts("WINED3D_PROBE_PASSED frames=12 clean_exit=1");
    return 0;
}
