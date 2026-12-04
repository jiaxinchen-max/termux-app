package com.termux.ui.ide;

import android.content.*;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class IdeOpenWithTest {
    private Context context;private IdeWorkspace workspace;private File project;
    @Before public void setup()throws Exception {
        context=RuntimeEnvironment.getApplication();
        // AndroidX caches path strategies across Robolectric's per-method data directories.
        java.lang.reflect.Field cache=androidx.core.content.FileProvider.class.getDeclaredField("sCache");cache.setAccessible(true);((java.util.Map<?,?>)cache.get(null)).clear();
        IdeOpenFileProvider provider=Robolectric.buildContentProvider(IdeOpenFileProvider.class).create(context.getPackageManager().resolveContentProvider(context.getPackageName()+".ide-open",android.content.pm.PackageManager.GET_META_DATA)).get();
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal(context.getPackageName()+".ide-open",provider);
        workspace=new IdeWorkspace(new File(context.getFilesDir(),"home/projects"));
        project=workspace.project("open-with-"+java.util.UUID.randomUUID());assertTrue(project.mkdir());
    }
    @After public void cleanup()throws Exception{if(workspace!=null&&project!=null)workspace.deleteProject(project);}
    @Test public void chooserUsesEncodedContentUriAndOnlyExactReadGrant()throws Exception {
        File file=new File(project,"name #?😀.txt");workspace.write(file,"disk 😀");
        Intent chooser=IdeOpenWith.chooser(context,workspace,project,file,"Open with"),view=chooser.getParcelableExtra(Intent.EXTRA_INTENT);
        assertEquals(Intent.ACTION_CHOOSER,chooser.getAction());assertEquals(Intent.ACTION_VIEW,view.getAction());assertEquals("*/*",view.getType());
        Uri uri=view.getData();assertEquals("content",uri.getScheme());assertEquals(context.getPackageName()+".ide-open",uri.getAuthority());assertNull(uri.getQuery());assertNull(uri.getFragment());
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,view.getFlags());assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION,chooser.getFlags());
        assertEquals(uri,view.getClipData().getItemAt(0).getUri());assertEquals(uri,chooser.getClipData().getItemAt(0).getUri());
        try(Cursor cursor=context.getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)){
            assertTrue(cursor.moveToFirst());assertEquals(file.getName(),cursor.getString(0));assertEquals(file.length(),cursor.getLong(1));
        }
        try(InputStream input=context.getContentResolver().openInputStream(uri)){assertEquals("disk 😀",new String(input.readAllBytes(),StandardCharsets.UTF_8));}
    }
    @Test public void projectBoundaryAndNonFilesAreRejected()throws Exception {
        File other=workspace.project("other-"+java.util.UUID.randomUUID());assertTrue(other.mkdir());File outside=new File(other,"secret.txt");workspace.write(outside,"secret");
        try {
            for(File file:new File[]{workspace.root,project,outside,new File(project,"missing")})
                try{IdeOpenWith.chooser(context,workspace,project,file,"Open with");fail(file.toString());}catch(IOException expected){}
            File link=new File(project,"link");Files.createSymbolicLink(link.toPath(),outside.toPath());
            try{IdeOpenWith.checked(workspace,project,link);fail();}catch(IOException expected){}
            finally{assertTrue(link.delete());}
        } finally {workspace.deleteProject(other);}
    }
    @Test public void providerMappingRejectsTraversalOutsideItsOnlyRoot()throws Exception {
        File file=new File(project,"saved.bin");workspace.write(file,"saved");Uri uri=((Intent)IdeOpenWith.chooser(context,workspace,project,file,"Open").getParcelableExtra(Intent.EXTRA_INTENT)).getData();
        Uri escaped=uri.buildUpon().encodedPath("/projects/..%2F..%2Foutside").build();
        try{context.getContentResolver().openInputStream(escaped);fail();}catch(SecurityException|FileNotFoundException expected){}
    }
    @Test public void preparingChooserNeitherSavesNorCopiesSource()throws Exception {
        File file=new File(project,"Demo.java");workspace.write(file,"class Demo {}");long before=file.lastModified();
        IdeOpenWith.chooser(context,workspace,project,file,"Open");assertEquals("class Demo {}",new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));assertEquals(before,file.lastModified());assertArrayEquals(new String[]{"Demo.java"},project.list());
    }
}
