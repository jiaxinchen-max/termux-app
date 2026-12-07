package com.termux.ui.ide;

import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;

/** CMake/Ninja orchestration, always re-resolving targets before running a binary. */
public final class IdeLinuxBuild {
    public interface Runner { int run(List<String> command) throws Exception; }
    private IdeLinuxBuild() { }
    public static IdeLinuxProject.Target execute(IdeLinuxProject project, File cmake, String action, String target,
                                                 Runner runner, BooleanSupplier cancelled) throws Exception {
        if (!Arrays.asList("configure", "clean", "make", "build", "rebuild", "run", "debug").contains(action))
            throw new IOException("Unsupported Linux build action.");
        check(cancelled);
        if ("clean".equals(action)) {
            if (new File(project.build, "CMakeCache.txt").isFile())
                run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", "clean", "--parallel", "2");
            return null;
        }
        project.query();
        run(runner, cancelled, cmake.getPath(), "-S", project.root.getPath(), "-B", project.build.getPath(),
            "-G", "Ninja", "-DCMAKE_BUILD_TYPE=Debug", "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON");
        if ("configure".equals(action)) return null;
        if (target == null || target.isEmpty()) {
            List<IdeLinuxProject.Target> targets = project.targets();
            if (targets.size() == 1) target = targets.get(0).name;
        }
        IdeLinuxProject.Target selected = project.requireTarget(target, false);
        if ("rebuild".equals(action))
            run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", "clean", "--parallel", "2");
        run(runner, cancelled, cmake.getPath(), "--build", project.build.getPath(), "--target", selected.name, "--parallel", "2");
        check(cancelled);
        return project.requireTarget(selected.name, "run".equals(action)||"debug".equals(action));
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
