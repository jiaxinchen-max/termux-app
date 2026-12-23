"""Execute the production C decoder against format-specification reference blocks."""
import ctypes as C
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
NATIVE = ROOT / 'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer'

class Layers(C.Structure):
    _fields_ = [(n, C.c_uint32) for n in ('aspect', 'mip', 'base', 'count')]
class Offset(C.Structure):
    _fields_ = [(n, C.c_int32) for n in ('x', 'y', 'z')]
class Extent(C.Structure):
    _fields_ = [(n, C.c_uint32) for n in ('w', 'h', 'd')]
class Region(C.Structure):
    _fields_ = [('offset', C.c_uint64), ('row', C.c_uint32), ('height', C.c_uint32),
                ('layers', Layers), ('imageOffset', Offset), ('extent', Extent)]
class Format(C.Structure):
    _fields_ = [('target', C.c_int), ('block', C.c_uint8), ('pixel', C.c_uint8), ('codec', C.c_uint8),
                ('signed', C.c_bool), ('opaque', C.c_bool)]

def region(w=4, h=4, d=1, layers=1, row=0, height=0):
    return Region(0, row, height, Layers(1, 3, 2, layers), Offset(4, 8, 0), Extent(w, h, d))

def pack_bits(fields):
    value = offset = 0
    for bits, width in fields:
        value |= (bits & ((1 << width)-1)) << offset
        offset += width
    assert offset <= 128
    return value.to_bytes(16, 'little')

