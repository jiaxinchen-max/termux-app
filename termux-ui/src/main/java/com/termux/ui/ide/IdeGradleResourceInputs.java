package com.termux.ui.ide;

import android.content.Context;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;

/** Job-private SDK hook. Resource priority is computed inside the project's original AGP. */
final class IdeGradleResourceInputs {
    private static final String[] SUPPORTED_AGP = {"8.5.2", "8.6.1", "8.10.1", "8.13.2"};

    private IdeGradleResourceInputs() { }
    static boolean supportsAgp(String version) {
        for (String supported : SUPPORTED_AGP) if (supported.equals(version)) return true;
        return false;
    }

    static File prepare(Context context, File job, File project, JSONObject selections) throws Exception {
        String script;
        try (InputStream input = context.getAssets().open("ide/resource-inputs.gradle")) {
            script = new String(read(input, 24576), StandardCharsets.UTF_8);
        }
        return prepare(job, project, selections, script);
    }

    static File prepare(File job, File project, JSONObject selections, String script) throws Exception {
        File request = new File(job, "resource-input-request.json"), output = new File(job, "resource-inputs.json");
        Files.write(request.toPath(), new JSONObject().put("project", project.getCanonicalPath())
            .put("selections", selections).toString().getBytes(StandardCharsets.UTF_8));
        File init = new File(job, "resource-inputs.gradle");
        script = script.replace("@@REQUEST@@", groovyLiteral(request.getPath()))
            .replace("@@OUTPUT@@", groovyLiteral(output.getPath()))
            .replace("@@SUPPORTED_AGP@@", "'" + String.join("', '", SUPPORTED_AGP) + "'");
        Files.write(init.toPath(), script.getBytes(StandardCharsets.UTF_8));
        return init;
    }

    static String groovyLiteral(String value) {
        return "'" + value.replace("\\", "\\\\").replace("'", "\\'").replace("\r", "\\r").replace("\n", "\\n") + "'";
    }

    static void attach(JSONObject model, File job) throws Exception {
        JSONObject exported = null;
        String failure = "Resource inputs were not exported. Synchronize with a supported AGP version.";
        try (InputStream in = new FileInputStream(new File(job, "resource-inputs.json"))) {
            JSONObject candidate = new JSONObject(new String(read(in, 1048576), StandardCharsets.UTF_8));
            if (candidate.getInt("schemaVersion") != 1 || !"AGP DependencyResourcesComputer.compute".equals(candidate.getString("engine"))
                || !new File(model.getString("project")).getCanonicalPath().equals(candidate.getString("project")))
                throw new IOException("Resource input model identity mismatch");
            exported = candidate.getJSONObject("modules");
            if (exported.length() > 128) throw new IOException("Resource module limit");
        } catch (Exception error) { exported = null; failure = error.getMessage() == null ? failure : error.getMessage(); }
        JSONArray modules = model.getJSONArray("modules");
        for (int i = 0; i < modules.length(); i++) {
            JSONObject module = modules.getJSONObject(i);
            if (!"Android".equals(module.optString("type"))) continue;
            JSONObject inputs = exported == null ? null : exported.optJSONObject(module.getJSONObject("metadata").getString("projectPath"));
            if (inputs == null) inputs = new JSONObject().put("status", "unavailable").put("message", failure);
            else if (!module.getString("variant").equals(inputs.optString("variant")))
                inputs = new JSONObject().put("status", "unavailable").put("message", "Resource input variant mismatch. Synchronize again.");
            module.put("gradleResourceInputs", inputs);
        }
    }

    private static byte[] read(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] bytes = new byte[4096]; int count;
        while ((count = in.read(bytes)) != -1) {
            if (out.size() + count > limit) throw new IOException("Resource input model size limit");
            out.write(bytes, 0, count);
        }
        return out.toByteArray();
    }
}
