package com.termux.ui.wine.data;

import com.termux.ui.wine.domain.RuntimeProfile;
import com.termux.ui.wine.domain.TurnipComponents;
import com.termux.ui.wine.domain.ZinkComponents;
import com.termux.ui.wine.domain.VortekComponents;
import com.termux.ui.wine.recovery.GameAssetMutationLock;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

/** Not executable. No defaults, migration or writes until an explicitly validated publish. */
public final class RuntimeProfileEditDraft {
    private static final List<String> SCALARS = Collections.unmodifiableList(Arrays.asList(
        "winePackage", "graphicsDriver", "dxWrapper", "audioDriver", "resolution", "box64Preset",
        "inputProfileId", "xinputEnabled", "dinputEnabled", "launchExecutionMode"));
    private final File source;
    private final byte[] original;
    private final Properties values = new Properties();
    private final Properties initial = new Properties();
    private final RuntimeProfileBinding binding;
    private final RuntimeProfile originalProfile;

    RuntimeProfileEditDraft(File source, String id) throws IOException {
        this.source = source;
        if (!source.isFile() || !source.getAbsoluteFile().equals(source.getCanonicalFile())
                || source.length() > 1024 * 1024) throw new IOException("runtime_profile_source_unreadable");
        original = Files.readAllBytes(source.toPath());
        try {
            values.load(new ByteArrayInputStream(original));
            binding = FileRuntimeProfileRepository.validateEditStructure(values, id);
            initial.putAll(values);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("runtime_profile_edit_structure_invalid", invalid);
        }
        RuntimeProfile valid;
        try { valid = build(); }
        catch (IOException invalidFields) { valid = null; }
        originalProfile = valid;
    }

    public RuntimeProfileBinding getBinding() { return binding; }
    public Optional<RuntimeProfile> getOriginalProfile() { return Optional.ofNullable(originalProfile); }

