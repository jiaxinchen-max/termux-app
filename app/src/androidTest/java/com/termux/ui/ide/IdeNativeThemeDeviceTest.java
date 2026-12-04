package com.termux.ui.ide;

import android.content.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.view.*;
import android.widget.*;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.termux.ide.plugin.api.*;
import com.termux.ui.components.DownloadControl;
import java.io.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class IdeNativeThemeDeviceTest {
 static final String NS="test.native.theme";
 static final int ROOT=0xff225588,LOCAL=0xffcc3344,DISABLED=0xff778899;
 @Test(timeout=150000) public void editableNativeThemeScopesMatchPlatformForSelectorsComplexImagesAndDefaults()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"native-theme-"+UUID.randomUUID()),layout=new File(project,"res/layout/main.xml");fixture(project);File task=new File(project,"native");assertTrue(task.mkdir());Configuration config=IdeLayoutConfigurations.profile(app);IdeToolchain tools=new IdeToolchain(app);
  try{
   JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,layout);files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",layout());File archive=IdeResourceArchives.compile(plugin.layouts(),task,files,NS,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));LayoutArchivePlugin.Images images=plugin.layouts().openImages(app,archive,"@style/AppTheme",config);assertTrue(images instanceof LayoutArchivePlugin.ThemedImages);LayoutArchivePlugin.ThemedImages themes=(LayoutArchivePlugin.ThemedImages)images;
   try{
    assertEquals("#ff225588",themes.attribute(new String[0],"?attr/accent").text);assertEquals("#ffcc3344",themes.attribute(new String[]{"@style/Overlay"},"?"+NS+":attr/accent").text);
    Context root=themes.themedContext(new String[0]),local=themes.themedContext(new String[]{"@style/Overlay"});assertEquals(LayoutArchivePlugin.PACKAGE,root.getPackageName());assertEquals(LayoutArchivePlugin.PACKAGE,local.getApplicationInfo().packageName);assertSame(View.class.getClassLoader(),root.getClassLoader());assertEquals(0,root.getResources().getIdentifier("application_name","string",app.getPackageName()));
    IdeLayoutResources resources=IdeLayoutResources.read(project,layout,plugin.resources(),config,null,NS);AtomicReference<Throwable> failure=new AtomicReference<>();InstrumentationRegistry.getInstrumentation().runOnMainSync(()->{try{
     IdeLayoutDocument document=new IdeLayoutDocument(layout());IdeLayoutPreview preview=new IdeLayoutPreview(new ContextThemeWrapper(app,android.R.style.Theme_Material_Light_NoActionBar),resources,"@style/AppTheme",plugin,images,p->{},(p,v)->{},(p,i)->{});LinearLayout actual=(LinearLayout)preview.render(document),expected=(LinearLayout)((ViewGroup)plugin.layouts().inflate(app,archive,"@style/AppTheme",config)).getChildAt(0);assertTree(actual);assertTree(expected);assertEquals(0xff334455,preview.canvasColor);
     Button a=(Button)actual.getChildAt(4),e=(Button)expected.getChildAt(4);assertEquals(e.getPaddingLeft(),a.getPaddingLeft());assertEquals(e.getPaddingRight(),a.getPaddingRight());assertEquals(e.getTextSize(),a.getTextSize(),0f);assertEquals(e.getCurrentTextColor(),a.getCurrentTextColor());assertEquals(e.getContext().getPackageName(),a.getContext().getPackageName());assertSame(View.class.getClassLoader(),a.getContext().getClassLoader());
     assertArrayEquals(pixels(((ImageView)((LinearLayout)expected.getChildAt(1)).getChildAt(1)).getDrawable()),pixels(((ImageView)((LinearLayout)actual.getChildAt(1)).getChildAt(1)).getDrawable()));assertArrayEquals(pixels(((ImageView)expected.getChildAt(3)).getDrawable()),pixels(((ImageView)actual.getChildAt(3)).getDrawable()));assertTrue(preview.warnings.toString(),preview.warnings.isEmpty());assertEquals(layout(),document.xml());FrameLayout owner=new FrameLayout(app);owner.addView(actual);IdeLayoutPreview.clear(owner,plugin);
    }catch(Throwable error){failure.set(error);}});if(failure.get()!=null)throw new AssertionError(failure.get());
   }finally{images.close();}
  }finally{IdeStyleBagDeviceTest.delete(project);}
  write(new File(app.getCacheDir(),"ide-native-theme-engine.json"),new JSONObject().put("status","passed").put("actual_private_native_context_not_project_code",true).put("framework_parent_theme_default_button_matches_platform",true).put("root_local_and_following_sibling_theme_isolation",true).put("stateful_text_colors_follow_view_state",true).put("local_ring_and_framework_image_match_native_inflater",true).put("author_source_and_models_preserved",true).toString(2));
 }
 @Test(timeout=120000) public void themeScopesRejectForeignReferencesDepthAndClosedFacade()throws Exception{
  Context app=InstrumentationRegistry.getInstrumentation().getTargetContext();DrawablePlugin plugin=IdeDrawablePlugins.prepare(app,DownloadControl.CONTINUE,(a,b)->{});File project=new File(app.getCacheDir(),"native-theme-negative-"+UUID.randomUUID());fixture(project);File task=new File(project,"native");assertTrue(task.mkdir());IdeToolchain tools=new IdeToolchain(app);JSONObject files=IdeLayoutSourceSets.singleRootSnapshot(project,new File(project,"res/layout/main.xml"));files.put("layout/"+LayoutArchivePlugin.ROOT+".xml",layout());
  try{
   File archive=IdeResourceArchives.compile(plugin.layouts(),task,files,NS,tools.aapt2,new File(tools.sdk,"platforms/android-34/android.jar"),tools.environment(app));LayoutArchivePlugin.ThemedImages images=(LayoutArchivePlugin.ThemedImages)plugin.layouts().openImages(app,archive,"@style/AppTheme",IdeLayoutConfigurations.profile(app));
   Drawable retained;
   try{for(String invalid:new String[]{"@foreign.owner:style/AppTheme","@"+app.getPackageName()+":style/AppTheme","@style/Absent"})try{images.themedContext(new String[]{invalid});fail(invalid);}catch(IOException expected){}
    try{images.themedContext(new String[17]);fail("overlay depth");}catch(IOException expected){}
    retained=images.drawable(new String[]{"@style/Overlay"},"@"+NS+":drawable/ring");assertTrue(contains(pixels(retained),LOCAL));assertFalse(contains(pixels(retained),ROOT));
   }finally{images.close();}
   assertTrue(contains(pixels(retained),LOCAL));try{images.themedContext(new String[0]);fail("closed");}catch(IOException expected){}
  }finally{IdeStyleBagDeviceTest.delete(project);}
 }
 static void fixture(File project)throws IOException{write(new File(project,"res/layout/main.xml"),layout());write(new File(project,"res/values/data.xml"),values());write(new File(project,"res/color/palette.xml"),"<selector xmlns:android='http://schemas.android.com/apk/res/android'><item android:state_enabled='false' android:color='#ff778899'/><item android:color='?attr/accent'/></selector>");write(new File(project,"res/drawable/ring.xml"),"<shape xmlns:android='http://schemas.android.com/apk/res/android' android:shape='ring' android:innerRadius='6dp' android:thickness='4dp' android:useLevel='false'><solid android:color='?attr/accent'/></shape>");}
 static String values(){return "<resources><attr name='accent' format='color'/><style name='AppTheme' parent='@android:style/Theme.Material.Light.NoActionBar'><item name='accent'>#ff225588</item><item name='android:colorAccent'>#ff225588</item><item name='android:windowBackground'>#ff334455</item></style><style name='Overlay' parent=''><item name='accent'>#ffcc3344</item><item name='android:colorAccent'>#ffcc3344</item></style></resources>";}
 static String layout(){return "<LinearLayout xmlns:android='http://schemas.android.com/apk/res/android' android:layout_width='match_parent' android:layout_height='wrap_content' android:orientation='vertical'><TextView android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='root' android:textColor='@color/palette'/><LinearLayout android:layout_width='match_parent' android:layout_height='wrap_content' android:orientation='vertical' android:theme='@style/Overlay'><TextView android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='local' android:textColor='@color/palette'/><ImageView android:layout_width='32dp' android:layout_height='32dp' android:src='@drawable/ring'/></LinearLayout><TextView android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='sibling' android:textColor='@color/palette'/><ImageView android:layout_width='24dp' android:layout_height='24dp' android:src='@android:drawable/ic_delete'/><Button android:layout_width='wrap_content' android:layout_height='wrap_content' android:text='native default'/></LinearLayout>";}
 static void assertTree(LinearLayout root){assertEquals(5,root.getChildCount());TextView a=(TextView)root.getChildAt(0),b=(TextView)((LinearLayout)root.getChildAt(1)).getChildAt(0),c=(TextView)root.getChildAt(2);assertEquals(ROOT,a.getCurrentTextColor());assertEquals(LOCAL,b.getCurrentTextColor());assertEquals(ROOT,c.getCurrentTextColor());assertTrue(a.getTextColors().isStateful());a.setEnabled(false);b.setEnabled(false);assertEquals(DISABLED,a.getCurrentTextColor());assertEquals(DISABLED,b.getCurrentTextColor());a.setEnabled(true);b.setEnabled(true);assertEquals(ROOT,a.getCurrentTextColor());assertEquals(LOCAL,b.getCurrentTextColor());}
 static boolean contains(int[] pixels,int color){for(int p:pixels)if(p==color)return true;return false;}
 static int[] pixels(Drawable drawable){assertNotNull(drawable);Bitmap bitmap=Bitmap.createBitmap(48,48,Bitmap.Config.ARGB_8888);drawable.setBounds(0,0,48,48);drawable.draw(new Canvas(bitmap));int[] data=new int[48*48];bitmap.getPixels(data,0,48,0,0,48,48);bitmap.recycle();return data;}
 static void write(File file,String text)throws IOException{file.getParentFile().mkdirs();Files.write(file.toPath(),text.getBytes(StandardCharsets.UTF_8));}
}
