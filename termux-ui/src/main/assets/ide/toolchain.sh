#!/data/data/com.termux/files/usr/bin/bash
set -eu
operation="$1"
export REPO_OS_OVERRIDE=linux
build_tools_versions=(34.0.0 35.0.0)
check_java() {
  test -x "$JAVA_HOME/bin/java" || { echo 'Missing JDK. Prepare tools or select an installed JDK.'; return 1; }
  local version
  version=$("$JAVA_HOME/bin/java" -version 2>&1)
  echo "$version"
  [[ "$version" =~ version\ \"(17|18|19|20|21)\. ]] || { echo 'This Gradle 8.7 template needs JDK 17–21. Select a compatible JDK.'; return 1; }
}
resolve_console_java() {
  check_java >/dev/null 2>&1 && test -x "$JAVA_HOME/bin/javac" && return 0
  test "${IDE_CUSTOM_JAVA:-0}" != 1 || { echo 'Repair the selected custom JDK or change JAVA_HOME in Tool paths.'; return 1; }
  local jdk java_binary
  for jdk in "$PREFIX/lib/jvm/java-17-openjdk" "$PREFIX/lib/jvm/java-21-openjdk" "$PREFIX/opt/openjdk-17" "$PREFIX/opt/openjdk"; do
    if test -x "$jdk/bin/javac" && (export JAVA_HOME="$jdk"; check_java >/dev/null 2>&1); then
      export JAVA_HOME="$jdk"; return 0
    fi
  done
  if test -x "$PREFIX/bin/java"; then
    java_binary=$(readlink -f "$PREFIX/bin/java")
    jdk=$(dirname "$(dirname "$java_binary")")
    if test -x "$jdk/bin/javac" && (export JAVA_HOME="$jdk"; check_java >/dev/null 2>&1); then
      export JAVA_HOME="$jdk"; return 0
    fi
  fi
  return 1
}
check_debug_java() {
  check_java || return 1
  test -x "$JAVA_HOME/bin/javac" || { echo 'Missing javac. Debugging requires a full JDK 17–21; prepare tools or repair the selected JDK.'; return 1; }
  "$JAVA_HOME/bin/javac" -version || { echo 'Cannot run javac from the selected JDK.'; return 1; }
  "$JAVA_HOME/bin/java" --add-modules jdk.jdi -version || { echo 'Missing or unusable jdk.jdi. Debugging requires a full JDK 17–21.'; return 1; }
}
check_debug_tools() {
  local executable
  for executable in gdb bash mkfifo; do
    test -x "$PREFIX/bin/$executable" || { echo "Missing $executable. Prepare tools to install debug dependencies (gdb, bash, coreutils)."; return 1; }
    "$PREFIX/bin/$executable" --version >/dev/null || { echo "Cannot run $executable. Repair the debug dependencies (gdb, bash, coreutils)."; return 1; }
  done
}
check_android() {
  check_java || return 1
  test -f "$ANDROID_HOME/platforms/android-34/android.jar" || { echo 'Missing SDK platform android-34'; return 1; }
  for revision in "${build_tools_versions[@]}"; do
    test -f "$ANDROID_HOME/build-tools/$revision/package.xml" || { echo "Missing SDK build-tools $revision"; return 1; }
  done
  test -x "$IDE_AAPT2" || { echo 'Missing native aapt2 (Termux aapt2 package)'; return 1; }
  "$IDE_AAPT2" version
}
check_qt_runtime() {
  local diagnostic
  test -s "$PREFIX/lib/cmake/Qt6Widgets/Qt6WidgetsConfig.cmake" || {
    echo "Missing Qt Widgets configuration: $PREFIX/lib/cmake/Qt6Widgets/Qt6WidgetsConfig.cmake"; return 1;
  }
  test -s "$PREFIX/lib/qt6/plugins/platformthemes/libqgtk3.so" || {
    echo "Missing Qt GTK platform theme: $PREFIX/lib/qt6/plugins/platformthemes/libqgtk3.so"; return 1;
  }
  test -x "$PREFIX/lib/qt6/uic" || { echo "Missing executable Qt uic: $PREFIX/lib/qt6/uic"; return 1; }
  if ! diagnostic=$("$PREFIX/lib/qt6/uic" --version 2>&1); then
    printf 'Cannot run Qt uic: %s\n%s\n' "$PREFIX/lib/qt6/uic" "$diagnostic"
    return 1
  fi
}
check_graphics() {
  case "$1" in
    c-console|cpp-console) return 0 ;;
    gtk3) test -x "$PREFIX/bin/glib-compile-resources" &&
          test -x "$PREFIX/bin/pkg-config" && "$PREFIX/bin/pkg-config" --exists gtk+-3.0 ;;
    qt6) check_qt_runtime && test -s "$PREFIX/include/vulkan/vulkan.h" ;;
    *) return 2 ;;
  esac
}
check_x11_development() {
  test -s "$PREFIX/include/X11/Xlib.h" && test -s "$PREFIX/lib/libX11.so"
}
native_tool_ready() {
  test -x "$PREFIX/bin/$1" && "$PREFIX/bin/$1" --version >/dev/null 2>&1
}
check_linux_native() {
  local profile="$1" executable
  if test "$profile" = java-console; then
    check_java || return
  else
    for executable in clang clang++ clangd cmake ninja; do
      native_tool_ready "$executable" || { echo "Missing or unusable $executable."; return 1; }
    done
    check_graphics "$profile" || { echo "Missing or unusable $profile development dependencies."; return 1; }
  fi
  if test "${IDE_ALGORITHM:-0}" = 1; then
    native_tool_ready python3 || { echo 'Missing Python 3. Prepare the Algorithm toolchain.'; return 1; }
  fi
  case "$profile" in
    gtk3|qt6) check_x11_development || { echo 'Missing libx11 development files.'; return 1; } ;;
  esac
}
prepare_linux_native() {
  local profile="$1" version x11_repo=0
  local -a graphics packages=() apt_options
  case "$profile" in
    java-console|c-console|cpp-console) graphics=() ;;
    gtk3) graphics=(pkg-config gtk3 glib) ;;
    # Select OpenSSL explicitly: older releases can satisfy Qt's unversioned dependency but lack its ABI.
    qt6) graphics=(qt6-qtbase qt6-qtbase-gtk-platformtheme vulkan-headers openssl) ;;
    *) echo 'Unknown Linux graphics profile.'; return 2 ;;
  esac
  if test "${#graphics[@]}" -gt 0 && ! check_graphics "$profile"; then
    if test "$profile" = qt6; then
      if check_qt_runtime >/dev/null 2>&1; then
        graphics=(vulkan-headers)
      else
        version=$(dpkg-query -W -f='${Version}' qt6-qtbase 2>/dev/null || true)
        case "$version" in
          *+termuxkwin*) echo "Existing Desktop Qt $version is incomplete or cannot run. Repair it from Desktop first."; return 1 ;;
        esac
      fi
    fi
    packages+=("${graphics[@]}")
    x11_repo=1
  fi
  case "$profile" in
    gtk3|qt6)
      if ! check_x11_development; then packages+=(libx11); x11_repo=1; fi
      if [ "${IDE_X_SERVER:-legacy}" = xlorie ] && ! [ -x "$PREFIX/bin/Xlorie" ] &&
         ! native_tool_ready curl; then packages+=(curl); fi
      ;;
  esac
  if test "$profile" = java-console; then
    if ! resolve_console_java; then
      test "${IDE_CUSTOM_JAVA:-0}" != 1 || return 1
      packages+=(openjdk-17)
    fi
  else
    if ! native_tool_ready clang || ! native_tool_ready clang++ || ! native_tool_ready clangd; then packages+=(clang); fi
    if ! native_tool_ready cmake; then packages+=(cmake libexpat); fi
    if ! native_tool_ready ninja; then packages+=(ninja); fi
    # Older readline can satisfy GDB's unversioned package dependency but lack
    # symbols required by the current binary (for example rl_eof_found).
    if ! native_tool_ready gdb; then packages+=(gdb readline); fi
    if ! native_tool_ready bash; then packages+=(bash); fi
    if ! native_tool_ready mkfifo; then packages+=(coreutils); fi
  fi
  if test "${IDE_ALGORITHM:-0}" = 1 && ! native_tool_ready python3; then packages+=(python); fi
  if test "${#packages[@]}" -eq 0; then
    echo "Existing $profile development tools reused."
    return 0
  fi
  apt_options=(-o Dpkg::Use-Pty=0 -o APT::Color=0 -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold)
  export DEBIAN_FRONTEND=noninteractive
  echo "Installing missing $profile dependencies from the configured Termux repositories…"
  apt-get update "${apt_options[@]}" -o APT::Update::Error-Mode=any || return
  if test "$x11_repo" = 1 &&
     ! test "$(dpkg-query -W -f='${db:Status-Status}' x11-repo 2>/dev/null)" = installed; then
    apt-get install "${apt_options[@]}" -y --no-remove --no-install-recommends x11-repo || return
    apt-get update "${apt_options[@]}" -o APT::Update::Error-Mode=any || return
  fi
  # APT can keep an older installed libc++ when the package only declares an unversioned dependency.
  if test "$profile" != java-console; then packages=(libc++ "${packages[@]}"); fi
  apt-get install "${apt_options[@]}" -y --no-remove --no-install-recommends "${packages[@]}" || return
  if test "$profile" = java-console; then resolve_console_java || return 1; fi
  check_linux_native "$profile" || return
  if test "$profile" != java-console; then check_debug_tools; fi
}
check_windows() {
  local executable
  for executable in cmake ninja; do
    native_tool_ready "$executable" || { echo "Missing or unusable $executable."; return 1; }
  done
  if ! native_tool_ready x86_64-w64-mingw32-clang++ && ! native_tool_ready x86_64-w64-mingw32-g++; then
    echo 'Missing Windows x64 cross compiler. Install the Termux llvm-mingw-w64 package.'
    return 1
  fi
}
check_windows_debug() {
  check_windows || return
  local executable
  for executable in x86_64-w64-mingw32-clang++ clang python mkfifo; do
    native_tool_ready "$executable" || { echo "Missing $executable. Prepare the Windows debug tools."; return 1; }
  done
  check_x11_development || { echo 'Missing libx11 development files.'; return 1; }
}
prepare_windows() {
  local -a packages=() apt_options
  local x11_repo=0
  if ! native_tool_ready cmake; then packages+=(cmake libexpat); fi
  if ! native_tool_ready ninja; then packages+=(ninja); fi
  if ! native_tool_ready x86_64-w64-mingw32-clang++; then packages+=(llvm-mingw-w64); fi
  if ! native_tool_ready clang; then packages+=(clang); fi
  if ! native_tool_ready python; then packages+=(python); fi
  if ! native_tool_ready mkfifo; then packages+=(coreutils); fi
  if ! check_x11_development; then packages+=(libx11); x11_repo=1; fi
  if [ "${IDE_X_SERVER:-legacy}" = xlorie ] && ! [ -x "$PREFIX/bin/Xlorie" ] &&
     ! native_tool_ready curl; then packages+=(curl); fi
  if test "${#packages[@]}" -gt 0; then
    apt_options=(-o Dpkg::Use-Pty=0 -o APT::Color=0 -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold)
    export DEBIAN_FRONTEND=noninteractive
    apt-get update "${apt_options[@]}" -o APT::Update::Error-Mode=any || return
    if test "$x11_repo" = 1 &&
       ! test "$(dpkg-query -W -f='${db:Status-Status}' x11-repo 2>/dev/null)" = installed; then
      apt-get install "${apt_options[@]}" -y --no-remove --no-install-recommends x11-repo || return
      apt-get update "${apt_options[@]}" -o APT::Update::Error-Mode=any || return
    fi
    apt-get install "${apt_options[@]}" -y --no-remove --no-install-recommends "${packages[@]}" || return
  fi
  check_windows_debug
}
case "$operation" in
prepare-windows)
  prepare_windows
  ;;
