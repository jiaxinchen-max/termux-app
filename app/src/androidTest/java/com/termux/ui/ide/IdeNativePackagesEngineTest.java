package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.widget.TextView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeNativePackagesEngineTest {
 private static Map<String,String> values(String xml){return Collections.singletonMap("values/data.xml","<resources>"+xml+"</resources>");}
 private static final String SOURCE="<string name='value'>SOURCE</string><string name='alias'>@string/value</string><string-array name='mixed'><item>@string/alias</item><item>@z.external:string/value</item></string-array><style name='Widget' parent='@z.external:style/Base'><item name='android:text'>@string/alias</item></style><style name='Theme' parent='@android:style/Theme.Material.Light.NoActionBar'><item name='android:textViewStyle'>@style/Widget</item></style><public type='string' name='alias'/><public type='array' name='mixed'/><public type='style' name='Widget'/><public type='style' name='Theme'/>";
 private static final String EXTERNAL="<string name='value'>EXTERNAL</string><color name='accent'>#ffcc00dd</color><style name='Base' parent='@android:style/Widget.Material.TextView'><item name='android:textColor'>@color/accent</item><item name='android:textSize'>19sp</item></style><public type='string' name='value'/><public type='color' name='accent'/><public type='style' name='Base'/>";

 @Test(timeout=120000) public void editableIncludesFollowPlatformLayoutAliasesAndKeepTheOwningPackage() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, DownloadControl.CONTINUE, (done,total) -> {});
  LayoutArchivePlugin.FilePackageResources engine = (LayoutArchivePlugin.FilePackageResources) plugin.layouts();
  IdeToolchain tools = new IdeToolchain(app);
  File platform = new File(tools.sdk, "platforms/android-34/android.jar");
  String owner = "test.cards.lib", namespace = "test.cards.app";
  String attrs = " xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content'";
  String xml = "<LinearLayout" + attrs + "><include layout='@layout/adaptive_card' android:layout_width='40dp' "
      + "android:layout_height='26dp' android:theme='@style/CardOverlay'/></LinearLayout>";
  String day = "<TextView" + attrs + " android:text='DAY' android:background='@drawable/badge' android:textColor='?android:attr/colorAccent'/>";
  String night = day.replace("'DAY'", "'NIGHT'");
  Map<String,String> dependencyValues = values("<item type='layout' name='night_alias'>@layout/night_card</item>"
      + "<public type='layout' name='night_alias'/>");
  ResourcePlugin.PackageValues dependency = new ResourcePlugin.PackageValues(owner, owner, true, dependencyValues,
      new JSONObject(dependencyValues).put("layout/night_card.xml", night).put("drawable/badge.xml", badge(0xff16805a)));
  List<ResourcePlugin.PackageValues> packages = Collections.singletonList(dependency);
  JSONObject files = new JSONObject(values("<style name='CardOverlay' parent=''>"
      + "<item name='android:colorAccent'>#ffbc194c</item></style>"))
      .put("values-night/aliases.xml", "<resources><item type='layout' name='adaptive_card'>@" + owner + ":layout/night_alias</item></resources>")
      .put("layout/" + LayoutArchivePlugin.ROOT + ".xml", xml)
      .put("layout/adaptive_card.xml", day).put("drawable/badge.xml", badge(0xff164fa0));
  File task = new File(app.getCacheDir(), "native-layout-alias-" + UUID.randomUUID());
  assertTrue(task.mkdir());
  try {
   File apk = engine.compilePackageSnapshot(task, files, namespace, packages, tools.aapt2, platform, tools.environment(app));
   for (IdeLayoutConfigurations.Appearance appearance : Arrays.asList(IdeLayoutConfigurations.Appearance.LIGHT, IdeLayoutConfigurations.Appearance.DARK)) {
    boolean dark = appearance == IdeLayoutConfigurations.Appearance.DARK;
    String text = dark ? "NIGHT" : "DAY";
    Configuration profile = IdeLayoutConfigurations.profile(app, appearance, IdeLayoutConfigurations.Direction.LTR);
    try (LayoutArchivePlugin.Images images = engine.openImages(app, apk, "", profile)) {
     assertTrue(images instanceof LayoutArchivePlugin.LayoutReferences);
     LayoutArchivePlugin.LayoutReferences references = (LayoutArchivePlugin.LayoutReferences) images;
     assertEquals(dark ? "@" + owner + ":layout/night_card" : "@layout/adaptive_card",
         references.layoutReference("@layout/adaptive_card"));
     ResourcePlugin compiler = IdeResourceArchives.withPackages(IdeResourceArchives.selector(app, plugin), packages);
     IdeLayoutResources selected = IdeLayoutResources.merged(
         new IdeLayoutResources(Collections.emptyMap(), Collections.emptyMap(), "@layout/main"),
         files, compiler, profile, namespace).withPackageLayouts(packages, compiler, profile);
     AtomicReference<Throwable> failure = new AtomicReference<>();
     InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      android.widget.FrameLayout editable = new android.widget.FrameLayout(app);
      android.widget.FrameLayout system = new android.widget.FrameLayout(app);
      try {
       IdeLayoutDocument document = new IdeLayoutDocument(xml);
       IdeLayoutPreview preview = new IdeLayoutPreview(app, selected, "", plugin, images, p -> {}, (p,v) -> {}, (p,i) -> {});
       editable.addView(preview.render(document));
       system.addView(engine.inflate(app, apk, "", profile));
       TextView actual = label(editable, text), expected = label(system, text);
       assertNotNull(preview.warnings.toString(), actual);
       assertNotNull(expected);
       assertEquals(dark ? 0xff16805a : 0xff164fa0, background(actual));
       assertEquals(background(expected), background(actual));
       assertEquals(0xffbc194c, actual.getCurrentTextColor());
       assertEquals(expected.getCurrentTextColor(), actual.getCurrentTextColor());
       assertEquals(expected.getLayoutParams().width, actual.getLayoutParams().width);
       assertEquals(expected.getLayoutParams().height, actual.getLayoutParams().height);
       assertEquals(xml, document.xml());
      } catch (Throwable error) {
       failure.set(error);
      } finally {
       IdeLayoutPreview.clear(editable, plugin);
       IdeLayoutPreview.clear(system, plugin);
      }
     });
     if (failure.get() != null) throw new AssertionError(failure.get());
    }
   }
  } finally { IdeStyleBagDeviceTest.delete(task); }
  File cyclic = new File(app.getCacheDir(), "native-layout-alias-cycle-" + UUID.randomUUID());
  assertTrue(cyclic.mkdir());
  try {
   JSONObject invalid = new JSONObject(files.toString())
       .put("layout/" + LayoutArchivePlugin.ROOT + ".xml", xml.replace("@layout/adaptive_card", "@layout/one"))
       .put("values/cycle.xml", "<resources><item type='layout' name='one'>@layout/two</item><item type='layout' name='two'>@layout/one</item></resources>");
   engine.compilePackageSnapshot(cyclic, invalid, namespace, packages, tools.aapt2, platform, tools.environment(app));
   fail("Cyclic layout aliases reached native inflation");
  } catch (IOException expected) {
   assertTrue(expected.getMessage(), expected.getMessage().contains("include cycle"));
  } finally { IdeStyleBagDeviceTest.delete(cyclic); }
 }

 @Test(timeout=120000) public void themedIncludesFollowAndroidScopesAndRejectInvalidTargets() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, DownloadControl.CONTINUE, (done,total) -> {});
  LayoutArchivePlugin.FilePackageResources engine = (LayoutArchivePlugin.FilePackageResources) plugin.layouts();
  IdeToolchain tools = new IdeToolchain(app);
  File platform = new File(tools.sdk, "platforms/android-34/android.jar");
  String attrs = " xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content'";
  String xml = "<LinearLayout" + attrs + " android:orientation='vertical'>"
      + "<include layout='?attr/slot' android:theme='?attr/includeTheme' android:layout_width='40dp' android:layout_height='26dp'/>"
      + "<LinearLayout" + attrs + " android:theme='@style/Container'><include layout='?slot'/></LinearLayout></LinearLayout>";
  String label = "<TextView" + attrs + " android:textColor='?android:attr/colorAccent' android:text='%s'%s/>";
  String root = "layout/" + LayoutArchivePlugin.ROOT + ".xml";
  String namespace = "test.dynamic.app";
  String owner = "test.dynamic.lib";
  String theme = "@style/PreviewTheme";
  String overlay = "<style name='IncludeOverlay' parent=''><item name='android:colorAccent'>#ffbc194c</item>"
      + "<item name='slot'>?attr/selectedSlot</item>"
      + "<item name='selectedSlot'>%s</item><item name='nestedSlot'>@" + owner + ":layout/night_label</item></style>";
  Map<String,String> dependencyValues = values("<public type='layout' name='night_label'/>");
  ResourcePlugin.PackageValues dependency = new ResourcePlugin.PackageValues(owner, owner, true, dependencyValues,
      new JSONObject(dependencyValues).put("layout/night_label.xml", String.format(label, "NIGHT", "")));
  List<ResourcePlugin.PackageValues> packages = Collections.singletonList(dependency);
  JSONObject files = new JSONObject(values("<attr name='slot' format='reference'/><attr name='selectedSlot' format='reference'/>"
      + "<attr name='includeTheme' format='reference'/><attr name='nestedSlot' format='reference'/>"
      + "<style name='PreviewTheme' parent='@android:style/Theme.Material.Light.NoActionBar'>"
      + "<item name='includeTheme'>@style/IncludeOverlay</item><item name='slot'>@layout/container_label</item></style>"
      + String.format(overlay, "@layout/day_alias")
      + "<item type='layout' name='day_alias'>@layout/day_card</item>"
      + "<style name='Container' parent=''><item name='android:colorAccent'>#ff086d51</item></style>"
      + "<style name='CardRoot' parent=''><item name='android:colorAccent'>#ff1020ae</item></style>"))
      .put("values-night/include_overlay.xml", "<resources>" + String.format(overlay, "@layout/night_merge") + "</resources>")
      .put(root, xml)
      .put("layout/day_card.xml", String.format(label, "DAY", " android:theme='@style/CardRoot'"))
      .put("layout/container_label.xml", String.format(label, "CONTAINER", ""))
      .put("layout/night_merge.xml", "<merge" + attrs + " android:theme='@style/CardRoot'><include layout='?attr/nestedSlot'/></merge>");
  File task = new File(app.getCacheDir(), "native-themed-include-" + UUID.randomUUID());
  assertTrue(task.mkdir());
  try {
   File apk = engine.compilePackageSnapshot(task, files, namespace, packages, tools.aapt2, platform, tools.environment(app));
   for (IdeLayoutConfigurations.Appearance appearance : Arrays.asList(IdeLayoutConfigurations.Appearance.LIGHT, IdeLayoutConfigurations.Appearance.DARK)) {
    boolean dark = appearance == IdeLayoutConfigurations.Appearance.DARK;
    String title = dark ? "NIGHT" : "DAY";
    Configuration profile = IdeLayoutConfigurations.profile(app, appearance, IdeLayoutConfigurations.Direction.LTR);
    try (LayoutArchivePlugin.Images images = engine.openImages(app, apk, theme, profile)) {
     assertTrue(images instanceof LayoutArchivePlugin.ThemedLayoutReferences);
     ResourcePlugin compiler = IdeResourceArchives.withPackages(IdeResourceArchives.selector(app, plugin), packages);
     IdeLayoutResources selected = IdeLayoutResources.merged(
         new IdeLayoutResources(Collections.emptyMap(), Collections.emptyMap(), "@layout/main"),
         files, compiler, profile, namespace).withPackageLayouts(packages, compiler, profile);
     AtomicReference<Throwable> failure = new AtomicReference<>();
     InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      android.widget.FrameLayout editable = new android.widget.FrameLayout(app);
      android.widget.FrameLayout system = new android.widget.FrameLayout(app);
      try {
       IdeLayoutDocument document = new IdeLayoutDocument(xml);
       IdeLayoutPreview preview = new IdeLayoutPreview(app, selected, theme, plugin, images, p -> {}, (p,v) -> {}, (p,i) -> {});
       editable.addView(preview.render(document));
       system.addView(engine.inflate(app, apk, theme, profile));
       TextView actual = label(editable, title), expected = label(system, title);
       assertNotNull(preview.warnings.toString(), actual);
       assertNotNull(expected);
       assertEquals(0xffbc194c, expected.getCurrentTextColor());
       assertEquals(expected.getCurrentTextColor(), actual.getCurrentTextColor());
       assertEquals(expected.getLayoutParams().width, actual.getLayoutParams().width);
       assertEquals(expected.getLayoutParams().height, actual.getLayoutParams().height);
       assertEquals(0xff086d51, label(editable, "CONTAINER").getCurrentTextColor());
       assertEquals(0xff086d51, label(system, "CONTAINER").getCurrentTextColor());
       assertNull(label(editable, dark ? "DAY" : "NIGHT"));
       assertEquals(xml, document.xml());
      } catch (Throwable error) {
       failure.set(error);
      } finally {
       IdeLayoutPreview.clear(editable, plugin);
       IdeLayoutPreview.clear(system, plugin);
      }
     });
     if (failure.get() != null) throw new AssertionError(failure.get());
    }
   }
  } finally { IdeStyleBagDeviceTest.delete(task); }

  File invalidTask = new File(app.getCacheDir(), "native-invalid-themed-include-" + UUID.randomUUID());
  assertTrue(invalidTask.mkdir());
  try {
   JSONObject invalidFiles = new JSONObject(values("<attr name='slot' format='reference'/><string name='wrong'>not a layout</string>"
       + "<style name='StringTarget' parent=''><item name='slot'>@string/wrong</item></style>"
       + "<style name='FrameworkTarget' parent=''><item name='slot'>@android:layout/simple_list_item_1</item></style>"
       + "<style name='Cycle' parent=''><item name='slot'>@layout/" + LayoutArchivePlugin.ROOT + "</item></style>"))
       .put(root, "<LinearLayout" + attrs + "><include layout='?attr/slot'/></LinearLayout>");
   File apk = engine.compileModuleSnapshot(invalidTask, invalidFiles, namespace, tools.aapt2, platform, tools.environment(app));
   Configuration profile = IdeLayoutConfigurations.profile(app, IdeLayoutConfigurations.Appearance.LIGHT, IdeLayoutConfigurations.Direction.LTR);
   AtomicReference<Throwable> failure = new AtomicReference<>();
   InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
    try {
     for (String invalidTheme : Arrays.asList("", "@style/StringTarget", "@style/FrameworkTarget", "@style/Cycle")) {
      try {
       engine.inflate(app, apk, invalidTheme, profile);
       fail("Unexpectedly inflated dynamic include with theme " + invalidTheme);
      } catch (IOException expected) {
       String reason = invalidTheme.endsWith("Cycle") ? "include cycle" : "private layout resource";
       assertTrue(expected.toString(), expected.getMessage().contains(reason));
      }
     }
    } catch (Throwable error) {
     failure.set(error);
    }
   });
   if (failure.get() != null) throw new AssertionError(failure.get());
  } finally { IdeStyleBagDeviceTest.delete(invalidTask); }
 }

 @Test(timeout=180000) public void nativeTextAndTintsKeepDependencyAndFrameworkStylePrecedence() throws Exception {
  Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
  DrawablePlugin plugin = IdeDrawablePlugins.prepare(app, DownloadControl.CONTINUE, (done,total) -> {});
  LayoutArchivePlugin.FilePackageResources engine = (LayoutArchivePlugin.FilePackageResources) plugin.layouts();
  IdeToolchain tools = new IdeToolchain(app);
  String owner = "test.appearance.library", namespace = "test.appearance.app";
  String attrs = " xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='120dp' android:layout_height='wrap_content'";
  String xml = "<LinearLayout" + attrs + " android:orientation='vertical' android:theme='@style/LocalScope'>"
      + "<TextView" + attrs + " style='?attr/activeText' android:singleLine='false' android:maxLines='2'"
      + " android:lineSpacingExtra='3dp' android:breakStrategy='high_quality' android:text='one&#10;two&#10;three'/>"
      + "<ImageView" + attrs + " android:src='@" + owner + ":drawable/mark' android:tint='?attr/iconTone' android:tintMode='multiply'/>"
      + "<CheckedTextView" + attrs + " android:text='Checked' android:checkMark='@" + owner + ":drawable/mark'"
      + " android:checkMarkTint='?attr/iconTone'/></LinearLayout>";
  Map<String,String> library = values("<style name='Base' parent='@android:style/Widget.Material.TextView'>"
      + "<item name='android:textColor'>@color/palette</item><item name='android:drawableTint'>@color/palette</item>"
      + "<item name='android:drawableStart'>@drawable/mark</item><item name='android:textSize'>19sp</item></style>"
      + "<public type='style' name='Base'/><public type='color' name='palette'/><public type='drawable' name='mark'/>");
  ResourcePlugin.PackageValues dependency = new ResourcePlugin.PackageValues(owner,owner,true,library,new JSONObject(library)
      .put("color/palette.xml", appearancePalette("#ff246698","#ff71205b"))
      .put("color-night/palette.xml", appearancePalette("#ff176751","#ff884221"))
      .put("drawable/mark.xml",badge(0xffffffff)));
  List<ResourcePlugin.PackageValues> packages = Collections.singletonList(dependency);
  JSONObject files = new JSONObject(values("<attr name='activeText' format='reference'/><attr name='iconTone' format='reference'/>"
      + "<style name='TextPanel' parent='@" + owner + ":style/Base'><item name='android:textSize'>23sp</item></style>"
      + "<style name='LocalScope' parent=''><item name='activeText'>@style/TextPanel</item>"
      + "<item name='iconTone'>@" + owner + ":color/palette</item></style>"))
      .put("layout/" + LayoutArchivePlugin.ROOT + ".xml", xml);
  File task = new File(app.getCacheDir(),"native-appearance-" + UUID.randomUUID());
  assertTrue(task.mkdir());
  try {
   File archive = engine.compilePackageSnapshot(task,files,namespace,packages,tools.aapt2,
       new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));
   for (IdeLayoutConfigurations.Appearance appearance : Arrays.asList(IdeLayoutConfigurations.Appearance.LIGHT,IdeLayoutConfigurations.Appearance.DARK)) {
    boolean night = appearance == IdeLayoutConfigurations.Appearance.DARK;
    int normal = night ? 0xff176751 : 0xff246698, selected = night ? 0xff884221 : 0xff71205b;
    Configuration profile = IdeLayoutConfigurations.profile(app, appearance, IdeLayoutConfigurations.Direction.LTR);
    ResourcePlugin compiler = IdeResourceArchives.withPackages(IdeResourceArchives.selector(app,plugin),packages);
    IdeLayoutResources resources = IdeLayoutResources.merged(
        new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/main"),files,compiler,profile,namespace)
        .withPackageLayouts(packages,compiler,profile);
    try (LayoutArchivePlugin.Images images = engine.openImages(app,archive,"",profile)) {
     AtomicReference<Throwable> failure = new AtomicReference<>();
     InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
      android.widget.FrameLayout editable = new android.widget.FrameLayout(app), system = new android.widget.FrameLayout(app);
      try {
       IdeLayoutDocument document = new IdeLayoutDocument(xml);
       IdeLayoutPreview preview = new IdeLayoutPreview(app,resources,"",plugin,images,p->{},(p,v)->{},(p,i)->{});
       android.widget.LinearLayout actual = (android.widget.LinearLayout)preview.render(document);
       editable.addView(actual);
       android.widget.FrameLayout nativeFrame = (android.widget.FrameLayout)engine.inflate(app,archive,"",profile);
       system.addView(nativeFrame);
       android.widget.LinearLayout expected = (android.widget.LinearLayout)nativeFrame.getChildAt(0);
       TextView actualText = (TextView)actual.getChildAt(0), expectedText = (TextView)expected.getChildAt(0);
       assertEquals(2,expectedText.getMaxLines());
       assertEquals(expectedText.getMaxLines(),actualText.getMaxLines());
       assertEquals(expectedText.getTextSize(),actualText.getTextSize(),0f);
       assertEquals(expectedText.getLineSpacingExtra(),actualText.getLineSpacingExtra(),0f);
       assertEquals(expectedText.getBreakStrategy(),actualText.getBreakStrategy());
       for (boolean state : new boolean[]{false,true}) {
        int expectedColor = state ? selected : normal;
        int[] states = state ? new int[]{android.R.attr.state_selected} : new int[0];
        for (android.widget.LinearLayout root : Arrays.asList(actual,expected)) {
         TextView text = (TextView)root.getChildAt(0);
         text.setSelected(state);
         assertEquals(expectedColor,text.getCurrentTextColor());
         assertEquals(expectedColor,text.getCompoundDrawableTintList().getColorForState(states,0));
         android.widget.ImageView image = (android.widget.ImageView)root.getChildAt(1);
         android.widget.CheckedTextView check = (android.widget.CheckedTextView)root.getChildAt(2);
         assertEquals(expectedColor,image.getImageTintList().getColorForState(states,0));
         assertEquals(expectedColor,check.getCheckMarkTintList().getColorForState(states,0));
        }
       }
       assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());
       assertEquals(xml,document.xml());
      } catch (Throwable error) {
       failure.set(error);
      } finally {
       IdeLayoutPreview.clear(editable,plugin);
       IdeLayoutPreview.clear(system,plugin);
      }
     });
     if (failure.get()!=null) throw new AssertionError(failure.get());
    }
   }
  } finally { IdeStyleBagDeviceTest.delete(task); }
 }

 private static String appearancePalette(String normal, String selected) {
  return "<selector xmlns:android='http://schemas.android.com/apk/res/android'><item android:state_selected='true' android:color='"
      + selected + "'/><item android:color='" + normal + "'/></selector>";
 }

 @Test(timeout=120000) public void actualPackageFilesInflateAcrossIncludesAndKeepLocalDrawablesAndIds()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();
  DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});
  assertTrue(plugin.layouts() instanceof LayoutArchivePlugin.FilePackageResources);
  LayoutArchivePlugin.FilePackageResources engine=(LayoutArchivePlugin.FilePackageResources)plugin.layouts();
  IdeToolchain tools=new IdeToolchain(app);File platform=new File(tools.sdk,"platforms/android-34/android.jar");
  List<Configuration> profiles=new ArrayList<>();
  for(IdeLayoutConfigurations.Appearance appearance:Arrays.asList(IdeLayoutConfigurations.Appearance.LIGHT,IdeLayoutConfigurations.Appearance.DARK))
   for(IdeLayoutConfigurations.Direction direction:Arrays.asList(IdeLayoutConfigurations.Direction.LTR,IdeLayoutConfigurations.Direction.RTL))
    profiles.add(IdeLayoutConfigurations.profile(app,appearance,direction));
  String theme="@style/WindowTheme";
  String attrs=" xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content'";
  String card="<LinearLayout"+attrs+" android:orientation='vertical'><TextView"+attrs+" android:id='@+id/label' android:text='@string/title' android:background='@drawable/badge'/><include layout='@z.external:layout/line'/></LinearLayout>";
  String line="<TextView"+attrs+" android:id='@+id/label' android:text='@string/title' android:background='@drawable/badge'"
      +" android:drawableStart='@drawable/badge' android:drawablePadding='7dp'/>";
  String xml="<LinearLayout"+attrs+" android:orientation='vertical'><TextView"+attrs+" android:id='@+id/label' android:text='@string/title' android:background='@drawable/badge'/><include layout='@a.source:layout/card'/></LinearLayout>";
  ResourcePlugin.PackageValues source=files("a.source",true,"LIBRARY",0xff236447,"card",card,true);
  ResourcePlugin.PackageValues external=files("z.external",false,"AAR",0xffb53983,"line",line,true);
  List<ResourcePlugin.PackageValues> packages=Arrays.asList(source,external);
  JSONObject files=new JSONObject(values("<string name='title'>APP</string>"
      + "<style name='WindowTheme' parent='@android:style/Theme.Material.Light.NoActionBar'>"
      + "<item name='android:windowBackground'>@z.external:drawable/badge</item></style>"))
      .put("drawable/badge.xml",badge(0xff2459cc)).put("layout/"+LayoutArchivePlugin.ROOT+".xml",xml);
  File task=new File(app.getCacheDir(),"native-package-files-"+UUID.randomUUID());assertTrue(task.mkdir());
  try{
   File apk=engine.compilePackageSnapshot(task,files,"app.code",packages,tools.aapt2,platform,tools.environment(app));
   for(Configuration profile:profiles){
   boolean rtl=profile.getLayoutDirection()==android.view.View.LAYOUT_DIRECTION_RTL;
   boolean night=(profile.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
   int externalColor=rtl?(night?0xff194672:0xff673ab7):(night?0xff9e254e:0xffb53983);
   try(LayoutArchivePlugin.Images images=engine.openImages(app,apk,theme,profile)){
    ResourcePlugin compiler=IdeResourceArchives.withPackages(IdeResourceArchives.selector(app,plugin),packages);
    IdeLayoutResources selected=IdeLayoutResources.merged(new IdeLayoutResources(Collections.emptyMap(),Collections.emptyMap(),"@layout/main"),files,compiler,profile,"app.code")
        .withPackageLayouts(packages,compiler,profile);
    AtomicReference<Throwable> failure=new AtomicReference<>();
    InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{
     android.widget.FrameLayout editable=new android.widget.FrameLayout(app),system=new android.widget.FrameLayout(app);
     try{
      IdeLayoutDocument document=new IdeLayoutDocument(xml);
      IdeLayoutPreview preview=new IdeLayoutPreview(app,selected,theme,plugin,images,p->{},(p,v)->{},(p,i)->{});
      editable.addView(preview.render(document));
      android.view.View nativeRoot=engine.inflate(app,apk,theme,profile);
      system.addView(nativeRoot);
      assertEquals(externalColor, ((android.graphics.drawable.GradientDrawable)preview.canvasBackground()).getColor().getDefaultColor());
      assertEquals(externalColor, ((android.graphics.drawable.GradientDrawable)
          IdeLayoutPreview.windowBackground(nativeRoot.getContext())).getColor().getDefaultColor());
      for(android.view.View root:Arrays.asList(editable,system)){
       TextView own=label(root,"APP"),lib=label(root,"LIBRARY"),aar=label(root,"AAR");
       assertNotNull(preview.warnings.toString(),own);assertNotNull(preview.warnings.toString(),lib);assertNotNull(preview.warnings.toString(),aar);
       assertEquals(0xff2459cc,background(own));assertEquals(0xff236447,background(lib));assertEquals(externalColor,background(aar));
       assertEquals(externalColor,((android.graphics.drawable.GradientDrawable)
           aar.getCompoundDrawablesRelative()[0]).getColor().getDefaultColor());
       assertEquals(Math.round(7*aar.getResources().getDisplayMetrics().density),aar.getCompoundDrawablePadding());
       assertNotEquals(own.getId()>>>24,lib.getId()>>>24);assertNotEquals(lib.getId()>>>24,aar.getId()>>>24);
      }
      assertEquals(xml,document.xml());
     }catch(Throwable error){failure.set(error);}
     finally{IdeLayoutPreview.clear(editable,plugin);IdeLayoutPreview.clear(system,plugin);}
    });
    if(failure.get()!=null)throw new AssertionError(failure.get());
   }
   }
  }finally{IdeStyleBagDeviceTest.delete(task);}
  for(boolean cycle:new boolean[]{false,true}){
   File rejected=new File(app.getCacheDir(),"native-package-files-reject-"+UUID.randomUUID());assertTrue(rejected.mkdir());
   List<ResourcePlugin.PackageValues> invalid=cycle
       ?Arrays.asList(source,files("z.external",false,"AAR",0xffb53983,"line","<LinearLayout"+attrs+"><include layout='@a.source:layout/card'/></LinearLayout>",true))
       :Arrays.asList(source,files("z.external",false,"AAR",0xffb53983,"line",line,false));
   try{engine.compilePackageSnapshot(rejected,files,"app.code",invalid,tools.aapt2,platform,tools.environment(app));fail();}
   catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains(cycle?"include cycle":"private"));}
   finally{IdeStyleBagDeviceTest.delete(rejected);}
  }
  IdeManifestSourcesUiTest.cache(app,"ide-native-package-files-engine.json",new JSONObject().put("status","passed")
      .put("editable_and_system_nested_package_includes",true).put("same_name_drawables_and_ids_keep_package",true).put("qualified_window_background_and_drawable_start_day_night_ltr_rtl",true)
      .put("native_aapt_visibility_and_cross_package_include_cycle",true).put("original_xml_intact",true).toString(2));
 }

 private static ResourcePlugin.PackageValues files(String namespace,boolean source,String text,int color,String layout,String xml,boolean visible)throws Exception{
  Map<String,String> values=values("<string name='title'>"+text+"</string><public type='drawable' name='badge'/>"
      +(visible?"<public type='layout' name='"+layout+"'/>":""));
  JSONObject archive=new JSONObject(values).put("layout/"+layout+".xml",xml).put("drawable/badge.xml",badge(color));
  if(namespace.equals("z.external"))archive.put("drawable-ldrtl/badge.xml",badge(0xff673ab7))
      .put("drawable-night/badge.xml",badge(0xff9e254e)).put("drawable-ldrtl-night/badge.xml",badge(0xff194672));
  return new ResourcePlugin.PackageValues(namespace,namespace,source,values,archive);
 }
 private static String badge(int color){return "<shape xmlns:android='http://schemas.android.com/apk/res/android'><solid android:color='#"+Integer.toHexString(color)+"'/></shape>";}
 private static int background(TextView view){return ((android.graphics.drawable.GradientDrawable)view.getBackground()).getColor().getDefaultColor();}
 private static TextView label(android.view.View view,String text){
  if(view instanceof TextView&&text.contentEquals(((TextView)view).getText()))return (TextView)view;
  if(view instanceof android.view.ViewGroup)for(int i=0;i<((android.view.ViewGroup)view).getChildCount();i++){
   TextView found=label(((android.view.ViewGroup)view).getChildAt(i),text);if(found!=null)return found;
  }
  return null;
 }
 @Test(timeout=180000) public void nativeAaptPackagesKeepActualNamespacesAndRejectVisibilityCyclesAndChangedArchives()throws Exception {
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});assertTrue(plugin.layouts() instanceof LayoutArchivePlugin.PackageResources);LayoutArchivePlugin.PackageResources engine=(LayoutArchivePlugin.PackageResources)plugin.layouts();IdeToolchain tools=new IdeToolchain(app);File platform=new File(tools.sdk,"platforms/android-34/android.jar");Configuration profile=new Configuration(app.getResources().getConfiguration());
  List<ResourcePlugin.PackageValues> packages=Arrays.asList(new ResourcePlugin.PackageValues("source","a.source",true,values(SOURCE)),new ResourcePlugin.PackageValues("external","z.external",false,values(EXTERNAL)));
  JSONObject files=new JSONObject().put("values/main.xml","<resources><string name='value'>APP</string></resources>").put("layout/"+LayoutArchivePlugin.ROOT+".xml","<TextView xmlns:a='http://schemas.android.com/apk/res/android' a:layout_width='100dp' a:layout_height='50dp' style='@a.source:style/Widget'/>");File task=new File(app.getCacheDir(),"native-packages-"+UUID.randomUUID());assertTrue(task.mkdir());
  try{
   File apk=engine.compilePackageSnapshot(task,files,"app.code",packages,tools.aapt2,platform,tools.environment(app));LayoutArchivePlugin.Images opened=engine.openImages(app,apk,"@a.source:style/Theme",profile);assertTrue(opened instanceof LayoutArchivePlugin.PackageImages);LayoutArchivePlugin.PackageImages images=(LayoutArchivePlugin.PackageImages)opened;
   assertTrue(images.ownsNamespace("a.source"));assertTrue(images.ownsNamespace("z.external"));assertFalse(images.ownsNamespace("unknown.code"));assertArrayEquals(new String[]{"SOURCE","EXTERNAL"},images.stringArray("@a.source:array/mixed"));assertEquals(0xffcc00dd,images.color(new String[0],"@z.external:color/accent").getDefaultColor());
   Context scope=images.themedContext(new String[0]);int own=scope.getResources().getIdentifier("value","string","app.code"),source=scope.getResources().getIdentifier("value","string","a.source"),external=scope.getResources().getIdentifier("value","string","z.external");assertEquals("APP",scope.getResources().getString(own));assertEquals("SOURCE",scope.getResources().getString(source));assertEquals("EXTERNAL",scope.getResources().getString(external));assertTrue((own>>>24)!=(source>>>24)&&(source>>>24)!=(external>>>24));
   AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{Map<String,String> attrs=new TreeMap<>();attrs.put("android:layout_width","100dp");attrs.put("android:layout_height","50dp");attrs.put("style","@a.source:style/Widget");TextView view=(TextView)images.widget(new String[0],"TextView",attrs);assertEquals("SOURCE",view.getText().toString());assertEquals(0xffcc00dd,view.getCurrentTextColor());assertEquals(Math.round(19*scope.getResources().getDisplayMetrics().scaledDensity),view.getTextSize(),.1f);}catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
   try{images.color(new String[0],"@unknown.code:color/accent");fail();}catch(IOException expected){}images.close();assertFalse(images.ownsNamespace("a.source"));
   JSONObject receipt=new JSONObject(new String(Files.readAllBytes(new File(apk.getParentFile(),"private-packages.json").toPath()),StandardCharsets.UTF_8));assertEquals("z.external",receipt.getJSONArray("packages").getJSONObject(0).getString("namespace"));File split=new File(task,receipt.getJSONArray("packages").getJSONObject(0).getString("directory")+"/resources.apk");try(FileOutputStream out=new FileOutputStream(split,true)){out.write(0);}try{engine.openImages(app,apk,"",profile);fail("changed split admitted");}catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains("changed"));}
  }finally{IdeStyleBagDeviceTest.delete(task);}
  for(boolean cycle:new boolean[]{false,true}){
   File rejected=new File(app.getCacheDir(),"native-packages-reject-"+UUID.randomUUID());assertTrue(rejected.mkdir());List<ResourcePlugin.PackageValues> invalid=cycle?Arrays.asList(new ResourcePlugin.PackageValues("a","a.source",true,values("<style name='A' parent='@z.external:style/B'/><public type='style' name='A'/>")),new ResourcePlugin.PackageValues("z","z.external",false,values("<style name='B' parent='@a.source:style/A'/><public type='style' name='B'/>"))):Arrays.asList(new ResourcePlugin.PackageValues("source","a.source",true,values(SOURCE.replace("<public type='style' name='Widget'/>",""))),packages.get(1));
   try{engine.compilePackageSnapshot(rejected,files,"app.code",invalid,tools.aapt2,platform,tools.environment(app));fail();}catch(IOException expected){assertTrue(expected.getMessage(),expected.getMessage().contains(cycle?"cycle":"private"));}finally{IdeStyleBagDeviceTest.delete(rejected);}
  }
  IdeManifestSourcesUiTest.cache(app,"ide-native-packages-engine.json",new JSONObject().put("status","passed").put("actual_native_aapt_package_compilation_and_sdk_loading",true).put("original_table_reference_dependency_order",true).put("same_name_packages_and_arrays_and_theme_and_native_widget",true).put("qualified_public_resources_and_unknown_owner_rejection",true).put("private_symbols_not_exposed",true).put("changed_split_and_dependency_cycle_rejected",true).put("archives_released_and_no_package_installed",true).toString(2));
 }
}
