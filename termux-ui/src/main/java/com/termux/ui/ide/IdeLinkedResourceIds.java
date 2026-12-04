package com.termux.ui.ide;

import com.termux.ide.plugin.api.LayoutArchivePlugin;
import com.termux.ide.plugin.api.ResourcePlugin;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Read-only snapshot of the selected application's AAPT2 --emit-ids output. */
final class IdeLinkedResourceIds {
    final File file;
    final String applicationId;

    private IdeLinkedResourceIds(File file, String applicationId) {
        this.file = file;
        this.applicationId = applicationId;
    }

    static IdeLinkedResourceIds fromModel(File project, JSONObject artifact, String variant) throws IOException {
        if (artifact == null) return null;
        String applicationId = artifact.optString("applicationId");
        String path = artifact.optString("path");
        File file = new File(path);
        if (!variant.equals(artifact.optString("variant")) || applicationId.isEmpty()
            || !ResourcePlugin.Namespace.valid(applicationId) || path.length() > 4096
            || !file.isAbsolute() || !file.getName().equals("stableIds.txt")) {
            throw new IOException("Invalid linked resource IDs artifact");
        }
        // Allow a platform alias above the project, such as /data/data, but reject links inside it.
        File anchor = file.getParentFile();
        while (anchor != null && !anchor.getCanonicalFile().equals(project)) anchor = anchor.getParentFile();
        File canonical = file.getCanonicalFile();
        if (anchor == null || !canonical.toPath().startsWith(project.toPath())
            || !new File(project, anchor.toPath().relativize(file.toPath()).toString()).equals(canonical)) {
            throw new IOException("Linked resource IDs artifact outside project or symlinked");
        }
        return new IdeLinkedResourceIds(canonical, applicationId);
    }

    String snapshot() throws IOException {
        if (!file.equals(file.getCanonicalFile())) throw new IOException("Linked resource IDs artifact changed to a symlink");
        if (!file.exists()) return "";
        int limit = LayoutArchivePlugin.LinkedResourceIds.MAX_SYMBOL_BYTES;
        if (!file.isFile() || file.length() > limit) throw new IOException("Linked resource IDs file limit");
        try (InputStream input = new FileInputStream(file); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("Linked resource IDs cancelled");
                if (output.size() + count > limit) throw new IOException("Linked resource IDs file limit");
                output.write(buffer, 0, count);
            }
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString();
        }
    }

    void assertUnchanged(String expected) throws IOException {
        if (!expected.equals(snapshot())) throw new IOException("Linked resource IDs changed during preview preparation");
    }
}
