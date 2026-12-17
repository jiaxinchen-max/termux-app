/* D3D9 textured draw, GPU readback and Present smoke test through the selected DXVK. */
#define COBJMACROS
#include <windows.h>
#include <d3d9.h>
#include <stdio.h>

#define CHECK(call) do { HRESULT hr = (call); if (FAILED(hr)) { \
    fprintf(stderr, "%s: %08lx\n", #call, (unsigned long)hr); return 10; } } while (0)
struct vertex { float x, y, z, rhw, u, v; };

int main(void)
{
    setvbuf(stdout, NULL, _IONBF, 0);
    HINSTANCE module = GetModuleHandleA(NULL);
    WNDCLASSA cls = {0};
    cls.lpfnWndProc = DefWindowProcA; cls.hInstance = module; cls.lpszClassName = "IdapD3D9Probe";
    if (!RegisterClassA(&cls)) return 11;
    HWND window = CreateWindowA(cls.lpszClassName, "IDAP D3D9 texture probe", WS_OVERLAPPEDWINDOW | WS_VISIBLE,
                               0, 0, 400, 320, NULL, NULL, module, NULL);
    if (!window) return 12;
    IDirect3D9 *d3d = Direct3DCreate9(D3D_SDK_VERSION);
    if (!d3d) return 13;
    D3DADAPTER_IDENTIFIER9 adapter;
    CHECK(IDirect3D9_GetAdapterIdentifier(d3d, D3DADAPTER_DEFAULT, 0, &adapter));
    printf("D3D9_ADAPTER=%s\n", adapter.Description);
    D3DPRESENT_PARAMETERS pp = {0};
    pp.BackBufferWidth = 320; pp.BackBufferHeight = 240; pp.BackBufferFormat = D3DFMT_X8R8G8B8;
    pp.BackBufferCount = 1; pp.SwapEffect = D3DSWAPEFFECT_DISCARD; pp.hDeviceWindow = window;
    pp.Windowed = TRUE; pp.PresentationInterval = D3DPRESENT_INTERVAL_IMMEDIATE;
    IDirect3DDevice9 *device;
    CHECK(IDirect3D9_CreateDevice(d3d, 0, D3DDEVTYPE_HAL, window, D3DCREATE_SOFTWARE_VERTEXPROCESSING, &pp, &device));
    IDirect3DTexture9 *texture;
    CHECK(IDirect3DDevice9_CreateTexture(device, 2, 2, 1, 0, D3DFMT_A8R8G8B8, D3DPOOL_MANAGED, &texture, NULL));
    D3DLOCKED_RECT mapped;
    CHECK(IDirect3DTexture9_LockRect(texture, 0, &mapped, NULL, 0));
    ((DWORD *)mapped.pBits)[0] = 0xffff0000; ((DWORD *)mapped.pBits)[1] = 0xff00ff00;
    DWORD *second = (DWORD *)((char *)mapped.pBits + mapped.Pitch);
    second[0] = 0xff0000ff; second[1] = 0xffffffff;
    CHECK(IDirect3DTexture9_UnlockRect(texture, 0));
    CHECK(IDirect3DDevice9_SetRenderState(device, D3DRS_LIGHTING, FALSE));
    CHECK(IDirect3DDevice9_SetRenderState(device, D3DRS_CULLMODE, D3DCULL_NONE));
    CHECK(IDirect3DDevice9_SetTexture(device, 0, (IDirect3DBaseTexture9 *)texture));
    CHECK(IDirect3DDevice9_SetTextureStageState(device, 0, D3DTSS_COLOROP, D3DTOP_SELECTARG1));
    CHECK(IDirect3DDevice9_SetTextureStageState(device, 0, D3DTSS_COLORARG1, D3DTA_TEXTURE));
    CHECK(IDirect3DDevice9_SetSamplerState(device, 0, D3DSAMP_MINFILTER, D3DTEXF_POINT));
    CHECK(IDirect3DDevice9_SetSamplerState(device, 0, D3DSAMP_MAGFILTER, D3DTEXF_POINT));
    CHECK(IDirect3DDevice9_SetFVF(device, D3DFVF_XYZRHW | D3DFVF_TEX1));
    struct vertex quad[] = {{-.5f,-.5f,0,1,0,0}, {319.5f,-.5f,0,1,1,0},
                            {-.5f,239.5f,0,1,0,1}, {319.5f,239.5f,0,1,1,1}};
    CHECK(IDirect3DDevice9_Clear(device, 0, NULL, D3DCLEAR_TARGET, 0xff000000, 1, 0));
    CHECK(IDirect3DDevice9_BeginScene(device));
    CHECK(IDirect3DDevice9_DrawPrimitiveUP(device, D3DPT_TRIANGLESTRIP, 2, quad, sizeof(quad[0])));
    CHECK(IDirect3DDevice9_EndScene(device));
    IDirect3DSurface9 *back, *readback;
    CHECK(IDirect3DDevice9_GetRenderTarget(device, 0, &back));
    CHECK(IDirect3DDevice9_CreateOffscreenPlainSurface(device, 320, 240, D3DFMT_X8R8G8B8, D3DPOOL_SYSTEMMEM, &readback, NULL));
    CHECK(IDirect3DDevice9_GetRenderTargetData(device, back, readback));
    CHECK(IDirect3DSurface9_LockRect(readback, &mapped, NULL, D3DLOCK_READONLY));
    const unsigned positions[][2] = {{40,30}, {240,30}, {40,180}, {240,180}};
    const DWORD expected[] = {0xff0000, 0x00ff00, 0x0000ff, 0xffffff};
    for (unsigned i = 0; i < 4; ++i) {
        DWORD pixel = ((DWORD *)((char *)mapped.pBits + positions[i][1] * mapped.Pitch))[positions[i][0]] & 0xffffff;
        if (pixel != expected[i]) { fprintf(stderr, "TEXTURE_READBACK_FAILED quadrant=%u actual=%06lx expected=%06lx\n",
            i, (unsigned long)pixel, (unsigned long)expected[i]); return 14; }
    }
    CHECK(IDirect3DSurface9_UnlockRect(readback));
    puts("D3D9_TEXTURE_READBACK_SUCCEEDED quadrants=4");
    CHECK(IDirect3DDevice9_Present(device, NULL, NULL, NULL, NULL));
    puts("D3D9_PRESENT_SUCCEEDED");
    IDirect3DSurface9_Release(readback); IDirect3DSurface9_Release(back);
    IDirect3DTexture9_Release(texture); IDirect3DDevice9_Release(device); IDirect3D9_Release(d3d);
    DestroyWindow(window);
    return 0;
}
