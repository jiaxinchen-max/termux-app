package com.termux.ide;

import com.android.builder.model.v2.ide.*;
import com.android.builder.model.v2.models.*;
import com.itsaky.androidide.builder.model.DefaultSourceProvider;
import com.itsaky.androidide.tooling.impl.internal.AndroidProjectImpl;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.stream.Collectors;
import org.gradle.tooling.model.GradleProject;
import org.junit.Test;
import static org.junit.Assert.*;

public class SelectedSourceSetsTest {
    @SuppressWarnings("unchecked") private static <T> T model(Class<T> type, Map<String,Object> fields) {
        return (T) Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, (proxy, method, args) -> {
            if (fields.containsKey(method.getName())) return fields.get(method.getName());
            throw new UnsupportedOperationException(type.getSimpleName() + "." + method.getName());
        });
    }
    private static SourceProvider provider(String name) {
        DefaultSourceProvider source = new DefaultSourceProvider(); source.setName(name);
        source.setJavaDirectories(List.of(new File("/actual-model/" + name + "/java")));
        source.setKotlinDirectories(List.of(new File("/actual-model/" + name + "/kotlin")));
        source.setResDirectories(List.of(new File("/actual-model/" + name + "/resources")));
        return source;
    }
    private static SourceSetContainer container(String name) {
        return model(SourceSetContainer.class, Map.of("getSourceProvider", provider(name)));
    }
    private static BasicVariant variant(String name, String buildType, List<String> flavors, boolean combined, boolean dedicated) {
        Map<String,Object> artifact = new HashMap<>();
        artifact.put("getVariantSourceProvider", dedicated ? provider(name) : null);
        artifact.put("getMultiFlavorSourceProvider", combined ? provider("combined-flavors") : null);
        return model(BasicVariant.class, Map.of("getName", name, "getBuildType", buildType,
            "getProductFlavors", flavors, "getMainArtifact", model(BasicArtifact.class, artifact)));
    }
    private static AndroidProjectImpl project(String selected) {
        return project(selected, Collections.emptyList(), true);
    }
    private static AndroidProjectImpl project(String selected, List<File> generatedRoots, boolean dedicated) {
        BasicAndroidProject basic = model(BasicAndroidProject.class, Map.of(
            "getMainSourceSet", container("main"),
            "getBuildTypeSourceSets", List.of(container("debug"), container("release")),
            "getProductFlavorSourceSets", List.of(container("paid"), container("free"), container("api24")),
            "getVariants", List.of(variant("freeApi24Debug", "debug", List.of("free", "api24"), true, dedicated),
                variant("paidRelease", "release", List.of("paid"), false, dedicated))));
        AndroidArtifact generated = model(AndroidArtifact.class, Map.of("getGeneratedResourceFolders", generatedRoots));
        Variant runtime = model(Variant.class, Map.of("getName", selected, "getMainArtifact", generated));
        return new AndroidProjectImpl(model(GradleProject.class, Map.of()), selected, basic,
            model(AndroidProject.class, Map.of("getVariants", List.of(runtime))), model(VariantDependencies.class, Map.of()),
            model(Versions.class, Map.of()), model(AndroidDsl.class, Map.of()));
    }
    @Test public void exportsOnlySelectedMainArtifactProvidersInOverlayOrder() throws Exception {
        List<DefaultSourceProvider> providers = project("freeApi24Debug").getSelectedSourceSets().get();
        assertEquals(List.of("main", "api24", "free", "combined-flavors", "debug", "freeApi24Debug"),
            providers.stream().map(DefaultSourceProvider::getName).collect(Collectors.toList()));
        assertEquals(new File("/actual-model/freeApi24Debug/resources"), providers.get(5).getResDirectories().iterator().next());
        assertEquals(new File("/actual-model/free/kotlin"), providers.get(2).getKotlinDirectories().iterator().next());
    }
    @Test public void switchingVariantExcludesOtherBuildTypeAndFlavors() throws Exception {
        assertEquals(List.of("main", "paid", "release", "paidRelease"), project("paidRelease").getSelectedSourceSets().get()
            .stream().map(DefaultSourceProvider::getName).collect(Collectors.toList()));
    }
    @Test public void absentConfiguredVariantFailsInsteadOfReturningMainOnly() throws Exception {
        try { project("missing").getSelectedSourceSets().get(); fail("Missing variant accepted"); }
        catch (ExecutionException expected) { assertTrue(expected.getCause() instanceof NoSuchElementException); }
    }
    @Test public void generatedFoldersAreOneGroupBeforeDedicatedVariant() throws Exception {
        List<File> roots=List.of(new File("/project/generated/one"),new File("/project/generated/two"));
        List<DefaultSourceProvider> providers=project("freeApi24Debug",roots,true).getSelectedSourceSets().get();
        assertEquals(List.of("main","api24","free","combined-flavors","debug","__ide_generated_resources","freeApi24Debug"),
            providers.stream().map(DefaultSourceProvider::getName).collect(Collectors.toList()));
        DefaultSourceProvider generated=providers.get(5);assertTrue(generated.getIdeGeneratedResources());
        assertEquals(roots,new ArrayList<>(generated.getResDirectories()));assertTrue(generated.getJavaDirectories().isEmpty());assertTrue(generated.getKotlinDirectories().isEmpty());
        for(DefaultSourceProvider p:providers)if(p!=generated)assertFalse(p.getIdeGeneratedResources());
    }
    @Test public void missingDedicatedProviderPlacesGeneratedAfterBuildType() throws Exception {
        File root=new File("/project/generated/missing-is-still-in-model");
        List<DefaultSourceProvider> providers=project("freeApi24Debug",List.of(root),false).getSelectedSourceSets().get();
        assertEquals(List.of("main","api24","free","combined-flavors","debug","__ide_generated_resources"),
            providers.stream().map(DefaultSourceProvider::getName).collect(Collectors.toList()));
        assertEquals(List.of(root),new ArrayList<>(providers.get(5).getResDirectories()));
    }
    @Test public void repeatedGeneratedRootDoesNotBecomeTwoConflictingCopies() throws Exception {
        File root=new File("/project/generated/value");
        List<DefaultSourceProvider> providers=project("paidRelease",List.of(root,root),true).getSelectedSourceSets().get();
        assertEquals(List.of(root),new ArrayList<>(providers.get(providers.size()-2).getResDirectories()));
    }
    @Test public void emptyGeneratedRootsPreserveOriginalNamedSourceSets() throws Exception {
        List<DefaultSourceProvider> providers=project("paidRelease",Collections.emptyList(),true).getSelectedSourceSets().get();
        assertEquals(List.of("main","paid","release","paidRelease"),providers.stream().map(DefaultSourceProvider::getName).collect(Collectors.toList()));
        assertTrue(providers.stream().noneMatch(DefaultSourceProvider::getIdeGeneratedResources));
    }

}
