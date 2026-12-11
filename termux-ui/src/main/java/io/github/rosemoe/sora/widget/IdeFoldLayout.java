package io.github.rosemoe.sora.widget;

import android.util.SparseArray;
import io.github.rosemoe.sora.text.*;
import io.github.rosemoe.sora.util.IntPair;
import io.github.rosemoe.sora.widget.layout.*;
import java.util.Arrays;

/** Host-only bridge around pinned Sora Layout. UTF-16 positions and Content stay original. */
public final class IdeFoldLayout implements Layout {
    public interface HiddenLines {
        boolean hidden(int line);
        int revision();
        void changed(int start,int startColumn,int oldEnd,int oldEndColumn,int newEnd,int newEndColumn);
    }
    private final CodeEditor editor;
    private final Layout base;
    private final HiddenLines folds;
    private int revision=-1,baseCount=-1,lineCount=-1;
    private int[] visible={0},mapped={0};
    private IdeFoldLayout(CodeEditor editor,HiddenLines folds){this.editor=editor;this.base=editor.layout;this.folds=folds;}
    public static void unwrap(CodeEditor editor){if(editor.layout instanceof IdeFoldLayout)editor.layout=((IdeFoldLayout)editor.layout).base;}
    public static void attach(CodeEditor editor,HiddenLines folds){
        if(editor.layout!=null&&!(editor.layout instanceof IdeFoldLayout))editor.layout=new IdeFoldLayout(editor,folds);
    }
    public static void refresh(CodeEditor editor){
        editor.getRenderContext().invalidateRenderNodes();editor.getRenderer().updateTimestamp();
        editor.getEventHandler().scrollBy(0,0);editor.requestLayout();editor.invalidate();
    }
    private void rows(){
        int count=base.getRowCount(),lines=editor.getText().getLineCount(),version=folds.revision();
        if(count==baseCount&&lines==lineCount&&version==revision)return;
        baseCount=count;lineCount=lines;revision=version;
        int[] shown=new int[Math.max(1,count)];mapped=new int[Math.max(1,count)];int size=0;
        for(int i=0;i<count;i++){
            if(!folds.hidden(base.getLineNumberForRow(i)))shown[size++]=i;
            mapped[i]=Math.max(0,size-1);
        }
        visible=Arrays.copyOf(shown,Math.max(1,size));
    }
    private int baseRow(int row){rows();return visible[Math.max(0,Math.min(row,visible.length-1))];}
    private int visibleRow(int row){rows();return mapped[Math.max(0,Math.min(row,mapped.length-1))];}
    @Override public int getRowCount(){rows();return visible.length;}
    @Override public int getLineNumberForRow(int row){return base.getLineNumberForRow(baseRow(row));}
    @Override public Row getRowAt(int row){return base.getRowAt(baseRow(row));}
    @Override public RowIterator obtainRowIterator(int initial,SparseArray<ContentLine> preloaded){
        return new RowIterator(){int row=initial;public boolean hasNext(){return row<getRowCount();}
            public Row next(){return getRowAt(row++);}public void reset(){row=initial;}};
    }
    @Override public int getLayoutWidth(){return base.getLayoutWidth();}
    @Override public int getLayoutHeight(){return getRowCount()*editor.getRowHeight();}
    @Override public long getCharPositionForLayoutOffset(float x,float y){
        int height=editor.getRowHeight(),row=Math.max(0,(int)(y/height));
        return base.getCharPositionForLayoutOffset(x,(baseRow(row)+.5f)*height);
    }
    @Override public float[] getCharLayoutOffset(int line,int column,float[] dest){
        float[] point=base.getCharLayoutOffset(line,column,dest);
        int row=Math.max(0,Math.round(point[0]/editor.getRowHeight())-1);
        point[0]=(visibleRow(row)+1)*editor.getRowHeight();return point;
    }
    @Override public int getRowCountForLine(int line){return folds.hidden(line)?0:base.getRowCountForLine(line);}
    @Override public int getRowIndexForPosition(int index){return visibleRow(base.getRowIndexForPosition(index));}
    private long move(int line,int column,int direction){
        int index=editor.getText().getCharIndex(line,column),row=getRowIndexForPosition(index);
        int target=Math.max(0,Math.min(getRowCount()-1,row+direction));
        if(target==row)return IntPair.pack(line,column);
        float[] point=base.getCharLayoutOffset(line,column);
        return getCharPositionForLayoutOffset(point[1],(target+.5f)*editor.getRowHeight());
    }
    @Override public long getUpPosition(int line,int column){return move(line,column,-1);}
    @Override public long getDownPosition(int line,int column){return move(line,column,1);}
    @Override public void beforeReplace(Content text){base.beforeReplace(text);}
    @Override public void beforeModification(Content text){base.beforeModification(text);}
    @Override public void afterInsert(Content text,int sl,int sc,int el,int ec,CharSequence value){
        folds.changed(sl,sc,sl,sc,el,ec);revision=-1;base.afterInsert(text,sl,sc,el,ec,value);
    }
    @Override public void afterDelete(Content text,int sl,int sc,int el,int ec,CharSequence value){
        folds.changed(sl,sc,el,ec,sl,sc);revision=-1;base.afterDelete(text,sl,sc,el,ec,value);
    }
    @Override public void destroyLayout(){base.destroyLayout();}
}
