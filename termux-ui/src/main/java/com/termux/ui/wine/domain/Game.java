package com.termux.ui.wine.domain;

import com.termux.ui.domain.DomainValidation;

import java.util.List;

/** Immutable reference to a user-owned local Windows game. */
public final class Game {

    public static final int SCHEMA_VERSION = 1;
    /** Reserved entry token, never a host file. Only the PRoot launcher interprets it. */
    public static final String WINE_FILE_BROWSER = ".wine-builtins/winefile.exe";
    /** Internal Native launch entry; only valid for a desktop-only launch. */
    public static final String NATIVE_DESKTOP = ".wine-builtins/desktop";

    public boolean isWineFileBrowser() { return WINE_FILE_BROWSER.equals(executable); }
    public boolean isNativeDesktop() { return NATIVE_DESKTOP.equals(executable); }

    private final String id;
    private final String name;
    private final String rootUri;
    private final String executable;
    private final String workingDirectory;
    private final List<String> arguments;
    private final String artworkUri;
    private final long lastPlayedAt;
    private final long createdAt;

    public Game(String id, String name, String rootUri, String executable,
                String workingDirectory, List<String> arguments, String artworkUri,
                long lastPlayedAt) {
        this(id, name, rootUri, executable, workingDirectory, arguments, artworkUri,
            lastPlayedAt, System.currentTimeMillis());
    }

    public Game(String id, String name, String rootUri, String executable,
                String workingDirectory, List<String> arguments, String artworkUri,
                long lastPlayedAt, long createdAt) {
        this.id = DomainValidation.requireText(id, "id");
        this.name = DomainValidation.requireText(name, "name");
        this.rootUri = DomainValidation.requireText(rootUri, "rootUri");
        this.executable = DomainValidation.requireText(executable, "executable");
        this.workingDirectory = DomainValidation.requireText(workingDirectory, "workingDirectory");
        this.arguments = DomainValidation.immutableTextList(arguments, "arguments");
        this.artworkUri = DomainValidation.optionalText(artworkUri);
        if (lastPlayedAt < 0) {
            throw new IllegalArgumentException("lastPlayedAt must not be negative");
        }
        this.lastPlayedAt = lastPlayedAt;
        if (createdAt < 0) throw new IllegalArgumentException("invalid_creation_time");
        this.createdAt = createdAt;
    }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getRootUri() { return rootUri; }
    public String getExecutable() { return executable; }
    public String getWorkingDirectory() { return workingDirectory; }
    public List<String> getArguments() { return arguments; }
    public String getArtworkUri() { return artworkUri; }
    public long getLastPlayedAt() { return lastPlayedAt; }
    public long getCreatedAt() { return createdAt; }

    public Game withLastPlayedAt(long playedAt) {
        return new Game(id, name, rootUri, executable, workingDirectory,
            arguments, artworkUri, playedAt, createdAt);
    }

    public Game withLaunchDetails(String name, String workingDirectory, List<String> arguments) {
        return new Game(id, name, rootUri, executable, workingDirectory,
            arguments, artworkUri, lastPlayedAt, createdAt);
    }
}
