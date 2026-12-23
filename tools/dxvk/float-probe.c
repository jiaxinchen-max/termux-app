/* Runtime D3D9 shader/GPU regression. Constants are uploaded via Set*ConstantF,
 * never embedded in shader bytecode. Readback tests arithmetic, not Present. */
#define COBJMACROS
#include <windows.h>
#include <d3d9.h>
#include <d3dcompiler.h>
#include <stdio.h>
#include <math.h>
#include <float.h>
#include <string.h>
#include <stdlib.h>

typedef HRESULT (WINAPI *AssembleFn)(const void*, SIZE_T, const char*,
    const D3D_SHADER_MACRO*, ID3DInclude*, UINT, ID3DBlob**, ID3DBlob**);
static AssembleFn assemble;
static const char *stage = "initialization";
static HRESULT hr;
#define CHECK(call) do { stage = #call; hr = (call); if (FAILED(hr)) goto done; } while (0)

struct Test {
    const char *name, *mask;
    int vertex, partial;
    float exponent[4], factor[4], offset[4];
};
static const struct Test cases[] = {
    {"exp-vector-finite", "xyzw", 0, 0, {2,2,2,2}, {.125f,.0625f,.1875f,.25f}, {0,0,0,0}},
    {"exp-scalar-finite", "x", 0, 0, {2,0,0,0}, {.125f,0,0,0}, {0,.5f,.75f,1}},
    {"exp-vector-overflow-zero", "xyzw", 0, 0, {128,129,200,1024}, {0,0,0,0}, {.25f,.5f,.75f,1}},
    {"exp-scalar-overflow-zero", "x", 0, 0, {128,0,0,0}, {0,0,0,0}, {.25f,.5f,.75f,1}},
    {"exp-vector-negative", "xyzw", 0, 0, {-2,-2,-2,-2}, {1,2,3,4}, {0,0,0,0}},
    {"expp-vs11-vector-finite", "xyzw", 1, 1, {1.25f,0,0,0}, {.125f,1,.25f,1}, {0,0,0,0}},
    {"expp-vs11-mask-xz", "xz", 1, 1, {1.25f,0,0,0}, {.125f,1,.25f,1}, {0,0,0,0}},
    {"expp-vs11-scalar-x", "x", 1, 1, {128.25f,0,0,0}, {0,1,1,1}, {.25f,0,0,0}},
    {"expp-vs11-scalar-z", "z", 1, 1, {128.25f,0,0,0}, {1,1,0,1}, {0,0,.75f,0}},
    {"expp-vs11-overflow-zero", "xyzw", 1, 1, {128.25f,0,0,0}, {0,1,0,1}, {.25f,0,.75f,0}},
    {"expp-vs11-negative", "xyzw", 1, 1, {-1.25f,0,0,0}, {1,1,1,1}, {0,0,0,0}},
};

