package com.itsaky.androidide.utils;
public final class DocumentUtils {public static boolean isSameFile(java.nio.file.Path first,java.nio.file.Path second){return first.toAbsolutePath().normalize().equals(second.toAbsolutePath().normalize());}}