    // Display values belong to the draft. An empty display never supplies a missing stored value.
    private String text(String key) { return values.getProperty(key, ""); }
    public String getWinePackage() { return text("winePackage"); }
    public String getGraphicsDriver() { return text("graphicsDriver"); }
    public String getDxWrapper() { return text("dxWrapper"); }
    public String getAudioDriver() { return text("audioDriver"); }
    public String getResolution() { return text("resolution"); }
    public String getBox64Preset() { return text("box64Preset"); }
    public String getInputProfileId() { return text("inputProfileId"); }
    public String getContainerId() { return binding.getContainerId(); }
    public com.termux.ui.wine.domain.GameRuntimeBackendType getRuntimeBackendType() {
        return binding.getRuntimeBackendType();
    }
    public com.termux.ui.domain.LaunchExecutionMode getLaunchExecutionMode() {
        try { return com.termux.ui.domain.LaunchExecutionMode.fromStorageValue(text("launchExecutionMode")); }
        catch (IllegalArgumentException invalid) { return null; }
    }
    public boolean isVirtualDesktopEnabled() {
        return !"0".equals(getEnvironment().get(RuntimeProfile.VIRTUAL_DESKTOP_ENV));
    }
    public Map<String, String> getEnvironment() { return map("environment"); }
    private Map<String, String> map(String prefix) {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = 0; i < Integer.parseInt(values.getProperty(prefix + ".count")); i++)
            result.put(values.getProperty(prefix + "." + i + ".key"),
                values.getProperty(prefix + "." + i + ".value", ""));
        return Collections.unmodifiableMap(result);
    }
    public boolean hasChanges() { return !initial.equals(values); }

    public void replaceParameters(String wine, String graphics, String dx, String audio, String resolution,
            String box64, Map<String, String> environment, String input,
            com.termux.ui.domain.LaunchExecutionMode mode) {
        // Untouched invalid/missing fields survive unrelated edits; no executable object is built.
        putChanged("winePackage", wine);
        putChanged("graphicsDriver", graphics);
        putChanged("dxWrapper", dx);
        putChanged("audioDriver", audio);
        putChanged("resolution", resolution);
        putChanged("box64Preset", box64);
        putChanged("inputProfileId", input);
        if (mode != null) putChanged("launchExecutionMode", mode.getStorageValue());
        setEnvironment(environment);
    }

    private void putChanged(String key, String value) {
        if (value != null && !Objects.equals(text(key), value)) values.setProperty(key, value);
    }

    public void setEnvironment(Map<String, String> environment) {
        if (environment.equals(getEnvironment())) return;
        if (environment.size() > 256) throw new IllegalArgumentException("runtime_profile_map_limit");
        for (Map.Entry<String, String> entry : environment.entrySet())
            if (entry.getKey() == null || !entry.getKey().matches("[A-Za-z_][A-Za-z0-9_]*")
                    || entry.getValue() == null) throw new IllegalArgumentException("invalid_environment_entry");
        values.keySet().removeIf(key -> key.toString().startsWith("environment."));
        values.setProperty("environment.count", Integer.toString(environment.size()));
        int index = 0;
        for (Map.Entry<String, String> entry : environment.entrySet()) {
            values.setProperty("environment." + index + ".key", entry.getKey());
            values.setProperty("environment." + index++ + ".value", entry.getValue());
        }
    }

    /** Used to bind rotated UI drafts to these exact source bytes. */
    public String sourceToken() {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(original);
            StringBuilder token = new StringBuilder();
            for (byte b : digest) token.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
            return token.toString();
        } catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    public List<String> fields() {
        List<String> result = new ArrayList<>(SCALARS);
        for (String prefix : Arrays.asList("environment", "componentVersions")) {
            int count = Integer.parseInt(values.getProperty(prefix + ".count"));
            for (int i = 0; i < count; i++) result.add(prefix + ":" + values.getProperty(prefix + "." + i + ".key"));
        }
        String zink = "environment:" + ZinkComponents.KEY;
        if (TurnipComponents.uses(values.getProperty("graphicsDriver")) && !result.contains(zink)) result.add(zink);
        return Collections.unmodifiableList(result);
    }

    public String get(String field) { return values.getProperty(storageKey(field, false)); }

    public void set(String field, String value) {
        if (!fields().contains(field) || value == null) throw new IllegalArgumentException("invalid_edit_field");
        values.setProperty(storageKey(field, true), value);
    }

    private String storageKey(String field, boolean create) {
        if (SCALARS.contains(field)) return field;
        int separator = field.indexOf(':');
        if (separator < 0) throw new IllegalArgumentException("invalid_edit_field");
        String prefix = field.substring(0, separator), key = field.substring(separator + 1);
        if (!prefix.equals("environment") && !prefix.equals("componentVersions"))
            throw new IllegalArgumentException("invalid_edit_field");
        int count = Integer.parseInt(values.getProperty(prefix + ".count"));
        for (int i = 0; i < count; i++)
            if (key.equals(values.getProperty(prefix + "." + i + ".key"))) return prefix + "." + i + ".value";
        if (create) {
            if (count >= 256) throw new IllegalArgumentException("runtime_profile_map_limit");
            values.setProperty(prefix + ".count", Integer.toString(count + 1));
            values.setProperty(prefix + "." + count + ".key", key);
        }
        return prefix + "." + count + ".value";
    }

    public String fieldError(String field) {
        String value = get(field);
        if (value == null || (value.isEmpty() && !field.equals("inputProfileId"))) return "required";
        if ((field.equals("xinputEnabled") || field.equals("dinputEnabled"))
                && !value.equals("true") && !value.equals("false")) return "true / false";
        if (field.equals("environment:" + ZinkComponents.KEY) &&
                !ZinkComponents.matchesDriver(getGraphicsDriver(), value))
            return "zink_selection_invalid";
        if (field.equals("environment:" + com.termux.ui.wine.domain.OpenGLComponents.HOST_KEY)
                && !com.termux.ui.wine.domain.OpenGLComponents.isHost(value)) return "virgl_host_selection_invalid";
        if (field.equals("environment:" + RuntimeProfile.VIRTUAL_DESKTOP_ENV)
                && !value.equals("0") && !value.equals("1")) return "invalid_wine_virtual_desktop";
        if (field.equals("launchExecutionMode")) {
            try { com.termux.ui.domain.LaunchExecutionMode.fromStorageValue(value); }
            catch (IllegalArgumentException invalid) { return "invalid_execution_mode"; }
        }
        if (field.startsWith("componentVersions:")) {
            try { if (Integer.parseInt(value) < 1) return "invalid_component_version"; }
            catch (NumberFormatException invalid) { return "invalid_component_version"; }
        }
        return null;
    }

    public RuntimeProfile build() throws IOException {
        try {
            RuntimeProfile profile = FileRuntimeProfileRepository.decodeProperties(values);
            ZinkComponents.selected(profile);
            VortekComponents.validateCombination(profile);
            return profile;
        } catch (IOException | IllegalArgumentException invalid) {
            throw new IOException(FileRuntimeProfileRepository.profileFailureReason(invalid), invalid);
        }
    }

    @FunctionalInterface public interface Publication { void publish() throws IOException; }

    /** Verify immediately before publication, under the same locks as metadata mutations/saves. */
    public void publish(RuntimeProfile replacement, Publication publication) throws IOException {
        GameAssetMutationLock.call(() -> {
            synchronized (FileRuntimeProfileRepository.EDIT_LOCK) {
                if (!replacement.getId().equals(binding.getId())
                        || !replacement.getContainerId().equals(binding.getContainerId())
                        || replacement.getRuntimeBackendType() != binding.getRuntimeBackendType()
                        || !replacement.getRootfsPackage().equals(values.getProperty("rootfsPackage")))
                    throw new IOException("runtime_profile_edit_binding_changed");
                if (!source.isFile() || source.length() != original.length || !source.getAbsoluteFile().equals(source.getCanonicalFile())
                        || !Arrays.equals(original, Files.readAllBytes(source.toPath())))
                    throw new IOException("runtime_profile_edit_conflict");
                ZinkComponents.selected(replacement);
                VortekComponents.validateCombination(replacement);
                try { publication.publish(); }
                catch (IOException | RuntimeException failure) {
                    // The Game record is published last. Restore the exact source on write failure.
                    if (!source.isFile() || source.length() != original.length || !Arrays.equals(original, Files.readAllBytes(source.toPath()))) {
                        File temporary = new File(source.getParentFile(), source.getName() + ".restore.tmp");
                        try {
                            try (FileOutputStream output = new FileOutputStream(temporary)) {
                                output.write(original); output.getFD().sync();
                            }
                            if (!temporary.renameTo(source)) throw new IOException("runtime_profile_restore_failed");
                        } catch (IOException restore) { failure.addSuppressed(restore); }
                        finally { temporary.delete(); }
                    }
                    throw failure;
                }
            }
            return null;
        });
    }
}