static HRESULT compile(const char *text, ID3DBlob **code) {
    ID3DBlob *error = NULL;
    HRESULT result = assemble(text, lstrlenA(text), "float-probe", NULL, NULL, 0, code, &error);
    if (FAILED(result)) fprintf(stderr, "ASSEMBLY_FAILED %s\n%s\n", text,
        error ? (char*)ID3D10Blob_GetBufferPointer(error) : "no diagnostics");
    if (error) ID3D10Blob_Release(error);
    return result;
}
static DWORD expected(const struct Test *t) {
    float values[4] = {0,.25f,0,1};
    for (int i = 0; i < 4; ++i) {
        if (!strchr(t->mask, "xyzw"[i])) continue;
        double x = t->exponent[0];
        double value = (t->vertex && i == 1) ? x-floor(x) :
            (t->vertex && i == 3) ? 1 : exp2((t->vertex && i == 0) ? floor(x) : x);
        values[i] = (float)fmin(value, FLT_MAX);
    }
    unsigned c[4];
    for (int i = 0; i < 4; ++i) {
        float value = values[i]*t->factor[i] + t->offset[i];
        c[i] = (unsigned)floorf(fminf(1,fmaxf(0,value))*255 + .5f);
    }
    return D3DCOLOR_ARGB(c[3],c[0],c[1],c[2]);
}
static int pixel_near(DWORD a, DWORD b) {
    for (int i = 0; i < 32; i += 8)
        if (abs((int)((a>>i)&255) - (int)((b>>i)&255)) > 2) return 0;
    return 1;
}
int main(void) {
    int exitCode = 1;
    unsigned failed = 0;
    IDirect3D9 *api = NULL;
    IDirect3DDevice9 *device = NULL;
    IDirect3DSurface9 *target = NULL, *readback = NULL;
    IDirect3DVertexDeclaration9 *decl = NULL;
    IDirect3DVertexShader9 *vs = NULL;
    IDirect3DPixelShader9 *ps = NULL;
    ID3DBlob *vcode = NULL, *pcode = NULL;
    HMODULE compiler = LoadLibraryA("d3dcompiler_47.dll");
    if (!compiler) { puts("MISSING_BUILTIN_D3DCOMPILER_47"); return 1; }
    union { FARPROC generic; AssembleFn typed; } proc;
    proc.generic = GetProcAddress(compiler, "D3DAssemble"); assemble = proc.typed;
    if (!assemble) { FreeLibrary(compiler); return 1; }
    WNDCLASSA wc = {0};
    wc.lpfnWndProc=DefWindowProcA; wc.hInstance=GetModuleHandleA(NULL);
    wc.lpszClassName="TermuxDxvkFloatProbe";
    if (!RegisterClassA(&wc)) { FreeLibrary(compiler); return 1; }
    HWND window=CreateWindowA(wc.lpszClassName,"DXVK float regression",WS_POPUP,
        0,0,64,64,NULL,NULL,wc.hInstance,NULL);
    if (!window) goto done;
    api=Direct3DCreate9(D3D_SDK_VERSION); if (!api) goto done;
    D3DPRESENT_PARAMETERS pp = {0};
    pp.Windowed=TRUE; pp.hDeviceWindow=window; pp.SwapEffect=D3DSWAPEFFECT_DISCARD;
    pp.BackBufferWidth=pp.BackBufferHeight=64; pp.BackBufferFormat=D3DFMT_X8R8G8B8;
    CHECK(IDirect3D9_CreateDevice(api,0,D3DDEVTYPE_HAL,window,D3DCREATE_HARDWARE_VERTEXPROCESSING,&pp,&device));
    CHECK(IDirect3DDevice9_CreateRenderTarget(device,32,32,D3DFMT_A8R8G8B8,D3DMULTISAMPLE_NONE,0,FALSE,&target,NULL));
    CHECK(IDirect3DDevice9_SetRenderTarget(device,0,target));
    CHECK(IDirect3DDevice9_SetDepthStencilSurface(device,NULL));
    CHECK(IDirect3DDevice9_CreateOffscreenPlainSurface(device,32,32,D3DFMT_A8R8G8B8,D3DPOOL_SYSTEMMEM,&readback,NULL));
    const D3DVERTEXELEMENT9 elements[] = {
        {0,0,D3DDECLTYPE_FLOAT4,D3DDECLMETHOD_DEFAULT,D3DDECLUSAGE_POSITION,0}, D3DDECL_END()
    };
    CHECK(IDirect3DDevice9_CreateVertexDeclaration(device,elements,&decl));
    CHECK(IDirect3DDevice9_SetVertexDeclaration(device,decl));
    CHECK(IDirect3DDevice9_SetRenderState(device,D3DRS_CULLMODE,D3DCULL_NONE));
    CHECK(IDirect3DDevice9_SetRenderState(device,D3DRS_ZENABLE,FALSE));
    CHECK(IDirect3DDevice9_SetRenderState(device,D3DRS_LIGHTING,FALSE));
    const float vertices[4][4] = {{-1,1,0,1},{1,1,0,1},{-1,-1,0,1},{1,-1,0,1}};
    const float zero[4] = {0,.25f,0,1};
    for (unsigned n=0; n<sizeof(cases)/sizeof(cases[0]); ++n) {
        const struct Test *t=&cases[n];
        char body[512], vertex[768], pixel[768];
        snprintf(body,sizeof(body),"mov r0, c3\n%s r0.%s, c0%s\nmul r0, r0, c1\n",
            t->partial ? "expp" : "exp",t->mask,".x");
        snprintf(vertex,sizeof(vertex),"vs.1.1\ndcl_position v0\nmov oPos, v0\n%s%s",
            t->vertex ? body : "",t->vertex ? "add oD0, r0, c2\n" : "mov oD0, c2\n");
        snprintf(pixel,sizeof(pixel),"ps.2.0\n%s%s",
            t->vertex ? "dcl v0\n" : body,t->vertex ? "mov oC0, v0\n" : "add r0, r0, c2\nmov oC0, r0\n");
        CHECK(compile(vertex,&vcode)); CHECK(compile(pixel,&pcode));
        CHECK(IDirect3DDevice9_CreateVertexShader(device,ID3D10Blob_GetBufferPointer(vcode),&vs));
        CHECK(IDirect3DDevice9_CreatePixelShader(device,ID3D10Blob_GetBufferPointer(pcode),&ps));
        CHECK(IDirect3DDevice9_SetVertexShader(device,vs));
        CHECK(IDirect3DDevice9_SetPixelShader(device,ps));
        float constants[4][4];
        memcpy(constants[0],t->exponent,16); memcpy(constants[1],t->factor,16);
        memcpy(constants[2],t->offset,16); memcpy(constants[3],zero,16);
        CHECK(IDirect3DDevice9_SetVertexShaderConstantF(device,0,&constants[0][0],4));
        CHECK(IDirect3DDevice9_SetPixelShaderConstantF(device,0,&constants[0][0],4));
        CHECK(IDirect3DDevice9_Clear(device,0,NULL,D3DCLEAR_TARGET,0xfff00ff0,1,0));
        CHECK(IDirect3DDevice9_BeginScene(device));
        CHECK(IDirect3DDevice9_DrawPrimitiveUP(device,D3DPT_TRIANGLESTRIP,2,vertices,sizeof(vertices[0])));
        CHECK(IDirect3DDevice9_EndScene(device));
        CHECK(IDirect3DDevice9_GetRenderTargetData(device,target,readback));
        D3DLOCKED_RECT pixels;
        CHECK(IDirect3DSurface9_LockRect(readback,&pixels,NULL,D3DLOCK_READONLY));
        DWORD want=expected(t), first=0;
        unsigned bad=0;
        for (int y=1;y<31;++y) for (int x=1;x<31;++x) {
            DWORD actual=*(DWORD*)((BYTE*)pixels.pBits+y*pixels.Pitch+x*4);
            if (x==1 && y==1) first=actual;
            if (!pixel_near(actual,want)) ++bad;
        }
        IDirect3DSurface9_UnlockRect(readback);
        printf("FLOAT_CASE name=%s expected=%08lx actual=%08lx pixels=900 bad=%u\n",
            t->name,(unsigned long)want,(unsigned long)first,bad);
        fflush(stdout); if (bad) ++failed;
        IDirect3DVertexShader9_Release(vs);vs=NULL; IDirect3DPixelShader9_Release(ps);ps=NULL;
        ID3D10Blob_Release(vcode);vcode=NULL; ID3D10Blob_Release(pcode);pcode=NULL;
    }
    printf("FLOAT_PROBE_DONE cases=%u failed=%u PRESENT_NOT_TESTED\n",
        (unsigned)(sizeof(cases)/sizeof(cases[0])),failed);
    exitCode=failed ? 2 : 0;
done:
    if (exitCode==1) fprintf(stderr,"FLOAT_PROBE_ERROR stage=%s hr=%08lx\n",stage,(unsigned long)hr);
    if (vs) IDirect3DVertexShader9_Release(vs);
    if (ps) IDirect3DPixelShader9_Release(ps);
    if (vcode) ID3D10Blob_Release(vcode);
    if (pcode) ID3D10Blob_Release(pcode);
    if (decl) IDirect3DVertexDeclaration9_Release(decl);
    if (readback) IDirect3DSurface9_Release(readback);
    if (target) IDirect3DSurface9_Release(target);
    if (device) IDirect3DDevice9_Release(device);
    if (api) IDirect3D9_Release(api);
    if (window) DestroyWindow(window);
    UnregisterClassA(wc.lpszClassName,wc.hInstance); FreeLibrary(compiler);
    return exitCode;
}
