package com.termux.ui.ide;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ui.R;
import com.termux.ui.activity.IdeActivity;
import com.termux.ui.platform.IdePreference;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static androidx.test.espresso.Espresso.onView;
import static androidx.test.espresso.action.ViewActions.click;
import static androidx.test.espresso.matcher.RootMatchers.isDialog;
import static androidx.test.espresso.matcher.ViewMatchers.*;
import static com.termux.ui.ide.IdeManifestSourcesUiTest.*;
import static com.termux.ui.ide.IdeOriginalModelUiTest.*;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeGeneratedInputsUiTest {
    @Test(timeout=1200000) public void customGeneratedResourcesAndFinalManifestFollowTheBuiltVariant() throws Exception {
        Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
        IdeWorkspace workspace = new IdeWorkspace(new File(app.getFilesDir(), "home/projects"));
        File project;
        try (InputStream wrapper = app.getAssets().open("ide/gradle/wrapper/gradle-wrapper.jar");
             InputStream license = app.getAssets().open("ide/GRADLE-LICENSE.txt")) {
            project = IdeTemplate.create(workspace, "ui-generated-inputs-" + UUID.randomUUID(),
                "test.generated.input", wrapper, license);
        }
        IdeJobStore jobs = new IdeJobStore(app);
        Properties before = jobs.read();
        assertFalse(IdeJobStore.active(before));
        SharedPreferences prefs = app.getSharedPreferences(IdeEditorSettings.PREFERENCES, 0);
        SharedPreferences recent = app.getSharedPreferences("termux_ide_recent_projects", 0);
        Map<String,?> initial = prefs.getAll(), initialRecent = recent.getAll();
        boolean enabled = IdePreference.isEnabled(app);
        List<String> ownedJobs = new ArrayList<>();
        boolean passed = false;
        try {
            IdePreference.setEnabled(app, true);
            IdeEditorSettings settings = IdeEditorSettings.load(app);
            settings.treeSitter = false;
            settings.automaticXmlCompletion = false;
            settings.save(app);
            for (String relative : new String[]{"settings.gradle","build.gradle","app/build.gradle","library/build.gradle",
                "app/src/main/AndroidManifest.xml","app/src/main/res/values/styles.xml","app/src/main/res/layout/main.xml",
                "app/src/main/res/navigation/screen.xml"}) {
                try (InputStream asset = InstrumentationRegistry.getInstrumentation().getContext()
                         .getAssets().open("generated-inputs-project/" + relative)) {
                    workspace.write(new File(project,relative), new String(asset.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
            File gradleOptions = new File(project,"gradle.properties");
            workspace.write(gradleOptions,read(gradleOptions).replace("-Xmx1024m","-Xmx1024m -XX:TieredStopAtLevel=1"));
            File layout = new File(project,"app/src/main/res/layout/main.xml").getCanonicalFile();
            String xml = read(layout);
            IdeEditorSession session = new IdeEditorSession();
            session.documents.put(layout.getPath(), new IdeEditorSession.Document(xml, xml));
            IdeDiagnosticsSnapshot receipt = new IdeDiagnosticsSnapshot(project, layout, session);

            long start = SystemClock.elapsedRealtime();
            IdeBuildService.start(app, "sync", project.getName());
            Properties synced = waitJob(jobs,before.getProperty("id"));
            ownedJobs.add(synced.getProperty("id"));
            JSONObject proof = new JSONObject().put("sync_ms",SystemClock.elapsedRealtime()-start);
            IdeToolchain tools = new IdeToolchain(app);
            IdeProjectModelStore models = new IdeProjectModelStore(app.getFilesDir());
            JSONObject model = models.readForLanguage(project, tools.identity());
            JSONObject profile = module(model,":app").getJSONObject("gradleResourceInputs");
            assertEquals(profile.toString(),"ok",profile.getString("status"));
            assertEquals("freeDebug",profile.getString("variant"));
            assertTrue(profile.getJSONArray("layers").toString().contains("generateDesignerResources"));
            JSONObject source = profile.getJSONObject("manifestSources");
            assertEquals(source.toString(),"ok",source.getString("status"));
            File finalManifest = new File(profile.getJSONObject("manifestInput").getString("path"));
            assertNotEquals(source.getString("referencePath"), finalManifest.getPath());
            assertFalse(finalManifest.exists());
            assertFalse(new File(project,"app/build/generated/res/generateDesignerResources/values/designer_generated.xml").exists());
            IdeManifestSources inputs = IdeManifestSources.fromModel(project,layout,model,new File(tools.home,".gradle/caches"));
            assertEquals(finalManifest.getCanonicalFile(),inputs.transformedOutput());
            assertTrue(IdeMergedManifest.detect(app, receipt).inputFiles.contains(finalManifest.getCanonicalFile()));
            JSONArray navigation = source.getJSONArray("navigation");
            assertTrue(navigation.toString(), navigation.length() >= 2);
            try { inputs.snapshot(receipt); fail("Navigation input has not been generated"); }
            catch (java.io.IOException missing) {
                assertTrue(missing.toString(), missing.getMessage().contains("generate its Manifest navigation inputs"));
                assertTrue(inputs.inputFiles().contains(new File(navigation.getString(0)).getCanonicalFile()));
            }
            IdeGradleTargets targets = new IdeGradleTargets(model);
            start = SystemClock.elapsedRealtime();
            IdeBuildService.start(app,"build",project.getName(),":app:assembleFreeDebug",targets.selections().toString(),model.getLong("syncedAt"));
            Properties built = waitJob(jobs,synced.getProperty("id"));
            ownedJobs.add(built.getProperty("id"));
            proof.put("build_ms",SystemClock.elapsedRealtime()-start);
            assertTrue(new File(built.getProperty("apk.0")).isFile());
            IdeLayoutManifest observed = IdeMergedManifest.detect(app, receipt);
            assertEquals(observed.warnings.toString(),"@style/FinalTheme",observed.applicationTheme);
            JSONObject graph = inputs.snapshot(receipt);
            assertTrue(graph.getJSONObject("modules").getJSONObject(":app").getJSONArray("navigation").toString().contains("example.invalid"));
            assertTrue(module(model,":library").getJSONObject("gradleResourceInputs").getJSONObject("manifestSources")
                .getJSONObject("main").getBoolean("generated"));
            String rebuilt = new IdeNativeLanguageClient().mergeManifests(app,receipt,graph).getString("xml");
            String original = read(new File(source.getString("referencePath")));
            assertTrue(original.contains("example.invalid"));
            assertEquals(semantic(IdeLayoutDocument.parse(original).getDocumentElement()),
                semantic(IdeLayoutDocument.parse(rebuilt).getDocumentElement()));
            String transformed = read(finalManifest);
            assertTrue(transformed.contains("@style/FinalTheme"));

            try (ActivityScenario<IdeActivity> scenario = ActivityScenario.launch(new Intent(app, IdeActivity.class))) {
                openProject(scenario,project);
                openPath(scenario,layout,xml);
                menu(scenario,app,R.string.ide_layout_designer);
                onView(withId(R.id.ide_designer_drawings)).inRoot(isDialog()).perform(click());
                awaitPreview(0xff117755);
                onView(withText(R.string.ide_designer_system_preview)).inRoot(isDialog()).perform(click());
                awaitSystemPreview(0xff117755);
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());

                File backup = new File(finalManifest.getParentFile(),"manifest-fixture-backup.xml");
                Files.move(finalManifest.toPath(), backup.toPath());
                try {
                    await(scenario,a->{
                        for (View window : android.view.inspector.WindowInspector.getGlobalWindowViews()) {
                            TextView status = window.findViewById(R.id.ide_designer_status);
                            if (status != null && status.getText().toString().contains("generate its final Manifest")) return true;
                        }
                        return false;
                    });
                } finally {
                    Files.move(backup.toPath(), finalManifest.toPath());
                }
                awaitPreview(0xff117755);
                onView(withId(android.R.id.button2)).inRoot(isDialog()).perform(click());
            }
            assertEquals(built,jobs.read());
            assertEquals(xml,read(layout));
            cache(app,"ide-generated-inputs-metrics.json",proof.put("status","passed")
                .put("variant","freeDebug").put("library_variant","debug")
                .put("custom_resources_and_library_res_value",true).put("generated_library_manifest",true)
                .put("navigation_matches_actual_agp_manifest",true).put("transformed_manifest_artifact",true)
                .put("editable_and_system_theme",true).put("reloads_recreated_manifest_output",true).toString(2));
            passed = true;
        } finally {
            try {
                if (!IdeJobStore.active(jobs.read())) {
                    jobs.write(before);
                    if (passed || ownedJobs.isEmpty()) {
                        for (String id : ownedJobs) delete(jobs.directory(id));
                        deleteModel(app, project);
                        workspace.deleteProject(project);
                    }
                }
            } finally {
                restore(prefs,initial);
                restore(recent,initialRecent);
                IdePreference.setEnabled(app,enabled);
            }
        }
    }

    private static void awaitSystemPreview(int color) {
        long until = SystemClock.uptimeMillis() + 30000;
        while (SystemClock.uptimeMillis() < until) {
            boolean[] ready = {false};
            onView(withTagValue(equalTo((Object)"ide-system-layout-preview"))).inRoot(isDialog())
                .check((view,error)->{if(error!=null)throw error; ready[0]=hasLabel(view,color);});
            if (ready[0]) return;
            SystemClock.sleep(100);
        }
        fail("Generated system preview did not settle");
    }

    private static boolean hasLabel(View view, int color) {
        if (view instanceof TextView) {
            TextView text = (TextView)view;
            return "Manifest source".contentEquals(text.getText()) && text.getCurrentTextColor() == color;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) if(hasLabel(group.getChildAt(i),color)) return true;
        }
        return false;
    }
}
