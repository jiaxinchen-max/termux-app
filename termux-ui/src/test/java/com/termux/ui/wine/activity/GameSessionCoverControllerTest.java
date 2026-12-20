package com.termux.ui.wine.activity;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatActivity;
import com.termux.ui.R;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.artwork.*;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.domain.Game;
import java.io.*;
import java.util.*;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Exercises the real editor/save pipeline from a captured source file; PixelCopy needs a device. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE) @LooperMode(LooperMode.Mode.PAUSED)
public class GameSessionCoverControllerTest {
    private ActivityController<AppCompatActivity> host;
    private AppCompatActivity activity;
    private FrameLayout root;
    private LinearLayout menu;
    private GameSessionCoverController controller;
    private FileGameRepository games;
    private Game game;
    private File draft;

    @Before public void setup() throws Exception {
        host=Robolectric.buildActivity(AppCompatActivity.class);activity=host.get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);host.setup().visible();
        root=new FrameLayout(activity);menu=new LinearLayout(activity);root.addView(menu);
        activity.setContentView(root);
        games=new FileGameRepository(new GameStoragePaths(activity.getFilesDir()).getLibraryDirectory());
        game=new Game("test-game","Game","file:///games","game.exe",".",Collections.emptyList(),"",10,5);
        games.save(game);
        File dir=new File(activity.getCacheDir(),"game-cover-drafts");assertTrue(dir.mkdirs()||dir.isDirectory());
        draft=new File(dir,"task-1-"+UUID.randomUUID()+".png");
        Bitmap image=Bitmap.createBitmap(800,600,Bitmap.Config.ARGB_8888);image.eraseColor(Color.BLUE);
        for(int y=300;y<600;y++)for(int x=400;x<800;x++)image.setPixel(x,y,Color.RED);
        try(FileOutputStream output=new FileOutputStream(draft)){assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,output));}
        image.recycle();
    }
    @After public void close() {if(controller!=null)controller.close(false);host.pause().stop().destroy();}

    private Bundle state() {
        Bundle edit=new Bundle();edit.putString("task","task-1");edit.putString("game",game.getId());
        edit.putString("file",draft.getName());edit.putInt("mode",2);
        edit.putFloatArray("selection",new float[]{.5f,.5f,1,1});
        Bundle result=new Bundle();result.putBundle("game-cover-draft",edit);return result;
    }
    private void open(Bundle state) {
        controller=new GameSessionCoverController(activity,root,menu,null,"task-1",game.getId(),()->{},()->true,state);
    }
    private void layout() {
        root.measure(View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY));root.layout(0,0,800,600);
    }
    private void await(BooleanSupplier ready) throws Exception {
        for(int i=0;i<500;i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();layout();
            if(ready.getAsBoolean())return;
            Thread.sleep(10);
        }
        fail("Editor did not reach expected state");
    }
    @Test public void sourceCropSavesExactlyThePreviewedPixelsAndLatestGameMetadata() throws Exception {
        open(state());await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        games.save(game.withLaunchDetails("Changed","Bin",Arrays.asList("--new")).withLastPlayedAt(250));
        ((Button)root.findViewById(R.id.game_cover_save)).performClick();
        await(()->!controller.isEditing());
        Game updated=games.find(game.getId()).get();
        Bitmap saved=new GameArtworkLoader(new GameArtworkStore(activity.getFilesDir())).load(updated,1600);
        assertNotNull(saved);assertEquals(400,saved.getWidth());assertEquals(300,saved.getHeight());
        assertEquals(Color.RED,saved.getPixel(0,0));assertEquals(Color.RED,saved.getPixel(399,299));
        assertEquals("Changed",updated.getName());assertEquals(250,updated.getLastPlayedAt());
        assertEquals("Bin",updated.getWorkingDirectory());assertEquals(5,updated.getCreatedAt());
        assertFalse(draft.exists());
        new FileGameRepository(new GameStoragePaths(activity.getFilesDir()).getLibraryDirectory())
            .updateLastPlayedAt(game.getId(),900);
        assertEquals(updated.getArtworkUri(),games.find(game.getId()).get().getArtworkUri());
    }
    @Test public void cancellingConsumesBackAndNeverChangesTheSavedCover() throws Exception {
        open(state());await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        assertTrue(controller.back());assertFalse(controller.back());
        assertFalse(draft.exists());assertEquals("",games.find(game.getId()).get().getArtworkUri());
    }
    @Test public void recreationKeepsTheSameNormalizedSelectionAndCleansItOnCancel() throws Exception {
        open(state());await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        ArtworkCropView first=root.findViewById(R.id.game_cover_crop_preview);int[] expected=first.pixels();
        Bundle state=new Bundle();controller.saveState(state);controller.close(true);
        assertTrue(draft.isFile());
        open(state);await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        ArtworkCropView second=root.findViewById(R.id.game_cover_crop_preview);
        assertArrayEquals(expected,second.pixels());controller.back();assertFalse(draft.exists());
    }
    @Test public void mismatchedTaskCannotRestoreAnUnrelatedScreenshot() throws Exception {
        Bundle state=state();state.getBundle("game-cover-draft").putString("task","other-task");
        open(state);assertFalse(controller.isEditing());
        assertFalse(root.findViewById(R.id.game_cover_capture).isEnabled());
    }
    @Test public void previewGesturesDoNotReachTheGameBelowAndTaskEndCancelsEditing() throws Exception {
        final int[] received={0};View game=new View(activity);game.setOnTouchListener((v,e)->{received[0]++;return true;});
        root.addView(game,0,new FrameLayout.LayoutParams(-1,-1));
        open(state());await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        root.dispatchTouchEvent(MotionEvent.obtain(0,0,MotionEvent.ACTION_DOWN,400,250,0));
        root.dispatchTouchEvent(MotionEvent.obtain(0,20,MotionEvent.ACTION_MOVE,430,270,0));
        root.dispatchTouchEvent(MotionEvent.obtain(0,40,MotionEvent.ACTION_UP,430,270,0));
        assertEquals(0,received[0]);
        controller.taskEnded();assertFalse(controller.isEditing());assertFalse(draft.exists());
    }

    @Test public void editorControlsFitPortraitAndLandscapeAndRenderTheirActualPreview() throws Exception {
        open(state());await(()->root.findViewById(R.id.game_cover_crop_preview)!=null);
        for(int[] size:new int[][]{{360,640},{800,360}}) {
            root.measure(View.MeasureSpec.makeMeasureSpec(size[0],View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(size[1],View.MeasureSpec.EXACTLY));
            root.layout(0,0,size[0],size[1]);
            View save=root.findViewById(R.id.game_cover_save);
            assertTrue(save.isShown());assertTrue(save.getWidth()>0);
            assertTrue(save.getRight()<=size[0]);
            ArtworkCropView preview=root.findViewById(R.id.game_cover_crop_preview);
            assertTrue(preview.getHeight()>0);
            assertArrayEquals(new int[]{400,300,800,600},preview.pixels());
            String target=System.getProperty("game.cover.evidence");
            if(target!=null) {
                File dir=new File(target);assertTrue(dir.mkdirs()||dir.isDirectory());
                Bitmap rendered=Bitmap.createBitmap(size[0],size[1],Bitmap.Config.ARGB_8888);
                root.draw(new android.graphics.Canvas(rendered));
                try(FileOutputStream output=new FileOutputStream(new File(dir,"crop-"+size[0]+"x"+size[1]+".png"))) {
                    assertTrue(rendered.compress(Bitmap.CompressFormat.PNG,100,output));
                }
                rendered.recycle();
            }
        }
    }
}
