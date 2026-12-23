"""Run the production adapter and pinned optimizer passes, not textual source checks.
Set VORTEK_SPIRV_BUILD and VORTEK_SPIRV_SOURCE to the pinned host build/source.
"""
import ctypes as C
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[4]
NATIVE = ROOT/'termux-x11/src/main/cpp/third_party/vortek/vortekrenderer'

SHADER = '''OpCapability Shader
OpMemoryModel Logical GLSL450
OpEntryPoint Fragment %main "main" %out
OpExecutionMode %main OriginUpperLeft
OpDecorate %out Location 0
OpDecorate %special SpecId 17
%void = OpTypeVoid
%fun = OpTypeFunction %void
%uint = OpTypeInt 32 0
%v4uint = OpTypeVector %uint 4
%bool = OpTypeBool
%v2bool = OpTypeVector %bool 2
%ptr = OpTypePointer Output %uint
%out = OpVariable %ptr Output
%special = OpSpecConstant %uint 9
%one = OpConstant %uint 1
%ones = OpConstantComposite %v4uint %one %one %one %one
%truth = OpSpecConstantTrue %bool
%false = OpConstantFalse %bool
%flags = COMPOSITE %v2bool %truth %false
%main = OpFunction %void None %fun
%entry = OpLabel
%scalar = OpShiftLeftLogical %uint %special %one
%vector = OpShiftRightLogical %v4uint %ones %ones
OpStore %out %scalar
OpReturn
OpFunctionEnd
'''

@unittest.skipUnless(os.getenv('VORTEK_SPIRV_BUILD') and os.getenv('VORTEK_SPIRV_SOURCE'), 'requires the pinned host SPIRV-Tools build')
class SpirvCompatTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.work=Path(cls.tmp.name)
        cls.build=Path(os.environ['VORTEK_SPIRV_BUILD'])
        cls.source=Path(os.environ['VORTEK_SPIRV_SOURCE'])
        so=cls.work/'compat.so'
        subprocess.run(['c++','-std=c++17','-O2','-shared','-fPIC',
            '-I'+str(cls.source/'include'),'-I'+str(NATIVE/'include'),str(NATIVE/'src/spirv_compat.cpp'),
            str(cls.build/'source/opt/libSPIRV-Tools-opt.a'),str(cls.build/'source/libSPIRV-Tools.a'),'-lpthread','-o',str(so)],check=True)
        cls.lib=C.CDLL(str(so))
        cls.lib.VortekSpirv_rewrite.argtypes=[C.c_void_p,C.c_size_t,C.c_uint,C.POINTER(C.c_void_p),C.POINTER(C.c_size_t)]
        cls.lib.VortekSpirv_rewrite.restype=C.c_int
        cls.free=C.CDLL(None).free;cls.free.argtypes=[C.c_void_p]
        cls.counter=0

    @classmethod
    def tearDownClass(cls): cls.tmp.cleanup()

    def assemble(self, invalid=False):
        text=self.work/'test.spvasm';binary=self.work/'test.spv'
        text.write_text(SHADER.replace('COMPOSITE','OpConstantComposite' if invalid else 'OpSpecConstantComposite'))
        subprocess.run([str(self.build/'tools/spirv-as'),'--target-env','vulkan1.1',str(text),'-o',str(binary)],check=True)
        return binary.read_bytes()

    def rewrite(self, data, flags, success=True, validator_args=()):
        result=C.c_void_p();size=C.c_size_t();source=C.create_string_buffer(data)
        status=self.lib.VortekSpirv_rewrite(source,len(data),flags,C.byref(result),C.byref(size))
        self.assertEqual(status==0,success)
        if success:
            out=C.string_at(result,size.value);self.free(result)
            p=self.work/'result.spv';p.write_bytes(out)
            subprocess.run([str(self.build/'tools/spirv-val'),'--target-env','vulkan1.1',*validator_args,str(p)],check=True)
            return out
        self.assertFalse(result.value);self.assertEqual(size.value,0)

    def instructions(self,data):
        import struct
        words=struct.unpack('<'+'I'*(len(data)//4),data);out=[];i=5
        while i<len(words):
            length=words[i]>>16;self.assertGreater(length,0);out.append((words[i]&0xffff,words[i+1:i+length]));i+=length
        return out

    def test_scalar_vector_barriers_and_specialization_preserved(self):
        data=self.assemble();out=self.rewrite(data,2)
        before=self.instructions(data);after=self.instructions(out)
        self.assertEqual(sum(op==201 for op,_ in after),2) # OpBitFieldInsert, scalar + vector
        self.assertEqual([args for op,args in before if op==71],[args for op,args in after if op==71])
        self.assertEqual([args for op,args in before if op==50],[args for op,args in after if op==50])

    def test_repairs_spec_composite_before_validation(self):
        out=self.rewrite(self.assemble(invalid=True),3)
        # The repaired vector remains specialized; it isn't frozen to defaults.
        self.assertGreaterEqual(sum(op==51 for op,_ in self.instructions(out)),1)

    def test_no_pass_keeps_binary(self):
        data=self.assemble();self.assertEqual(self.rewrite(data,0),data)

    def test_valid_scalar_buffer_layout_is_not_rejected(self):
        shader = SHADER.replace('COMPOSITE','OpSpecConstantComposite')
        shader = shader.replace('%void = OpTypeVoid', """OpDecorate %S Block
OpMemberDecorate %S 0 Offset 0
OpMemberDecorate %S 1 Offset 4
OpDecorate %buffer DescriptorSet 0
OpDecorate %buffer Binding 0
%float = OpTypeFloat 32
%v3float = OpTypeVector %float 3
%uint = OpTypeInt 32 0
%S = OpTypeStruct %uint %v3float
%bufferptr = OpTypePointer StorageBuffer %S
%buffer = OpVariable %bufferptr StorageBuffer
%void = OpTypeVoid""",1)
        # Keep one integer type declaration before the buffer struct.
        first=shader.index('%uint = OpTypeInt 32 0')
        second=shader.index('%uint = OpTypeInt 32 0', first+1)
        shader=shader[:second]+shader[second:].replace('%uint = OpTypeInt 32 0','',1)
        text=self.work/'scalar.spvasm';binary=self.work/'scalar.spv'
        text.write_text(shader)
        subprocess.run([str(self.build/'tools/spirv-as'),'--target-env','vulkan1.1',str(text),'-o',str(binary)],check=True)
        self.rewrite(binary.read_bytes(),2,validator_args=('--scalar-block-layout',))

    def test_malformed_input_fails_without_partial_result(self):
        self.rewrite(bytes(20),2,False)
        data=bytearray(self.assemble());data[20:24]=(0).to_bytes(4,'little')
        self.rewrite(bytes(data),2,False)

if __name__=='__main__': unittest.main()
