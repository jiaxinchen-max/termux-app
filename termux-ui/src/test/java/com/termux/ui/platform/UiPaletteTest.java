package com.termux.ui.platform;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.ContextThemeWrapper;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.ColorUtils;
import com.termux.ui.R;
import com.termux.ui.ide.IdeEditorColors;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=26)
public class UiPaletteTest {
    private Context context(boolean dark){
        Context app=RuntimeEnvironment.getApplication();Configuration config=new Configuration(app.getResources().getConfiguration());
        config.uiMode=(config.uiMode&~Configuration.UI_MODE_NIGHT_MASK)|(dark?Configuration.UI_MODE_NIGHT_YES:Configuration.UI_MODE_NIGHT_NO);
        return new ContextThemeWrapper(app.createConfigurationContext(config),R.style.Theme_TermuxLocalGames_DayNight_NoActionBar);
    }
    @Test public void originalPalettesAndNewChoicesHaveDistinctBackgrounds(){
        UiThemePreference[] choices={UiThemePreference.LIGHT,UiThemePreference.CREAM,UiThemePreference.DARK,UiThemePreference.GLOSSY_BLACK};
        int[] expected={0xfff3ece3,0xfffffaf2,0xff17110d,0xff000000};
        for(int i=0;i<choices.length;i++){
            Context c=context(i>=2);choices[i].save(c);UiThemePreference.applyPalette(c);
            assertEquals(expected[i],ContextCompat.getColor(c,R.color.local_games_background));
            assertEquals(expected[i],ContextCompat.getColor(c,R.color.local_games_terminal_background));
            assertEquals(expected[i],IdeEditorColors.defaults(c).getColor(EditorColorScheme.WHOLE_BACKGROUND));
            assertTrue(ColorUtils.calculateContrast(ContextCompat.getColor(c,R.color.local_games_on_surface),expected[i])>=4.5);
            assertTrue(ColorUtils.calculateContrast(ContextCompat.getColor(c,R.color.local_games_on_surface_secondary),expected[i])>=4.5);
            assertEquals(16,c.getResources().getIntArray(R.array.local_games_terminal_ansi).length);
            if(choices[i]==UiThemePreference.GLOSSY_BLACK){
                for(int id:new int[]{R.color.local_games_surface,R.color.local_games_surface_high,R.color.local_games_dialog_surface,R.color.ide_agent_composer_surface,R.color.ide_action_popup_surface,R.color.local_games_session_backdrop})assertEquals(0xff000000,ContextCompat.getColor(c,id));
                assertEquals(0xffffffff,ContextCompat.getColor(c,R.color.local_games_terminal_text));
                assertEquals(0xffffffff,ContextCompat.getColor(c,R.color.local_games_primary));
            }
        }
    }
    @Test public void switchingBackResetsPaletteAndDrawableInflationUsesTheme(){
        Context c=context(false);UiThemePreference.CREAM.save(c);UiThemePreference.applyPalette(c);
        Drawable popup=ContextCompat.getDrawable(c,R.drawable.ide_bg_action_popup);assertNotNull(popup);
        assertEquals(0xfffffdf8,((GradientDrawable)popup).getColor().getDefaultColor());
        Context dialog=new ContextThemeWrapper(c,R.style.ThemeOverlay_TermuxLocalGames_Dialog);
        assertEquals(0xff302820,ContextCompat.getColor(dialog,R.color.local_games_on_surface));
        UiThemePreference.LIGHT.save(c);UiThemePreference.applyPalette(c);
        assertEquals(0xfff3ece3,ContextCompat.getColor(c,R.color.local_games_background));
        assertEquals(0xffa8651f,ContextCompat.getColor(c,R.color.local_games_primary));
    }
}
