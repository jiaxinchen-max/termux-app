package com.termux.ide;

import com.itsaky.androidide.builder.model.DefaultLibrary;
import com.itsaky.androidide.tooling.api.util.AndroidModulePropertyCopier;
import java.io.File;
import org.junit.Test;
import static org.junit.Assert.*;

public class LibrarySourcesTest {
    @Test public void agpLibrarySourceAttachmentSurvivesSerializableModelCopy() {
        DefaultLibrary original = new DefaultLibrary();
        original.setArtifact(new File("/cache/library.aar")); original.setSrcJar(new File("/cache/library-sources.jar"));
        DefaultLibrary copy = AndroidModulePropertyCopier.INSTANCE.copy(original);
        assertEquals(original.getArtifact(), copy.getArtifact()); assertEquals(original.getSrcJar(), copy.getSrcJar());
        original.setSrcJar(null); assertNull(AndroidModulePropertyCopier.INSTANCE.copy(original).getSrcJar());
    }
}
