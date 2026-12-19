package com.termux.ui.activity;

import android.app.Dialog;
import android.view.View;
import com.termux.ui.R;
import com.termux.ui.databinding.ItemLocalGameBinding;
import com.termux.ui.wine.artwork.*;
import com.termux.ui.wine.data.*;
import com.termux.ui.wine.domain.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk=30) @LooperMode(LooperMode.Mode.PAUSED)
public class GameCardSummaryTest {
    private LocalGamesActivity activity;
    private ExecutorService executor;
    private Game game;
    @Before public void setup() {
        activity=Robolectric.buildActivity(LocalGamesActivity.class).get();
        activity.setTheme(R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
        activity.getDelegate().installViewFactory();
        ReflectionHelpers.setField(activity,"libraryBackends",Collections.singletonMap("card-game",GameRuntimeBackendType.GLIBC_TERMUX_BOX));
        ReflectionHelpers.setField(activity,"libraryWines",Collections.singletonMap("card-game","Wine 10.0"));
        ReflectionHelpers.setField(activity,"libraryDirectX",Collections.singletonMap("card-game","DXVK GPL Async 2.7.1-1"));
        ReflectionHelpers.setField(activity,"artworkLoader",new GameArtworkLoader(new GameArtworkStore(activity.getFilesDir()),activity));
        executor=ReflectionHelpers.getField(activity,"libraryExecutor");
        game=new Game("card-game","Card game",activity.getFilesDir().toURI().toString(),"missing.exe",".",Collections.emptyList(),"",0);
    }
    @After public void cleanup() throws Exception {
        executor.submit(()->{}).get(10,TimeUnit.SECONDS);
        for(Dialog dialog:ShadowDialog.getShownDialogs())dialog.dismiss();
        executor.shutdownNow();
    }
    @Test public void gridAndListShowD3dInsteadOfDirectoryPermissionText() {
        for(int layout:new int[]{R.layout.item_local_game,R.layout.item_local_game_list}) {
            ItemLocalGameBinding row=ItemLocalGameBinding.bind(activity.getLayoutInflater().inflate(layout,null,false));
            ReflectionHelpers.callInstanceMethod(activity,"renderGameRow",ClassParameter.from(ItemLocalGameBinding.class,row),
                ClassParameter.from(GameLibraryItem.class,new GameLibraryItem(game,GameAccessState.PERMISSION_LOST)),ClassParameter.from(int.class,0));
            assertEquals(activity.getString(R.string.local_game_card_d3d,"DXVK GPL Async 2.7.1-1"),row.localGameAccessStatus.getText().toString());
            assertEquals("Wine: Wine 10.0",row.localGameWine.getText().toString());
        }
    }
    @Test public void launchSheetStillBlocksLostDirectoryPermission() {
        ReflectionHelpers.callInstanceMethod(activity,"showLaunchPresentation",
            ClassParameter.from(GameLibraryItem.class,new GameLibraryItem(game,GameAccessState.PERMISSION_LOST)));
        Dialog dialog=ShadowDialog.getLatestDialog();assertNotNull(dialog);
        assertFalse(dialog.findViewById(R.id.game_launch_sheet_start).isEnabled());
        assertFalse(dialog.findViewById(R.id.game_launch_sheet_desktop).isEnabled());
    }
}
