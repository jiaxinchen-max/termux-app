package com.termux.ui.ide;

import android.text.TextUtils;
import android.view.*;
import android.widget.TextView;
import android.widget.FrameLayout;
import android.graphics.Typeface;
import com.termux.ui.R;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import io.github.rosemoe.sora.lang.completion.CompletionItem;
import io.github.rosemoe.sora.widget.component.*;
import java.util.List;

/** Pinned AndroidIDE row hierarchy, sharing Sora's popup height/selection contract. */
final class IdeCompletionAdapter extends EditorCompletionAdapter {
    private int rowHeight;
    private Typeface iconTypeface=Typeface.MONOSPACE;
    @Override public void attachValues(EditorAutoCompletion window, List<CompletionItem> items) {
        super.attachValues(window, items);iconTypeface=window.getEditor().getTypefaceText();
        android.util.DisplayMetrics metrics = getContext().getResources().getDisplayMetrics();
        rowHeight = (int)Math.ceil(45 * Math.max(metrics.density, metrics.scaledDensity));
        if (!items.isEmpty()) {
            // The host theme may supply a line-height larger than the explicit text size.
            int samplePosition=0;
            for(int i=0;i<items.size();i++)if(items.get(i) instanceof IdeCompletionItem&&((IdeCompletionItem)items.get(i)).api!=null){samplePosition=i;break;}
            View sample = bind(samplePosition,null,new FrameLayout(getContext()),false);
            sample.measure(View.MeasureSpec.makeMeasureSpec((int)(320 * metrics.density), View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            rowHeight = Math.max(rowHeight, sample.getMeasuredHeight());
        }
    }
    @Override public int getItemHeight() { return rowHeight; }
    @Override protected View getView(int position, View view, ViewGroup parent, boolean selected) {
        View row = bind(position,view,parent,selected);
        ViewGroup.LayoutParams params = row.getLayoutParams(); params.height = getItemHeight(); row.setLayoutParams(params);
        return row;
    }
    private View bind(int position,View row,ViewGroup parent,boolean selected){
        if(row==null)row=LayoutInflater.from(getContext()).inflate(R.layout.ide_completion_item,parent,false);
        CompletionItem item=getItem(position);
        TextView label = row.findViewById(io.github.rosemoe.sora.R.id.result_item_label);
        TextView detail = row.findViewById(io.github.rosemoe.sora.R.id.result_item_desc);
        TextView type=row.findViewById(R.id.ide_completion_type),api=row.findViewById(R.id.ide_completion_api),icon=row.findViewById(R.id.ide_completion_icon);
        label.setSingleLine(true); label.setEllipsize(TextUtils.TruncateAt.END);
        detail.setSingleLine(true); detail.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        label.setText(item.label);detail.setText(item.desc);detail.setVisibility(TextUtils.isEmpty(item.desc)?View.GONE:View.VISIBLE);
        String kind=item instanceof IdeCompletionItem?((IdeCompletionItem)item).type:"";
        String info=item instanceof IdeCompletionItem&&((IdeCompletionItem)item).api!=null?((IdeCompletionItem)item).api.text(getContext()):"";
        type.setText(kind);type.setVisibility(kind.isEmpty()?View.GONE:View.VISIBLE);
        api.setText(info);api.setVisibility(info.isEmpty()?View.GONE:View.VISIBLE);
        icon.setText(kind.isEmpty()?"":kind.substring(0,1));icon.setTypeface(iconTypeface,Typeface.BOLD);
        label.setTextColor(getThemeColor(EditorColorScheme.COMPLETION_WND_TEXT_PRIMARY));icon.setTextColor(label.getCurrentTextColor());
        detail.setTextColor(getThemeColor(EditorColorScheme.COMPLETION_WND_TEXT_SECONDARY));
        type.setTextColor(getThemeColor(IdeEditorColors.COMPLETION_TEXT_TYPE));api.setTextColor(getThemeColor(IdeEditorColors.COMPLETION_TEXT_API));
        row.setBackgroundColor(selected?getThemeColor(EditorColorScheme.COMPLETION_WND_ITEM_CURRENT):0);
        row.setTag(position);
        row.setContentDescription(item.label+"\n"+item.desc+(kind.isEmpty()?"":"\n"+kind)+(info.isEmpty()?"":"\n"+info));
        return row;
    }
}
