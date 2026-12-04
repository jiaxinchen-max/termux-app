package com.termux.ui.ide;

import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import org.junit.*;
import org.junit.rules.TemporaryFolder;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=28,manifest=Config.NONE,qualifiers="mdpi")
public class IdeLayoutManifestTest {
    @Rule public TemporaryFolder temporary=new TemporaryFolder();
    private static final String NS=" xmlns:a='"+IdeLayoutDocument.ANDROID+"'";
    private File project,source,layout,manifest;
    @Before public void setUp()throws Exception{
        project=temporary.newFolder();source=new File(project,"app/src/main");layout=new File(source,"res/layout/main.xml");manifest=new File(source,"AndroidManifest.xml");assertTrue(layout.getParentFile().mkdirs());assertTrue(new File(source,"res/values").mkdir());
        write(layout,"<TextView"+NS+" a:text='Original'/>");write(new File(source,"res/values/styles.xml"),"<resources><style name='App' parent=''><item name='android:textColor'>#123456</item></style><style name='Activity' parent=''><item name='android:textColor'>#654321</item></style></resources>");
    }
    private void write(File file,String text)throws Exception{Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
    private String xml(String application){return "<manifest"+NS+" package='sample.app'>"+application+"</manifest>";}
    private IdeLayoutResources read()throws Exception{return IdeLayoutResources.read(project,layout);}
    private TextView render(IdeLayoutResources resources,String theme)throws Exception{return(TextView)new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,theme,p->{},(p,v)->{},(p,i)->{}).render(new IdeLayoutDocument(new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8)));}
    @Test public void applicationDefaultAndExplicitActivitiesRespectNamespaceAndInheritance()throws Exception{
        String text=xml("<application a:theme='@style/App'><activity a:name='.Main' a:theme='@style/Activity'/><activity a:name='Inherited'/><activity a:name='Null' a:theme='@null'/><activity-alias a:name='.Alias' a:targetActivity='.Main'/><service a:name='.Service' a:theme='@style/Activity'/></application>");write(manifest,text);IdeLayoutResources resources=read();
        assertEquals("app/src/main/AndroidManifest.xml",resources.manifest.source);assertEquals("@style/App",resources.manifest.applicationTheme);assertEquals(3,resources.manifest.activityThemes.size());assertEquals("@style/Activity",resources.manifest.activityThemes.get("sample.app.Main"));assertEquals("@style/App",resources.manifest.activityThemes.get("sample.app.Inherited"));assertEquals("@style/App",resources.manifest.activityThemes.get("sample.app.Null"));
        IdeLayoutDocument model=new IdeLayoutDocument("<TextView"+NS+" xmlns:tools='http://schemas.android.com/tools' tools:context='.Main' a:text='Original'/>");IdeLayoutDesigner.Pending pending=new IdeLayoutDesigner.Pending(null,model,resources);assertEquals("activity:sample.app.Main",pending.previewThemeSource);assertEquals("@style/Activity",pending.previewTheme);assertEquals(0xff654321,render(resources,pending.previewTheme).getCurrentTextColor());assertEquals(0xff654321,render(resources,resources.manifest.activityThemes.get("sample.app.Main")).getCurrentTextColor());assertFalse(model.changed());assertFalse(model.canUndo());assertEquals(text,new String(Files.readAllBytes(manifest.toPath()),StandardCharsets.UTF_8));
        TextView automatic=(TextView)new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,p->{},(p,v)->{},(p,i)->{}).render(model);assertEquals(0xff123456,automatic.getCurrentTextColor());assertNotEquals(0xff123456,render(resources,"").getCurrentTextColor());
    }
    @Test public void readsExactlySameSourceSetWithoutParentOrVariantMerge()throws Exception{
        write(manifest,xml("<application a:theme='@style/App'/>"));write(new File(project,"AndroidManifest.xml"),xml("<application a:theme='@style/Activity'/>"));
        File debug=new File(project,"app/src/debug"),debugLayout=new File(debug,"res/layout/main.xml");assertTrue(debugLayout.getParentFile().mkdirs());write(debugLayout,"<TextView/>");write(new File(debug,"AndroidManifest.xml"),xml("<application a:theme='@style/Debug'/ >").replace("/ >","/>"));
        assertEquals("@style/App",read().manifest.applicationTheme);assertEquals("@style/Debug",IdeLayoutResources.read(project,debugLayout).manifest.applicationTheme);
        assertTrue(manifest.delete());assertEquals("",read().manifest.source);assertEquals("",read().manifest.applicationTheme);
    }
    @Test public void missingEmptyAndMultipleApplicationsDoNotGuess()throws Exception{
        assertTrue(read().manifest.warnings.isEmpty());write(manifest,xml(""));assertEquals("",read().manifest.applicationTheme);write(manifest,xml("<application theme='@style/App'/>"));assertEquals("",read().manifest.applicationTheme);
        write(manifest,xml("<application a:theme='@style/App'/><application a:theme='@style/Activity'/>"));IdeLayoutManifest result=read().manifest;assertEquals("",result.applicationTheme);assertTrue(result.activityThemes.isEmpty());assertTrue(result.warnings.toString().contains("multiple applications"));
    }
    @Test public void malformedEntitiesEncodingAndOversizeAreRejectedWithoutFailingPreview()throws Exception{
        for(String invalid:new String[]{"<manifest>","<resources/>","<!DOCTYPE manifest [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><manifest>&x;</manifest>","<manifest><!--"+String.join("",Collections.nCopies(65536,"x"))+"--></manifest>"}){
            write(manifest,invalid);IdeLayoutResources resources=read();assertEquals("",resources.manifest.applicationTheme);assertFalse(resources.manifest.warnings.isEmpty());assertNotNull(render(resources,""));
        }
        Files.write(manifest.toPath(),new byte[]{(byte)0xc3,0x28});assertFalse(read().manifest.warnings.isEmpty());
    }
    @Test public void symlinksAndOutsideProjectsAreNotRead()throws Exception{
        File outside=temporary.newFile();write(outside,xml("<application a:theme='@style/App'/>"));Files.createSymbolicLink(manifest.toPath(),outside.toPath());assertTrue(read().manifest.warnings.toString().contains("symlink"));assertEquals("",read().manifest.applicationTheme);
        IdeLayoutManifest invalid=IdeLayoutManifest.read(temporary.newFolder(),layout);assertTrue(invalid.warnings.toString().contains("outside project"));assertTrue(invalid.activityThemes.isEmpty());
    }
    @Test public void duplicateEquivalentNamesAndInvalidNamesAreNotArbitrarilyBound()throws Exception{
        write(manifest,xml("<application a:theme='@style/App'><activity a:name='.Main' a:theme='@style/App'/><activity a:name='sample.app.Main' a:theme='@style/Activity'/><activity a:name='sample.app.Main'/><activity a:name='${activity}'/><activity a:name='Good'/></application>"));
        IdeLayoutManifest result=read().manifest;assertEquals(Collections.singletonMap("sample.app.Good","@style/App"),result.activityThemes);assertTrue(result.warnings.toString().contains("duplicate activity"));assertTrue(result.warnings.toString().contains("invalid activity name"));
    }
    @Test public void activityCountAndSnapshotsAreBoundedAndImmutable()throws Exception{
        StringBuilder activities=new StringBuilder();for(int i=0;i<65;i++)activities.append("<activity a:name='.A").append(i).append("'/>");write(manifest,xml("<application a:theme='@style/App'>"+activities+"</application>"));IdeLayoutResources old=read();assertEquals(64,old.manifest.activityThemes.size());assertTrue(old.manifest.warnings.toString().contains("activity limit"));
        write(manifest,xml("<application a:theme='@style/Activity'/>"));assertEquals("@style/App",old.manifest.applicationTheme);assertEquals("@style/Activity",read().manifest.applicationTheme);
        try{old.manifest.activityThemes.put("bad","bad");fail();}catch(UnsupportedOperationException expected){}try{old.manifest.warnings.clear();fail();}catch(UnsupportedOperationException expected){}
    }
    @Test public void unsupportedExplicitThemesStayExplicitRatherThanFallingBack()throws Exception{
        write(manifest,xml("<application a:theme='@style/App'><activity a:name='.External' a:theme='@android:style/Theme.Material'/><activity a:name='.Placeholder' a:theme='${activityTheme}'/></application>"));IdeLayoutResources resources=read();
        for(String name:Arrays.asList("sample.app.External","sample.app.Placeholder")){
            String ref=resources.manifest.activityThemes.get(name);IdeLayoutPreview preview=new IdeLayoutPreview(RuntimeEnvironment.getApplication(),resources,ref,p->{},(p,v)->{},(p,i)->{});TextView view=(TextView)preview.render(new IdeLayoutDocument("<TextView/>"));assertNotEquals(0xff123456,view.getCurrentTextColor());assertTrue(preview.warnings.toString().contains("unsupported preview theme"));
        }
    }
    @Test public void sourceManifestUsesImmutableUnsavedReceiptWhileCleanTabsFollowDisk()throws Exception{
        String disk=xml("<application a:theme='@style/App'/>"),draft=xml("<application a:theme='@style/Activity'><activity a:name='.Draft' a:theme='@style/App'/></application>");write(manifest,disk);String layoutXml=new String(Files.readAllBytes(layout.toPath()),StandardCharsets.UTF_8);IdeEditorSession session=new IdeEditorSession();session.documents.put(layout.getCanonicalPath(),new IdeEditorSession.Document(layoutXml,layoutXml));session.documents.put(manifest.getCanonicalPath(),new IdeEditorSession.Document(draft,disk));IdeDiagnosticsSnapshot receipt=new IdeDiagnosticsSnapshot(project,layout.getCanonicalFile(),session);session.documents.get(manifest.getCanonicalPath()).text="<invalid>";
        IdeLayoutResources actual=IdeLayoutResources.read(project,layout,null,null,receipt);assertEquals("@style/Activity",actual.manifest.applicationTheme);assertEquals("@style/App",actual.manifest.activityThemes.get("sample.app.Draft"));assertEquals(disk,new String(Files.readAllBytes(manifest.toPath()),StandardCharsets.UTF_8));
        session.documents.put(manifest.getCanonicalPath(),new IdeEditorSession.Document(disk,disk));receipt=new IdeDiagnosticsSnapshot(project,layout.getCanonicalFile(),session);write(manifest,draft);assertEquals("@style/Activity",IdeLayoutResources.read(project,layout,null,null,receipt).manifest.applicationTheme);
        session.documents.put(manifest.getCanonicalPath(),new IdeEditorSession.Document("\ud800",draft));receipt=new IdeDiagnosticsSnapshot(project,layout.getCanonicalFile(),session);assertFalse(IdeLayoutResources.read(project,layout,null,null,receipt).manifest.warnings.isEmpty());
    }

    @Test public void associatesUniqueSourceAndHonorsEditorDraftOrExplicitContext() throws Exception {
        write(manifest, xml("<application a:theme='@style/App'><activity a:name='.Main' a:theme='@style/Activity'/>"
            + "<activity a:name='.Other'/></application>"));
        File java = new File(source, "java/sample/app/Main.java");
        File kotlin = new File(source, "kotlin/sample/app/Other.kt");
        assertTrue(java.getParentFile().mkdirs());
        assertTrue(kotlin.getParentFile().mkdirs());
        String main = "package sample.app; class Main { void init() { this . setContentView(R.layout.main); } }";
        String other = "package sample.app\nclass Other { fun init() { /* /* nested */ setContentView(R.layout.main) */ } }";
        write(java, main);
        write(kotlin, other);
        IdeEditorSession editor = new IdeEditorSession();
        String text = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);
        editor.documents.put(layout.getPath(), new IdeEditorSession.Document(text, text));
        IdeLayoutResources themes = read();
        IdeDiagnosticsSnapshot receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        IdeLayoutActivity owner = IdeLayoutActivity.resolve(receipt, themes, null, "");
        assertEquals("sample.app.Main", owner.name);
        assertEquals(new HashSet<>(Arrays.asList(java.getCanonicalFile(), kotlin.getCanonicalFile())), new HashSet<>(owner.inputs));
        assertEquals("sample.app.Other", IdeLayoutActivity.resolve(receipt, themes, null, ".Other").name);
        assertEquals("", IdeLayoutActivity.resolve(receipt, themes, null, ".Unknown").name);

        String usesLayout = "package sample.app\nclass Other { fun init() { setContentView(sample.app.R.layout.main) } }";
        editor.documents.put(kotlin.getPath(), new IdeEditorSession.Document(usesLayout, other));
        receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        assertEquals("", IdeLayoutActivity.resolve(receipt, themes, null, "").name);
        editor.documents.put(java.getPath(), new IdeEditorSession.Document(main.replace("R.layout.main", "R.layout.other"), main));
        receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        assertEquals("sample.app.Other", IdeLayoutActivity.resolve(receipt, themes, null, "").name);
        assertEquals(main, new String(Files.readAllBytes(java.toPath()), StandardCharsets.UTF_8));

        String unrelated = "package sample.app; import android.R; class Main { void init() { "
            + "setContentView(R.layout.main); dialog. setContentView(sample.app.R.layout.main); "
            + "String sample = \"setContentView(sample.app.R.layout.main)\"; } }";
        assertNull(IdeLayoutActivityCode.matchedThemes(unrelated, false, "Main", "sample.app", "sample.app",
            Collections.singleton("@sample.app:layout/main")));
    }

    @Test public void associatesViewBindingThroughIncludesAndUsesStaticThemeBeforeInflation() throws Exception {
        write(manifest, xml("<application a:theme='@style/App'><activity a:name='.Main' a:theme='@style/Activity'/>"
            + "<activity a:name='.Other'/></application>"));
        write(new File(source, "res/values/runtime.xml"), "<resources><style name='Preview.Light' parent='Activity'/></resources>");
        File layouts = layout.getParentFile();
        write(new File(layouts, "activity_editor.xml"), "<LinearLayout><include layout='@sample.app:layout/panel'/></LinearLayout>");
        write(new File(layouts, "panel.xml"), "<merge><include layout='@layout/main'/></merge>");
        File code = new File(source, "kotlin/sample/app/Main.kt");
        assertTrue(code.getParentFile().mkdirs());
        String main = "package sample.app\nimport sample.app.databinding.ActivityEditorBinding as Screen\n"
            + "class Main { fun onCreate() { setTheme(R.style.Preview_Light)\n"
            + "val binding: Screen = Screen.inflate(layoutInflater)\nsetContentView(binding.root) } }";
        write(code, main);
        String text = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);
        IdeEditorSession editor = new IdeEditorSession();
        editor.documents.put(layout.getPath(), new IdeEditorSession.Document(text, text));
        IdeDiagnosticsSnapshot receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        IdeLayoutResources resources = read();
        IdeLayoutActivity owner = IdeLayoutActivity.resolve(receipt, resources, null, "");
        assertEquals("sample.app.Main", owner.name);
        assertEquals("@style/Preview.Light", owner.runtimeTheme);
        assertEquals("sample.app.Other", IdeLayoutActivity.resolve(receipt, resources, null, ".Other").name);

        write(code, main.replace("setTheme(R.style.Preview_Light)", "if (night) setTheme(R.style.Preview_Light)"));
        owner = IdeLayoutActivity.resolve(receipt, resources, null, "");
        assertEquals("sample.app.Main", owner.name);
        assertEquals("", owner.runtimeTheme);
        assertEquals(Collections.singletonList("@style/Preview.Light"), owner.runtimeChoices);
        write(code, main.replace("setTheme(R.style.Preview_Light)\n", "")
            .replace("setContentView(binding.root)", "setTheme(R.style.Preview_Light); setContentView(binding.root)"));
        assertEquals("", IdeLayoutActivity.resolve(receipt, resources, null, "").runtimeTheme);
        write(code, main.replace("sample.app.databinding", "unrelated.lib.databinding"));
        assertEquals("", IdeLayoutActivity.resolve(receipt, resources, null, "").name);
    }

    @Test public void exposesRuntimeBranchesWithoutSelectingAnUnknownCondition() {
        String preamble = "package sample.app; class Main { void onCreate() { ";
        String attach = " setContentView(R.layout.main); } }";
        Set<String> layouts = Collections.singleton("@sample.app:layout/main");
        for (String statement : Arrays.asList(
            "if (night) { setTheme(R.style.Night); } else { setTheme(R.style.Day); }",
            "setTheme(getSetting() ? R.style.Night : R.style.Day);",
            "setTheme(if (getSetting()) R.style.Night else R.style.Day)")) {
            IdeLayoutActivityCode.Themes themes = IdeLayoutActivityCode.matchedThemes(preamble + statement + attach,
                false, "Main", "sample.app", "sample.app", layouts);
            assertNotNull(themes);
            assertEquals("", themes.automatic);
            assertEquals(new LinkedHashSet<>(Arrays.asList("Night", "Day")), themes.choices);
        }
        IdeLayoutActivityCode.Themes late = IdeLayoutActivityCode.matchedThemes(
            preamble + "setContentView(R.layout.main); setTheme(R.style.Late); } }",
            false, "Main", "sample.app", "sample.app", layouts);
        assertTrue(late.choices.isEmpty());
    }

    @Test public void followsOnlySelectedPackageIncludesAndHandlesCycles() throws Exception {
        IdeLayoutManifest themes = IdeLayoutManifest.parse("fixture", xml("<application><activity a:name='.Main'/></application>"));
        Map<String,String> layouts = new LinkedHashMap<>();
        layouts.put("@layout/activity_editor", "<LinearLayout xmlns:tools='http://schemas.android.com/tools' "
            + "tools:context='.Main'><include layout='@deps.ui:layout/panel'/></LinearLayout>");
        layouts.put("@deps.ui:layout/panel", "<merge><include layout='@sample.app:layout/main'/>"
            + "<include layout='@sample.app:layout/activity_editor'/></merge>");
        layouts.put("@other.ui:layout/panel", "<merge><include layout='@layout/main'/></merge>");
        IdeLayoutResources resources = new IdeLayoutResources(Collections.emptyMap(), layouts, "@layout/main").withManifest(themes);
        IdeLayoutOwnership links = new IdeLayoutOwnership(resources, "sample.app");
        assertEquals(new LinkedHashSet<>(Arrays.asList("@sample.app:layout/main", "@deps.ui:layout/panel",
            "@sample.app:layout/activity_editor")), links.layouts);
        assertEquals(Collections.singleton("sample.app.Main"), links.hintedActivities);
        assertEquals("", IdeLayoutActivityCode.matchedThemes(
            "package sample.app; import sample.app.databinding.ActivityEditorBinding; class Main {"
            + "void create() { setContentView(ActivityEditorBinding.inflate(getLayoutInflater()).getRoot()); } }",
            false, "Main", "sample.app", "sample.app", links.layouts).automatic);
    }

    @Test public void selectedAliasesAssociateActivitiesThroughIncludesAndIgnoreShadowedLayouts() throws Exception {
        write(manifest, xml("<application a:theme='@style/App'><activity a:name='.Main'/><activity a:name='.Other'/></application>"));
        write(new File(layout.getParentFile(), "host.xml"), "<LinearLayout><include layout='@layout/content_alias'/></LinearLayout>");
        write(new File(layout.getParentFile(), "other.xml"), "<View/>");
        File code = new File(source, "java/sample/app/Main.java");
        assertTrue(code.getParentFile().mkdirs());
        write(code, "package sample.app; class Main { void onCreate() { setTheme(R.style.Activity); setContentView(R.layout.screen_alias); } }");
        String text = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);
        IdeEditorSession editor = new IdeEditorSession();
        editor.documents.put(layout.getPath(), new IdeEditorSession.Document(text, text));
        IdeDiagnosticsSnapshot receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        IdeLayoutResources resources = read();

        assertEquals("", IdeLayoutActivity.resolve(receipt, resources, null, "").name);
        Map<String,String> selected = new HashMap<>();
        selected.put("@layout/screen_alias", "@layout/host");
        selected.put("@layout/content_alias", "@layout/main");
        IdeLayoutOwnership.ReferenceLookup lookup = reference -> selected.getOrDefault(reference, reference);
        IdeLayoutActivity day = IdeLayoutActivity.resolve(receipt, resources, null, "", lookup);
        assertEquals("sample.app.Main", day.name);
        assertEquals("@style/Activity", day.runtimeTheme);

        selected.put("@layout/host", "@layout/other");
        selected.put("@layout/screen_alias", "@layout/other");
        assertEquals("", IdeLayoutActivity.resolve(receipt, resources, null, "", lookup).name);
        assertEquals("sample.app.Other", IdeLayoutActivity.resolve(receipt, resources, null, ".Other", lookup).name);
    }

    @Test public void directViewBindingStillMatchesWithDynamicIncludesElsewhere() throws Exception {
        write(manifest, xml("<application a:theme='@style/App'><activity a:name='.Main'/></application>"));
        write(new File(layout.getParentFile(), "other.xml"), "<LinearLayout><include layout='?attr/content'/></LinearLayout>");
        File code = new File(source, "java/sample/app/Main.java");
        assertTrue(code.getParentFile().mkdirs());
        write(code, "package sample.app; import sample.app.databinding.MainBinding; class Main { void onCreate() {"
            + " setTheme(R.style.Activity); setContentView(MainBinding.inflate(getLayoutInflater()).getRoot()); } }");
        String text = new String(Files.readAllBytes(layout.toPath()), StandardCharsets.UTF_8);
        IdeEditorSession editor = new IdeEditorSession();
        editor.documents.put(layout.getPath(), new IdeEditorSession.Document(text, text));
        IdeDiagnosticsSnapshot receipt = new IdeDiagnosticsSnapshot(project, layout, editor);
        IdeLayoutActivity owner = IdeLayoutActivity.resolve(receipt, read(), null, "",
            reference -> reference, (root, target, theme) -> false);
        assertEquals("sample.app.Main", owner.name);
        assertEquals("@style/Activity", owner.runtimeTheme);
    }
}
