package com.termux.ui.ide;

import com.termux.ui.wine.importer.PeExecutableInspector;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** CMake/Ninja orchestration, always re-resolving targets before running a binary. */
public final class IdeLinuxBuild {
    public interface Runner { int run(List<String> command) throws Exception; }
    public interface Observer {
        void configured(List<IdeLinuxProject.Target> targets) throws Exception;
        void selected(IdeLinuxProject.Target target) throws Exception;
    }
    private IdeLinuxBuild() { }
    public static IdeLinuxProject.Target execute(IdeLinuxProject project, File cmake, String action, String target,
                                                 Runner runner, BooleanSupplier cancelled) throws Exception {
        return execute(project, cmake, action, target, runner, cancelled, new Observer() {
            public void configured(List<IdeLinuxProject.Target> targets) { }
            public void selected(IdeLinuxProject.Target target) { }
        });
    }
    public static IdeLinuxProject.Target execute(IdeLinuxProject project, File cmake, String action, String target,
                                                 Runner runner, BooleanSupplier cancelled, Observer observer) throws Exception {
        if (!Arrays.asList("configure", "clean", "make", "build", "rebuild", "run", "debug").contains(action))
            throw new IOException("Unsupported Linux build action.");
        boolean windows = project.profile == IdeLinuxProfile.WINDOWS;
        if (windows && "run".equals(action))
            throw new IOException("Windows executables can be run through Wine after building the project.");
        check(cancelled);
        if ("clean".equals(action)) {
            if (new File(project.build, "CMakeCache.txt").isFile())
                run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", "clean", "--parallel", "2");
            return null;
        }
        project.query();
        List<String> configure = new ArrayList<>(Arrays.asList(cmake.getPath(), "-S", project.root.getPath(),
            "-B", project.build.getPath(), "-G", "Ninja", "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON"));
        if (windows) {
            File toolchain = IdeLinuxProject.inside(project.root, new File(project.root, "cmake/windows-x64.cmake"));
            if (!toolchain.isFile()) throw new IOException("Missing Windows x64 CMake toolchain file.");
            configure.add("-DCMAKE_TOOLCHAIN_FILE=" + toolchain.getPath());
            configure.add("-DCMAKE_BUILD_TYPE=" + ("debug".equals(action) ? "Debug" : "Release"));
            if ("debug".equals(action)) {
                configure.add("-DCMAKE_C_FLAGS_DEBUG=-g -gcodeview -O0");
                configure.add("-DCMAKE_CXX_FLAGS_DEBUG=-g -gcodeview -O0");
                configure.add("-DCMAKE_EXE_LINKER_FLAGS_DEBUG=-Wl,--pdb=");
                configure.add("-DCMAKE_SHARED_LINKER_FLAGS_DEBUG=-Wl,--pdb=");
            }
        } else configure.add("-DCMAKE_BUILD_TYPE=Debug");
        run(runner, cancelled, configure.toArray(new String[0]));
        if (!project.hasTargetModel()) throw new IdeLinuxProject.TargetException(IdeLinuxProject.TargetProblem.MODEL_INVALID);
        List<IdeLinuxProject.Target> targets = project.targets();
        check(cancelled);
        observer.configured(Collections.unmodifiableList(targets));
        check(cancelled);
        if ("configure".equals(action)) return null;
        IdeLinuxProject.Target selected = IdeLinuxProject.selectTarget(target, targets);
        observer.selected(selected);
        check(cancelled);
        if ("rebuild".equals(action))
            run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", "clean", "--parallel", "2");
        run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", selected.name, "--parallel", "2");
        check(cancelled);
        IdeLinuxProject.Target built = project.requireTarget(selected.name, "run".equals(action)||"debug".equals(action));
        if (windows) {
            try (InputStream input = new FileInputStream(built.executable)) {
                if (!new PeExecutableInspector().isWindowsX64Program(input))
                    throw new IOException("Expected a Windows x64 executable: " + built.executable.getName());
            }
        }
        return built;
    }
    private static void run(Runner runner, BooleanSupplier cancelled, String... command) throws Exception {
        check(cancelled);
        int code = runner.run(Arrays.asList(command));
        check(cancelled);
        if (code != 0) throw new IOException("CMake exited with code " + code + ". See the task log for missing tools or framework dependencies.");
    }
    private static void check(BooleanSupplier cancelled) throws InterruptedException {
        if (cancelled.getAsBoolean()) throw new InterruptedException();
    }
}