def bc7_constant(r=200, g=80, b=14, a=128):
    # BC7 mode 6: 7-bit RGBA endpoints, one pbit per endpoint, all indices 0.
    assert all(v % 2 == 0 for v in (r, g, b, a))
    return pack_bits([(64, 7)] + [(v//2, 7) for v in (r,r,g,g,b,b,a,a)] + [(0,1),(0,1)])

def bc6_constant(value):
    # BC6H mode 11: explicit 10-bit RGB endpoints, four-bit indices, one subset.
    return pack_bits([(3,5)] + [(value,10)] * 6)

class BCCodecTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        so = Path(cls.tmp.name) / 'codec.so'
        subprocess.run([shutil.which('cc') or 'cc', '-shared', '-fPIC', '-O2', '-std=c11', '-funsigned-char',
                        '-I'+str(NATIVE/'include'), str(NATIVE/'src/bc_codec.c'), '-o', str(so)], check=True)
        cls.lib = C.CDLL(str(so))
        cls.lib.BCFormat_get.argtypes = [C.c_int, C.POINTER(Format)]
        cls.lib.BCFormat_get.restype = C.c_bool
        cls.lib.BCFormat_layout.argtypes = [C.c_int, C.POINTER(Region), C.POINTER(C.c_size_t), C.POINTER(C.c_size_t)]
        cls.lib.BCFormat_layout.restype = C.c_bool
        cls.lib.BCCodec_decode.argtypes = [C.c_int, C.POINTER(Region), C.c_void_p, C.c_size_t, C.c_void_p, C.c_size_t]
        cls.lib.BCCodec_decode.restype = C.c_bool

    @classmethod
    def tearDownClass(cls):
        cls.tmp.cleanup()

    def decode(self, fmt, data, r=None):
        r = r or region()
        required, decoded = C.c_size_t(), C.c_size_t()
        self.assertTrue(self.lib.BCFormat_layout(fmt, C.byref(r), C.byref(required), C.byref(decoded)))
        # Prefix/suffix canaries also catch edge-block writes outside the region.
        out = C.create_string_buffer(b'\x5a' * (decoded.value + 32), decoded.value + 32)
        source = C.create_string_buffer(data)
        self.assertTrue(self.lib.BCCodec_decode(fmt, C.byref(r), source, len(data), C.byref(out,16), decoded.value))
        self.assertEqual(out.raw[:16], b'\x5a'*16)
        self.assertEqual(out.raw[-16:], b'\x5a'*16)
        return out.raw[16:-16]

    def test_bc1_bc2_bc3_and_alpha(self):
        red = struct.pack('<HHI', 0xf800, 0, 0)
        self.assertEqual(self.decode(131, red), bytes([255,0,0,255])*16)
        self.assertEqual(self.decode(135, b'\x88'*8 + red), bytes([255,0,0,136])*16)
        self.assertEqual(self.decode(137, bytes([71,3])+bytes(6)+red), bytes([255,0,0,71])*16)
        transparent = bytes(4)+b'\xff'*4
        self.assertEqual(self.decode(133, transparent), bytes(64))
        self.assertEqual(self.decode(131, transparent), bytes([0,0,0,255])*16)

    def test_signed_bc4_bc5_default_channels(self):
        neg = bytes([129,127])+bytes(6)
        pos = bytes([64,0])+bytes(6)
        self.assertEqual(self.decode(140, neg), bytes([129,0,0,127])*16)
        self.assertEqual(self.decode(142, neg+pos), bytes([129,64,0,127])*16)
        self.assertEqual(self.decode(139, pos), bytes([64,0,0,255])*16)

    def test_bc7_alpha_and_srgb_storage(self):
        block = bc7_constant()
        self.assertEqual(self.decode(145, block), bytes([200,80,14,128])*16)
        self.assertEqual(self.decode(146, block), self.decode(145, block))
        linear, srgb = Format(), Format()
        self.assertTrue(self.lib.BCFormat_get(145, C.byref(linear)))
        self.assertTrue(self.lib.BCFormat_get(146, C.byref(srgb)))
        self.assertEqual((linear.target,srgb.target), (37,43))
        self.assertEqual(self.decode(145, bytes(16)), bytes(64))  # reserved mode = transparent black

    def test_bc6_hdr_and_signed_negative(self):
        # Explicit-endpoint unquantization and finish from the BC6H format spec.
        unquantized = ((512 << 16) + 0x8000) >> 10
        expected = (unquantized * 31) >> 6
        data = self.decode(143, bc6_constant(512))
        self.assertEqual(data, struct.pack('<4H', expected,expected,expected,0x3c00)*16)
        self.assertGreater(struct.unpack('<e', struct.pack('<H',expected))[0], 1.0)
        signed_unquantized = ((256 << 15) + 0x4000) >> 9
        negative = ((signed_unquantized * 31) >> 5) | 0x8000
        data = self.decode(144, bc6_constant(768))
        self.assertEqual(data, struct.pack('<4H', negative,negative,negative,0x3c00)*16)
        self.assertLess(struct.unpack('<e', struct.pack('<H',negative))[0], -1.0)

    def test_edges_row_stride_array_layers_and_subresource(self):
        red = struct.pack('<HHI',0xf800,0,0)
        green = struct.pack('<HHI',0x07e0,0,0)
        # width7 height5; row length12 and image height12 include unused padding.
        source = (red+green+bytes(8))*2 + bytes(24)
        source += (green+red+bytes(8))*2
        out = self.decode(131, source, region(7,5,layers=2,row=12,height=12))
        for layer in range(2):
            for y in range(5):
                for x in range(7):
                    expected = bytes([255,0,0,255]) if (x<4) == (layer==0) else bytes([0,255,0,255])
                    i=((layer*5+y)*7+x)*4
                    self.assertEqual(out[i:i+4], expected)
        # 3D slices use the same image-height stride as array layers.
        self.assertEqual(self.decode(131, source, region(7,5,d=2,row=12,height=12)), out)

    def test_large_parallel_stripes_keep_edges_padding_and_slices(self):
        w,h,row,image_h=513,257,520,264
        block=struct.pack('<HHI',0xf800,0,0)
        green=struct.pack('<HHI',0x07e0,0,0)
        source=(block*(row//4)*(image_h//4) + green*(row//4)*(image_h//4))
        expected=bytes([255,0,0,255])*(w*h)+bytes([0,255,0,255])*(w*h)
        self.assertEqual(self.decode(131,source,region(w,h,layers=2,row=row,height=image_h)),expected)
        self.assertEqual(self.decode(131,source,region(w,h,d=2,row=row,height=image_h)),expected)
        hdr=bc6_constant(512)*((row//4)*(image_h//4))
        pixel=self.decode(143,bc6_constant(512))[:8]
        self.assertEqual(self.decode(143,hdr,region(w,h,row=row,height=image_h)),pixel*(w*h))

    def test_rejects_truncated_invalid_stride_and_non_bc(self):
        r=region(); out=C.create_string_buffer(64); source=C.create_string_buffer(bytes(16))
        self.assertFalse(self.lib.BCCodec_decode(145,C.byref(r),source,15,out,64))
        self.assertFalse(self.lib.BCCodec_decode(145,C.byref(r),source,16,out,63))
        r.row=5
        self.assertFalse(self.lib.BCCodec_decode(145,C.byref(r),source,16,out,64))
        for fmt in (37,147,157,999):
            self.assertFalse(self.lib.BCFormat_get(fmt, None))

if __name__ == '__main__':
    unittest.main()
