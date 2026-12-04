package com.termux.ui.ide;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.json.JSONObject;

/** Exchanges a missing NDK receipt with the Gradle invocation in a private job directory. */
final class IdeGradleNdk {
    final File init;
    private final File request;

    static IdeGradleNdk prepare(Context context, File job) throws IOException {
        if (!IdeNdk.supportsDevice()) return null;
        return new IdeGradleNdk(context, job);
    }

    private IdeGradleNdk(Context context, File job) throws IOException {
        request = new File(job, "ndk-request.json");
        init = new File(job, "ndk-requirements.gradle");
        try (InputStream input = context.getAssets().open("ide/ndk-requirements.gradle")) {
            byte[] script = new byte[8192];
            int size = 0;
            for (int count; size < script.length && (count = input.read(script, size, script.length - size)) != -1;) {
                size += count;
            }
            if (size == script.length) throw new IOException("NDK discovery script exceeds limit");
            String source = new String(script, 0, size, StandardCharsets.UTF_8)
                .replace("@@REQUEST@@", IdeGradleResourceInputs.groovyLiteral(request.getPath()));
            Files.write(init.toPath(), source.getBytes(StandardCharsets.UTF_8));
        }
    }

    void reset() throws IOException {
        Files.deleteIfExists(request.toPath());
    }

    Request missing() throws Exception {
        if (!request.isFile()) return null;
        if (request.length() > 8192) throw new IOException("Gradle NDK request exceeds limit");
        JSONObject value = new JSONObject(new String(Files.readAllBytes(request.toPath()), StandardCharsets.UTF_8));
        String version = value.getString("version");
        File sdk = new File(value.getString("sdk"));
        String module = value.getString("module");
        if (!version.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:-[a-zA-Z0-9]+)?")
                || !sdk.isAbsolute() || !sdk.equals(sdk.getCanonicalFile()) || !sdk.isDirectory()
                || !module.startsWith(":") || module.indexOf('\n') >= 0 || module.indexOf('\r') >= 0)
            throw new IOException("Invalid Gradle NDK request");
        return new Request(sdk, version, module);
    }

    static final class Request {
        final File sdk;
        final String version, module;

        Request(File sdk, String version, String module) {
            this.sdk = sdk;
            this.version = version;
            this.module = module;
        }
    }
}
