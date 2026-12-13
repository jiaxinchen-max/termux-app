# Teach the device Agent its build environment

Provide a project-root AGENTS.md on first opening Agent if the file is absent.
The bundled guide documents actual IDE project workflows rather than assuming a
desktop Linux environment: Termux/Bionic, selected JDK and SDK, native aapt2,
Android-compatible side-by-side NDK, Gradle, JVM console, CMake/Ninja, private X11
launching and the Algorithm judge.

Each engine launch also supplies a fresh explicit allowlist of build environment
variables, process ABI/API, selected tools and installation presence. The snapshot
is not a successful-build claim and contains no arbitrary environment variables or
credentials. Linux project engines omit Android SDK variables consistently with
project capabilities. Broken build files do not prevent Agent from helping repair
them; their profile is reported as incomplete.

Existing custom AGENTS.md files remain byte-for-byte unchanged and continue to be
read with nested instructions. The platform guide is still supplied in context and
is deduplicated when the project already contains the exact default guide. New,
existing and imported projects all use this first-Agent-open path; generating a
project does not require a configured model or a network request.
