package com.termux.ui.files;

/** Test-only syscall adapter; exercises actual Linux O_PATH/chmod under the non-root test UID. */
public final class HostDirectoryPermissions {
    private static final DirectoryPermissions.Repair ANDROID = DirectoryPermissions.repair;
    private HostDirectoryPermissions() { }
    public static void install() {
        DirectoryPermissions.repair = path -> {
            String script = "import os,stat,sys\np=sys.argv[1]\ns=os.lstat(p)\n"
                + "assert stat.S_ISDIR(s.st_mode) and s.st_uid==os.getuid()\n"
                + "f=os.open(p,os.O_PATH|os.O_DIRECTORY|os.O_NOFOLLOW|os.O_CLOEXEC)\n"
                + "try:\n t=os.fstat(f)\n assert (t.st_dev,t.st_ino,t.st_uid)==(s.st_dev,s.st_ino,s.st_uid)\n"
                + " os.chmod('/proc/self/fd/'+str(f),stat.S_IMODE(t.st_mode)|0o700)\nfinally: os.close(f)\n";
            try {
                Process process = new ProcessBuilder("python3", "-c", script, path.toString()).redirectErrorStream(true).start();
                byte[] output = new byte[4096]; int n = process.getInputStream().read(output);
                if (process.waitFor() != 0) throw new java.io.IOException("host_permission_repair_failed: "
                    + (n > 0 ? new String(output, 0, n, java.nio.charset.StandardCharsets.UTF_8) : ""));
            } catch (InterruptedException error) { Thread.currentThread().interrupt(); throw new java.io.IOException(error); }
        };
    }
    public static void reset() { DirectoryPermissions.repair = ANDROID; }
}
