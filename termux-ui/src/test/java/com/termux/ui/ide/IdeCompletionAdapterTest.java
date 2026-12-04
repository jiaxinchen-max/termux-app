package com.termux.ui.ide;

import android.content.*;
import android.content.res.Configuration;
import android.view.*;
import android.widget.*;
import io.github.rosemoe.sora.lang.completion.CompletionItem;
import io.github.rosemoe.sora.text.Content;
import io.github.rosemoe.sora.widget.CodeEditor;
import io.github.rosemoe.sora.widget.component.EditorAutoCompletion;
import java.util.Collections;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class) @Config(sdk = 26)
public class IdeCompletionAdapterTest {
    @Test public void independentTypeApiColorsRecycleAndLargeFontRows() {
        Context base=RuntimeEnvironment.getApplication();Configuration large=new Configuration(base.getResources().getConfiguration());large.fontScale=2;
        Context context=base.createConfigurationContext(large);IdeCodeEditor editor=new IdeCodeEditor(context);
        try{
            editor.getColorScheme().setColor(IdeEditorColors.COMPLETION_TEXT_TYPE,0xff123456);editor.getColorScheme().setColor(IdeEditorColors.COMPLETION_TEXT_API,0xff654321);
            IdeCompletionSnapshot.Edit edit=new IdeCompletionSnapshot.Edit(0,0,"setForeground","(Drawable)void",-1,"","METHOD",new IdeCompletionSnapshot.ApiInfo(23,28,34));
            IdeCompletionItem item=new IdeCompletionItem(edit){public void performCompletion(CodeEditor e,Content c,int l,int col){}};
            IdeCompletionAdapter adapter=new IdeCompletionAdapter();adapter.attachValues(editor.getComponent(EditorAutoCompletion.class),Collections.singletonList(item));
            ListView parent=new ListView(context);View row=adapter.getView(0,null,parent);row.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));row.layout(0,0,600,row.getMeasuredHeight());
            TextView type=row.findViewById(com.termux.ui.R.id.ide_completion_type),api=row.findViewById(com.termux.ui.R.id.ide_completion_api);
            assertEquals("METHOD",type.getText().toString());assertTrue(api.getText().toString().contains("23"));assertEquals(0xff123456,type.getCurrentTextColor());assertEquals(0xff654321,api.getCurrentTextColor());
            assertEquals(View.VISIBLE,api.getVisibility());assertTrue("API text clipped",api.getBottom()<=adapter.getItemHeight());
            adapter.attachValues(editor.getComponent(EditorAutoCompletion.class),Collections.singletonList(new CompletionItem("plain","plain detail"){public void performCompletion(CodeEditor e,Content c,int l,int col){}}));
            View reused=adapter.getView(0,row,parent);assertSame(row,reused);assertEquals(View.GONE,api.getVisibility());assertEquals(View.GONE,type.getVisibility());assertEquals("",api.getText().toString());
        }finally{editor.release();}
    }
    @Test public void longResourcePathsCannotWrapBeyondAdvertisedPopupRowHeight() {
        check(RuntimeEnvironment.getApplication());
    }
    @Test public void accessibilityFontScaleKeepsBothLinesInsideAdvertisedHeight() {
        Context context = RuntimeEnvironment.getApplication();
        Configuration large = new Configuration(context.getResources().getConfiguration()); large.fontScale = 2;
        check(context.createConfigurationContext(large));
    }
    private void check(Context context) {
        IdeCodeEditor editor = new IdeCodeEditor(context);
        try {
            String name = "@string/very_long_resource_name_for_completion";
            String path = "/data/user/0/com.termux/files/home/projects/long-project-name/app/src/main/res/values/long_resource_filename.xml";
            IdeCompletionAdapter adapter = new IdeCompletionAdapter();
            adapter.attachValues(editor.getComponent(EditorAutoCompletion.class), Collections.singletonList(new CompletionItem(name, path) {
                @Override public void performCompletion(CodeEditor e, Content c, int line, int column) { }
            }));
            View row = adapter.getView(0, null, new ListView(context));
            row.measure(View.MeasureSpec.makeMeasureSpec((int)(160 * context.getResources().getDisplayMetrics().density), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            assertTrue("Natural row height exceeds popup estimate", row.getMeasuredHeight() <= adapter.getItemHeight());
            assertEquals(adapter.getItemHeight(), row.getLayoutParams().height);
            TextView label = row.findViewById(io.github.rosemoe.sora.R.id.result_item_label);
            TextView detail = row.findViewById(io.github.rosemoe.sora.R.id.result_item_desc);
            assertEquals(1, label.getMaxLines()); assertEquals(1, detail.getMaxLines());
            assertEquals(path, detail.getText().toString()); assertTrue(row.getContentDescription().toString().contains(path));
        } finally { editor.release(); }
    }
}
