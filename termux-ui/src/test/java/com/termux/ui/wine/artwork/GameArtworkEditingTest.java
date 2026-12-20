package com.termux.ui.wine.artwork;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.RectF;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import com.termux.ui.R;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.ui.wine.data.GameRepository;
import com.termux.ui.wine.domain.Game;
import java.io.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30,qualifiers="mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class GameArtworkEditingTest {
    private Context context;
    private FileGameRepository games;
    private GameArtworkStore store;
    private GameArtworkEditor editor;
    private Game game;
    @Before public void setup() throws Exception {
        context=new ContextThemeWrapper(RuntimeEnvironment.getApplication(),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        games=new FileGameRepository(new GameStoragePaths(context.getFilesDir()).getLibraryDirectory());
        store=new GameArtworkStore(context.getFilesDir());editor=new GameArtworkEditor(games,store);
        game=new Game("cover-test","Game","file:///games","game.exe",".",Arrays.asList("--a"),"",10,5);
        games.save(game);
    }
    private InputStream png(int color) {
        Bitmap bitmap=Bitmap.createBitmap(40,30,Bitmap.Config.ARGB_8888);bitmap.eraseColor(color);
        ByteArrayOutputStream output=new ByteArrayOutputStream();bitmap.compress(Bitmap.CompressFormat.PNG,100,output);bitmap.recycle();
        return new ByteArrayInputStream(output.toByteArray());
    }
    private int color() throws Exception {
        return new GameArtworkLoader(store).load(games.find(game.getId()).get(),100).getPixel(0,0);
    }
    @Test public void replacementReadsLatestRecordAndOnlyChangesTheCover() throws Exception {
        Game latest=game.withLaunchDetails("Renamed","Bin",Arrays.asList("--new")).withLastPlayedAt(200);
        new FileGameRepository(new GameStoragePaths(context.getFilesDir()).getLibraryDirectory()).save(latest);
        Game saved=editor.replace(game.getId(),png(Color.GREEN));
        assertEquals("Renamed",saved.getName());assertEquals("Bin",saved.getWorkingDirectory());
        assertEquals(Arrays.asList("--new"),saved.getArguments());assertEquals(200,saved.getLastPlayedAt());
        assertEquals(5,saved.getCreatedAt());assertEquals(game.getRootUri(),saved.getRootUri());
        assertEquals(GameArtworkReference.forGame(game.getId()),saved.getArtworkUri());
        assertEquals(Color.GREEN,color());
        editor.replace(game.getId(),png(Color.BLUE));
        assertEquals(Color.BLUE,color()); // Stable URI must not retain decoded old content.
        Game removed=editor.remove(game.getId());assertEquals("",removed.getArtworkUri());
        assertNull(new GameArtworkLoader(store).load(removed,100));
    }
    @Test public void failedRepositoryPublicationRestoresOldCover() throws Exception {
        editor.replace(game.getId(),png(Color.RED));
        GameRepository failing=new GameRepository() {
            public List<Game> list() throws IOException{return games.list();}
            public Optional<Game> find(String id)throws IOException{return games.find(id);}
            public void save(Game value)throws IOException{throw new IOException("disk full");}
            public void delete(String id)throws IOException{games.delete(id);}
        };
        try {new GameArtworkEditor(failing,store).replace(game.getId(),png(Color.BLUE));fail();}
        catch(IOException expected){assertEquals("disk full",expected.getMessage());}
        assertEquals(Color.RED,color());
        try {new GameArtworkEditor(failing,store).remove(game.getId());fail();}
        catch(IOException expected) { }
        assertEquals(Color.RED,color());
    }
    @Test public void invalidImageAndDeletedGameCannotReplaceOrResurrectRecords() throws Exception {
        editor.replace(game.getId(),png(Color.RED));
        try{editor.replace(game.getId(),new ByteArrayInputStream(new byte[]{1,2,3}));fail();}
        catch(IOException expected) { }
        assertEquals(Color.RED,color());
        games.delete(game.getId());
        try{editor.replace(game.getId(),png(Color.GREEN));fail();}
        catch(IOException expected){assertEquals("game_not_found",expected.getMessage());}
        assertFalse(games.find(game.getId()).isPresent());
    }
    @Test public void allFourPresentationSurfacesShowEveryCornerWithoutStretching() {
        Bitmap image=Bitmap.createBitmap(100,100,Bitmap.Config.ARGB_8888);image.eraseColor(Color.RED);
        for(int y=0;y<12;y++)for(int x=0;x<12;x++) {
            image.setPixel(x,y,Color.GREEN);image.setPixel(99-x,y,Color.BLUE);
            image.setPixel(x,99-y,Color.YELLOW);image.setPixel(99-x,99-y,Color.MAGENTA);
        }
        int[][] layouts={{R.layout.item_local_game,R.id.local_game_cover},
            {R.layout.item_local_game_list,R.id.local_game_cover},
            {R.layout.dialog_game_launch,R.id.game_launch_sheet_cover},
            {R.layout.activity_game_detail,R.id.game_detail_cover}};
        for(int[] layout:layouts) {
            View container=LayoutInflater.from(context).inflate(layout[0],null,false);
            ImageView view=container.findViewById(layout[1]);
            GameArtworkPresentation.show(view,image,true);
            view.measure(View.MeasureSpec.makeMeasureSpec(200,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(56,View.MeasureSpec.EXACTLY));view.layout(0,0,200,56);
            Bitmap rendered=Bitmap.createBitmap(200,56,Bitmap.Config.ARGB_8888);view.draw(new Canvas(rendered));
            RectF bounds=new RectF(0,0,100,100);view.getImageMatrix().mapRect(bounds);
            assertEquals(bounds.width(),bounds.height(),.01f);
            assertTrue(bounds.left>=0 && bounds.top>=0);
            assertTrue(bounds.right<=200-view.getPaddingLeft()-view.getPaddingRight()+.1f);
            assertTrue(bounds.bottom<=56-view.getPaddingTop()-view.getPaddingBottom()+.1f);
            for(int corner:new int[]{Color.GREEN,Color.BLUE,Color.YELLOW,Color.MAGENTA})
                assertTrue("Missing corner in layout "+layout[0],contains(rendered,corner));
            GameArtworkPresentation.show(view,image,false);assertEquals(0,view.getPaddingTop());
            GameArtworkPresentation.show(view,null,false);assertTrue(view.getPaddingTop()>0);
        }
    }
    private boolean contains(Bitmap image,int color) {
        for(int y=0;y<image.getHeight();y++)for(int x=0;x<image.getWidth();x++)
            if(image.getPixel(x,y)==color)return true;
        return false;
    }
}