check-windows)
  check_windows
  ;;
check-windows-debug)
  check_windows_debug
  ;;
prepare-linux-native)
  prepare_linux_native "${2:-}"
  ;;
check-linux-native)
  check_linux_native "${2:-}"
  ;;
prepare)
  missing=()
  sdk_packages=()
  test -f "$ANDROID_HOME/platforms/android-34/android.jar" || sdk_packages+=('platforms;android-34')
  if ! test -s "$ANDROID_HOME/sources/android-34/android/app/Activity.java" &&
     ! test -s "$ANDROID_HOME/sources/android-34.zip"; then
    sdk_packages+=('sources;android-34')
  fi
  for revision in "${build_tools_versions[@]}"; do
    test -f "$ANDROID_HOME/build-tools/$revision/package.xml" || sdk_packages+=("build-tools;$revision")
  done
  if ! check_debug_java; then
    test "${IDE_CUSTOM_JAVA:-0}" != 1 || { echo 'The selected custom JDK is incompatible or incomplete for debugging. Repair it or change JAVA_HOME in Tool paths.'; exit 1; }
    missing+=(openjdk-17)
  fi
  repair_native=0
  if ! test -x "$IDE_AAPT2" || ! "$IDE_AAPT2" version >/dev/null 2>&1; then repair_native=1; fi
  for package in aapt2 curl unzip xz-utils ctags git openssh clang cmake ninja gdb bash coreutils; do
    case "$package" in
      aapt2) executable="$IDE_AAPT2";;
      openssh) executable="$PREFIX/bin/ssh";;
      xz-utils) executable="$PREFIX/bin/xz";;
      coreutils) executable="$PREFIX/bin/mkfifo";;
      *) executable="$PREFIX/bin/$package";;
    esac
    if ! test -x "$executable"; then missing+=("$package"); fi
  done
  if test -x "$PREFIX/bin/clang" && { ! test -x "$PREFIX/bin/clang++" || ! test -x "$PREFIX/bin/clangd"; }; then
    missing+=(clang)
  fi
  if test "${#missing[@]}" -gt 0 || test "$repair_native" = 1 || test "${#sdk_packages[@]}" -gt 0; then
    available=$(df -Pk "$HOME" | awk 'END { print $4 }')
    test "$available" -ge 1228800 || { echo 'At least 1.2 GiB free space is required to prepare Android tools.'; exit 1; }
  fi
  if test "${#missing[@]}" -gt 0 || test "$repair_native" = 1; then
    echo 'Refreshing Termux package indexes…'
    apt_options=(-o Dpkg::Use-Pty=0 -o APT::Color=0 -o Dpkg::Progress-Fancy=0)
    apt-get update "${apt_options[@]}" -o APT::Update::Error-Mode=any
    echo 'Synchronizing Termux base dependencies…'
    DEBIAN_FRONTEND=noninteractive apt-get full-upgrade "${apt_options[@]}" \
      -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
      -y --no-remove
    if test "${#missing[@]}" -gt 0; then
      echo 'Installing required Termux packages…'
      DEBIAN_FRONTEND=noninteractive apt-get install "${apt_options[@]}" \
        -o Dpkg::Options::=--force-confdef -o Dpkg::Options::=--force-confold \
        -y --no-remove --no-install-recommends "${missing[@]}"
    fi
  else echo 'All required Termux packages already installed; skipping apt downloads.'; fi
  # Verify the native package before spending time downloading SDK components.
  test -x "$IDE_AAPT2" || { echo 'Missing native aapt2 after package installation (Termux aapt2 package).'; exit 1; }
  for executable in xz ctags git ssh clang clang++ clangd cmake ninja; do
    test -x "$PREFIX/bin/$executable" || { echo "Missing $executable after package installation."; exit 1; }
  done
  "$IDE_AAPT2" version
  check_debug_tools
  # Resolve again after installation; existing compatible custom JDKs are retained.
  if ! check_debug_java; then
    test "${IDE_CUSTOM_JAVA:-0}" != 1 || { echo 'The selected custom JDK is incomplete for debugging. Repair it or change JAVA_HOME in Tool paths.'; exit 1; }
    resolved_jdk=''
    for jdk in "$PREFIX/lib/jvm/java-17-openjdk" "$PREFIX/lib/jvm/java-21-openjdk" "$PREFIX/opt/openjdk-17" "$PREFIX/opt/openjdk"; do
      if (export JAVA_HOME="$jdk"; check_debug_java); then resolved_jdk="$jdk"; break; fi
    done
    if test -z "$resolved_jdk" && test -x "$PREFIX/bin/java"; then
      java_binary=$(readlink -f "$PREFIX/bin/java")
      jdk=$(dirname "$(dirname "$java_binary")")
      if (export JAVA_HOME="$jdk"; check_debug_java); then resolved_jdk="$jdk"; fi
    fi
    test -n "$resolved_jdk" || { echo 'No usable full JDK 17–21 with javac and jdk.jdi after package installation.'; exit 1; }
    export JAVA_HOME="$resolved_jdk"
    export PATH="$JAVA_HOME/bin:$PREFIX/bin:/system/bin"
    check_debug_java
  fi
  if test "${#sdk_packages[@]}" -eq 0; then
    check_android
    echo 'Existing compatible SDK reused; no SDK download required.'
    exit 0
  fi
  manager=''
  for tool in "$ANDROID_HOME"/cmdline-tools/*/bin/sdkmanager "$ANDROID_HOME/tools/bin/sdkmanager"; do
    if test -f "$tool"; then manager="$tool"; break; fi
  done
  if test -z "$manager"; then
    cache="$HOME/.cache/termux-ide"
    mkdir -p "$cache" "$ANDROID_HOME/cmdline-tools"
    archive="$cache/commandlinetools-linux-11479570_latest.zip"
    checksum=9673a4b9bdfc49a26022b047af0b8a91da74ed951ffd7dbe04181bce36980e6d
    if ! echo "$checksum  $archive" | sha256sum -c - >/dev/null 2>&1; then
      echo 'Downloading Android command-line tools…'
      curl --silent --show-error --fail --location --retry 3 --output "$archive.part" https://dl.google.com/android/repository/commandlinetools-linux-11479570_latest.zip
      echo "$checksum  $archive.part" | sha256sum -c -
      mv "$archive.part" "$archive"
    fi
    unpack=$(mktemp -d "$cache/unpack.XXXXXXXX")
    trap 'rm -rf -- "$unpack"' EXIT
    unzip -q "$archive" -d "$unpack"
    test ! -e "$ANDROID_HOME/cmdline-tools/13.0" || { echo 'Incomplete cmdline-tools/13.0 exists; choose another SDK path or repair it.'; exit 1; }
    mv "$unpack/cmdline-tools" "$ANDROID_HOME/cmdline-tools/13.0"
    manager="$ANDROID_HOME/cmdline-tools/13.0/bin/sdkmanager"
  fi
  # User explicitly accepts SDK licenses in the preparation dialog.
  yes | bash "$manager" --sdk_root="$ANDROID_HOME" --licenses
  yes | bash "$manager" --sdk_root="$ANDROID_HOME" "${sdk_packages[@]}"
  check_android
  test -s "$ANDROID_HOME/sources/android-34/android/app/Activity.java" ||
    test -s "$ANDROID_HOME/sources/android-34.zip" ||
    { echo 'Missing SDK sources for android-34'; exit 1; }
  echo 'Android Java tools ready. NDK/externalNativeBuild is not verified.'
  ;;
check)
  result=0
  check_android || result=1
  check_debug_java || result=1
  check_debug_tools || result=1
  if command -v clang >/dev/null; then
    probe=$(mktemp -d "$TMPDIR/ide-native.XXXXXXXX")
    trap 'rm -rf -- "$probe"' EXIT
    printf 'int main(void) { return 0; }\n' > "$probe/main.c"
    if clang "$probe/main.c" -o "$probe/test" && "$probe/test"; then
      echo 'Native C compile and execution: passed.'
    else echo 'Native C compile or execution: failed.'; result=1; fi
  else echo 'Clang is not installed; native C was not tested.'; fi
  if command -v clang++ >/dev/null; then
    cpp=$(mktemp -d "$TMPDIR/ide-cpp.XXXXXXXX")
    printf '#include <iostream>\nint main() { std::cout << "C++ native probe passed\\n"; }\n' > "$cpp/main.cpp"
    if clang++ "$cpp/main.cpp" -o "$cpp/test" && "$cpp/test"; then
      echo 'Native C++ compile and execution: passed.'
    else echo 'Native C++ compile or execution: failed.'; result=1; fi
    rm -rf -- "$cpp"
  else echo 'Clang++ is not installed; native C++ was not tested.'; fi
  command -v cmake || true
  command -v ninja || true
  echo 'Gradle externalNativeBuild/NDK ABI and API compatibility is NOT verified.'
  exit "$result"
  ;;
build|gradle|gradle-batch)
  shift
  targets=()
  if test "$operation" = gradle-batch; then
    while test "$#" -gt 0; do
      case "$1" in :?*) targets+=("$1"); shift ;; *) break ;; esac
    done
    test "${#targets[@]}" -gt 0 || { echo 'Select synchronized Gradle targets.'; exit 2; }
  else
    test "$#" -ge 1 || { echo 'Select exactly one Gradle task from the synchronized model.'; exit 2; }
    case "$1" in :?*) ;; *) echo 'Invalid Gradle task path'; exit 2;; esac
    targets+=("$1")
    shift
  fi
  gradle_options=(--no-daemon --console=plain --max-workers=2 --no-watch-fs)
  while test "$#" -gt 0; do
    case "$1" in
    --stacktrace|--info|--debug|--scan|--build-cache|--offline)
      gradle_options+=("$1"); shift ;;
    --warning-mode)
      test "${2:-}" = all || { echo 'Invalid Gradle warning mode'; exit 2; }
      gradle_options+=("$1" "$2"); shift 2 ;;
    *) echo 'Select exactly one Gradle task and supported Gradle options.'; exit 2 ;;
    esac
  done
  check_java
  if test "$operation" = build; then
    test -x "$IDE_AAPT2" || { echo 'Install native aapt2 first (Prepare tools).'; exit 1; }
    test -d "$ANDROID_HOME/platforms" || { echo 'Android SDK not found.'; exit 1; }
  fi
  if test -n "${IDE_GRADLE_INSTALLATION:-}"; then
    gradle_command="$IDE_GRADLE_INSTALLATION/bin/gradle"
    test -x "$gradle_command" || { echo 'Gradle installation has no executable bin/gradle.'; exit 1; }
  else
    gradle_command=./gradlew
    test -f "$gradle_command" || { echo 'Project has no Gradle Wrapper (gradlew).'; exit 1; }
  fi
  # Optional, verified per-job LogSender AAR.
  if test -n "${IDE_LOGSENDER_INIT:-}"; then
    test -f "$IDE_LOGSENDER_INIT" || { echo 'LogSender init script missing'; exit 1; }
    gradle_options+=(--init-script "$IDE_LOGSENDER_INIT")
  fi
  if test -n "${IDE_GRADLE_NDK_INIT:-}"; then
    test -f "$IDE_GRADLE_NDK_INIT" || { echo 'Gradle NDK discovery script missing'; exit 1; }
    gradle_options+=(--init-script "$IDE_GRADLE_NDK_INIT")
  fi
  launch_options=("-Dorg.gradle.java.home=$JAVA_HOME")
  if test -n "${IDE_AAPT2:-}"; then launch_options=("-Pandroid.aapt2FromMavenOverride=$IDE_AAPT2" "${launch_options[@]}"); fi
  bash "$gradle_command" "${launch_options[@]}" "${gradle_options[@]}" "${targets[@]}"
  ;;
*) echo 'Unknown IDE operation'; exit 2 ;;
esac
