package com.termux.ui.files.network;

import static org.junit.Assert.*;

import org.junit.Test;

import java.io.IOException;

public class RemotePathTest {
    @Test
    public void keepsUnicodeAndSpacesWithoutLocalPathSemantics() throws Exception {
        assertEquals("/共享/中文 空格/文件.txt", RemotePath.child("/共享/中文 空格/", "文件.txt"));
        assertEquals("/共享", RemotePath.parent("/共享/文件"));
    }

    @Test
    public void rejectsTraversalSeparatorsControlAndSiblingRoots() throws Exception {
        for (String name : new String[] {"..", ".", "a/b", "a\\b", "a\nDELE file", "\0", " "}) {
            try {
                RemotePath.child("/root", name);
                fail(name);
            } catch (IOException expected) {
            }
        }
        for (String path :
                new String[] {"/root/../etc", "/rootish/file", "relative", "/root/a\\b"}) {
            try {
                RemotePath.scoped("/root", path);
                fail(path);
            } catch (IOException expected) {
            }
        }
        assertEquals("/root/a", RemotePath.scoped("/root", "/root//a/"));
    }
}
