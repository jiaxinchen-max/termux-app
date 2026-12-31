# Win32 App · Windows x64

On Termux IDE, open Build and choose Build Project. If tools are missing, use
Preferences → Toolchain → Prepare tools to install CMake, Ninja and LLVM-MinGW.
The Release executable is `build/windows-x64/Win32App.exe`.

For source debugging, prepare Wine 10.0, Box64 and the IDE X11 backend.
Set a breakpoint in the editor gutter and select **Debug with Wine** in Build.
The IDE builds `build/windows-x64-debug/Win32App.exe` and its PDB with LLVM-MinGW.
The Debug panel shows the current source line, stack and local variables.

To build from a shell with CMake, Ninja and an x64 MinGW-w64 toolchain on PATH:

```sh
cmake -S . -B build/windows-x64 -G Ninja \
  -DCMAKE_TOOLCHAIN_FILE=cmake/windows-x64.cmake -DCMAKE_BUILD_TYPE=Release
cmake --build build/windows-x64 --parallel 2
```

To try it on Android, import the executable from the project’s build folder in
the Wine file browser and launch it in an x64-capable Wine environment. For
deployment, copy the executable to a Windows 10 or 11 x64 machine and check
that the window opens, the button updates its label, and closing the window
exits normally.
