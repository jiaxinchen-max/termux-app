package com.termux.ui.wine.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import com.termux.ui.wine.domain.Game;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @GraphicsMode(GraphicsMode.Mode.NATIVE)
public class ExeArtworkTest {
    private Context context;
    private File root,exe;
    private Game game;
    private GameArtworkStore store;
    private GameArtworkLoader loader;
    @Before public void setup() throws Exception {
        context=RuntimeEnvironment.getApplication();
        root=new File(context.getFilesDir(),"exe-art");assertTrue(root.mkdirs() || root.isDirectory());
        exe=new File(root,"game.exe");write(0xffff0000);
        game=new Game("art-game","Artwork",root.toURI().toString(),"game.exe",".",Collections.emptyList(),"",0);
        store=new GameArtworkStore(context.getFilesDir());loader=new GameArtworkLoader(store,context);
    }
    private void write(int color) throws Exception {
        try(FileOutputStream output=new FileOutputStream(exe)){output.write(PeIconFixtures.pe(PeIconFixtures.dib32(color),false));}
    }
    @Test public void existingGameGetsAnIconWithoutChangingItsArtworkReferenceAndReusesCache() throws Exception {
        Bitmap icon=loader.load(game,256);assertNotNull(icon);assertEquals(0xffff0000,icon.getPixel(0,0));
        assertEquals("",game.getArtworkUri());
        Bitmap cached=new GameArtworkLoader(store,context).load(game,512);
        assertNotNull(cached);assertEquals(0xffff0000,cached.getPixel(0,0));
        File[] files=new File(context.getCacheDir(),"game-exe-icons-v1").listFiles((d,n)->n.endsWith(".png"));
        assertEquals(1,files.length);
    }
    @Test public void executableReplacementAndNegativeCacheAreInvalidatedByMetadata() throws Exception {
        assertNotNull(loader.load(game,256));
        long modified=exe.lastModified();write(0xff0000ff);assertTrue(exe.setLastModified(modified+2000));
        assertEquals(0xff0000ff,loader.load(game,256).getPixel(0,0));
        try(FileOutputStream output=new FileOutputStream(exe)){output.write(new byte[64]);}
        assertNull(loader.load(game,256));assertNull(loader.load(game,256));
        write(0xff00ff00);assertTrue(exe.setLastModified(modified+4000));
        assertEquals(0xff00ff00,loader.load(game,256).getPixel(0,0));
    }
    @Test public void manualCoverWinsAndRemovingItRevealsTheExeIcon() throws Exception {
        Bitmap manual=Bitmap.createBitmap(3,3,Bitmap.Config.ARGB_8888);manual.eraseColor(0xff00ff00);
        ByteArrayOutputStream png=new ByteArrayOutputStream();assertTrue(manual.compress(Bitmap.CompressFormat.PNG,100,png));
        String reference;
        try(GameArtworkStore.Mutation mutation=store.stageReplacement(game.getId(),new ByteArrayInputStream(png.toByteArray()))) {
            reference=mutation.getReference();mutation.commit();
        }
        Game covered=new Game(game.getId(),game.getName(),game.getRootUri(),game.getExecutable(),".",Collections.emptyList(),reference,0);
        assertEquals(0xff00ff00,loader.load(covered,256).getPixel(0,0));
        try(GameArtworkStore.Mutation mutation=store.stageRemoval(game.getId())){mutation.commit();}
        assertEquals(0xffff0000,loader.load(game,256).getPixel(0,0));
    }
    @Test public void pngResourceDecodesAtBoundedResolution() throws Exception {
        Bitmap bitmap=Bitmap.createBitmap(64,64,Bitmap.Config.ARGB_8888);bitmap.eraseColor(0xff112233);
        ByteArrayOutputStream png=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.PNG,100,png);
        try(FileOutputStream output=new FileOutputStream(exe)){output.write(PeIconFixtures.pe(png.toByteArray(),true));}
        Bitmap loaded=loader.load(game,16);assertNotNull(loaded);assertTrue(loaded.getWidth()<=16);
        assertEquals(0xff112233,loaded.getPixel(0,0));
    }
    @Test public void safTreeUsesAuthorizedNestedDocumentsAndRevocationCannotReuseCachedArt() throws Exception {
        TestProvider provider=new TestProvider(exe);
        android.content.pm.ProviderInfo info=new android.content.pm.ProviderInfo();info.authority="exe-icons";
        provider.attachInfo(context,info);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("exe-icons",provider);
        android.net.Uri tree=android.net.Uri.parse("content://exe-icons/tree/root");
        context.getContentResolver().takePersistableUriPermission(tree,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertTrue(com.termux.ui.wine.importer.SafPermissionManager.hasPersistedReadPermission(context.getContentResolver(),tree));
        Game saf=new Game("saf-art","SAF",tree.toString(),"Bin/game.exe",".",Collections.emptyList(),"",0);
        assertNotNull(loader.load(saf,256));assertEquals(1,provider.opens);
        assertNotNull(new GameArtworkLoader(store,context).load(saf,512));assertEquals(1,provider.opens);
        context.getContentResolver().releasePersistableUriPermission(tree,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertNull(loader.load(saf,256));assertEquals(1,provider.opens);
    }
    @Test public void providerWithoutModificationMetadataCanRetryAfterExplicitRefresh() throws Exception {
        TestProvider provider=new TestProvider(exe);provider.unknownMetadata=true;
        android.content.pm.ProviderInfo info=new android.content.pm.ProviderInfo();info.authority="exe-icons";
        provider.attachInfo(context,info);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("exe-icons",provider);
        android.net.Uri tree=android.net.Uri.parse("content://exe-icons/tree/root");
        context.getContentResolver().takePersistableUriPermission(tree,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        assertTrue(com.termux.ui.wine.importer.SafPermissionManager.hasPersistedReadPermission(context.getContentResolver(),tree));
        Game saf=new Game("saf-art","SAF",tree.toString(),"Bin/game.exe",".",Collections.emptyList(),"",0);
        try(FileOutputStream out=new FileOutputStream(exe)){out.write(new byte[64]);}
        assertNull(loader.load(saf,256));assertNull(loader.load(saf,256));assertEquals(1,provider.opens);
        write(0xff0000ff);loader.refreshUnknownMetadata();
        assertNotNull(loader.load(saf,256));assertEquals(2,provider.opens);
    }
    @Test public void transientReadFailureIsCachedUntilRefreshEvenWithUnchangedMetadata() throws Exception {
        TestProvider provider=new TestProvider(exe);provider.failOpens=true;
        android.content.pm.ProviderInfo info=new android.content.pm.ProviderInfo();info.authority="exe-icons";
        provider.attachInfo(context,info);
        org.robolectric.shadows.ShadowContentResolver.registerProviderInternal("exe-icons",provider);
        android.net.Uri tree=android.net.Uri.parse("content://exe-icons/tree/root");
        context.getContentResolver().takePersistableUriPermission(tree,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
        Game saf=new Game("saf-art","SAF",tree.toString(),"Bin/game.exe",".",Collections.emptyList(),"",0);
        assertNull(loader.load(saf,256));provider.failOpens=false;
        assertNull(loader.load(saf,256));assertEquals(1,provider.opens);
        loader.refreshUnknownMetadata();
        assertNotNull(loader.load(saf,256));assertEquals(2,provider.opens);
    }

    private static final class TestProvider extends android.content.ContentProvider {
        final File file;int opens;boolean unknownMetadata,failOpens;
        TestProvider(File file){this.file=file;}
        @Override public boolean onCreate(){return true;}
        @Override public android.database.Cursor query(android.net.Uri uri,String[] projection,String selection,String[] args,String sort) {
            android.database.MatrixCursor cursor=new android.database.MatrixCursor(projection);
            boolean root=android.provider.DocumentsContract.getDocumentId(uri).equals("root");
            Object[] values=new Object[projection.length];
            for(int i=0;i<projection.length;i++)switch(projection[i]) {
                case "document_id":values[i]=root?"bin":"exe";break;
                case "_display_name":values[i]=root?"Bin":"game.exe";break;
                case "mime_type":values[i]=root?android.provider.DocumentsContract.Document.MIME_TYPE_DIR:"application/octet-stream";break;
                case "_size":values[i]=unknownMetadata?null:file.length();break;
                case "last_modified":values[i]=unknownMetadata?null:file.lastModified();break;
            }
            cursor.addRow(values);return cursor;
        }
        @Override public android.os.ParcelFileDescriptor openFile(android.net.Uri uri,String mode)throws FileNotFoundException {
            if(!"r".equals(mode))throw new SecurityException("write denied");opens++;
            if(failOpens)throw new FileNotFoundException("temporarily unavailable");
            return android.os.ParcelFileDescriptor.open(file,android.os.ParcelFileDescriptor.MODE_READ_ONLY);
        }
        @Override public String getType(android.net.Uri uri){return "application/octet-stream";}
        @Override public android.net.Uri insert(android.net.Uri uri,android.content.ContentValues v){throw new UnsupportedOperationException();}
        @Override public int delete(android.net.Uri uri,String selection,String[] args){throw new UnsupportedOperationException();}
        @Override public int update(android.net.Uri uri,android.content.ContentValues v,String selection,String[] args){throw new UnsupportedOperationException();}
    }

    @Test public void symlinkOutsideRootAndUnreadableOrBuiltinEntriesUsePlaceholder() throws Exception {
        File outside=new File(context.getFilesDir(),"outside.exe");
        try(FileOutputStream output=new FileOutputStream(outside)){output.write(PeIconFixtures.pe(PeIconFixtures.dib32(0),false));}
        assertTrue(exe.delete());java.nio.file.Files.createSymbolicLink(exe.toPath(),outside.toPath());
        assertNull(loader.load(game,256));
        Game browser=new Game("browser","Browser",root.toURI().toString(),Game.WINE_FILE_BROWSER,".",Collections.emptyList(),"",0);
        assertNull(loader.load(browser,256));
    }
}
