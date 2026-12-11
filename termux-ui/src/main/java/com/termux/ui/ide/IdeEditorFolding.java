package com.termux.ui.ide;

import android.graphics.*;
import io.github.rosemoe.sora.event.ClickEvent;
import io.github.rosemoe.sora.widget.IdeFoldLayout;
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme;
import java.util.*;

/** Small gutter controller; folded lines exist unchanged in Sora Content and undo history. */
final class IdeEditorFolding implements IdeFoldLayout.HiddenLines {
    private final IdeCodeEditor editor;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private List<IdeFoldRegions.Region> regions=Collections.emptyList();
    private BitSet hidden=new BitSet();
    private boolean enabled,defaultComments,initialized;
    private int revision;
    IdeEditorFolding(IdeCodeEditor editor){
        this.editor=editor;
        editor.subscribeEvent(ClickEvent.class,(event,unsubscribe)->{
            float left=editor.foldingGutterStart(),x=event.getX()+(editor.isLineNumberPinned()?0:editor.getOffsetX());
            if(enabled&&x>=left&&x<left+width()&&toggle(event.getLine()))event.intercept();
        });
    }
    float width(){return enabled?18*editor.getResources().getDisplayMetrics().density:0;}
    void configure(boolean enabled,boolean comments){
        boolean newlyDefault=comments&&!defaultComments;this.enabled=enabled;defaultComments=comments;
        if(newlyDefault)for(IdeFoldRegions.Region r:regions)if(r.comment)r.collapsed=true;
        if(enabled)IdeFoldLayout.attach(editor,this);else IdeFoldLayout.unwrap(editor);
        rebuild();
    }
    void reset(){regions=Collections.emptyList();hidden.clear();initialized=false;revision++;}
    void regions(List<IdeFoldRegions.Region> next){
        Map<String,Boolean> previous=new HashMap<>();
        for(IdeFoldRegions.Region r:regions)previous.put(r.key(),r.collapsed);
        for(IdeFoldRegions.Region r:next)r.collapsed=previous.getOrDefault(r.key(),!initialized&&defaultComments&&r.comment);
        regions=next;initialized=true;rebuild();
        // Navigation and restored carets must always land on visible text.
        reveal(editor.getCursor().getLeftLine());reveal(editor.getCursor().getRightLine());
    }
    boolean toggle(int line){
        if(!enabled)return false;
        for(IdeFoldRegions.Region r:regions)if(r.start==line){
            r.collapsed=!r.collapsed;
            if(r.collapsed && (inside(r,editor.getCursor().getLeftLine())||inside(r,editor.getCursor().getRightLine())))
                editor.setSelection(r.start,Math.min(editor.getText().getColumnCount(r.start),r.column));
            rebuild();return true;
        }
        return false;
    }
    private boolean inside(IdeFoldRegions.Region r,int line){return line>r.start&&line<=r.end;}
    void reveal(int line){
        if(!enabled||!hidden.get(line))return;
        for(IdeFoldRegions.Region r:regions)if(r.collapsed&&inside(r,line))r.collapsed=false;
        rebuild();
    }
    private void rebuild(){
        hidden=new BitSet();
        if(enabled)for(IdeFoldRegions.Region r:regions)if(r.collapsed)hidden.set(r.start+1,r.end+1);
        revision++;editor.setHardwareAcceleratedDrawAllowed(hidden.isEmpty());
        IdeFoldLayout.refresh(editor);
    }
    @Override public boolean hidden(int line){return enabled&&hidden.get(line);}
    @Override public int revision(){return revision;}
    @Override public void changed(int start,int startColumn,int oldEnd,int oldEndColumn,int newEnd,int newEndColumn){
        int delta=newEnd-oldEnd;
        List<IdeFoldRegions.Region> adjusted=new ArrayList<>();
        for(IdeFoldRegions.Region r:regions){
            if(r.start>oldEnd||r.start==oldEnd&&r.column>=oldEndColumn){
                int column=r.start==oldEnd?newEndColumn+r.column-oldEndColumn:r.column;
                IdeFoldRegions.Region shifted=new IdeFoldRegions.Region(r.start+delta,column,r.end+delta,r.comment);
                shifted.collapsed=r.collapsed;adjusted.add(shifted);
            }else if(r.start>start&&r.start<=oldEnd)continue;
            else if(r.end<start)adjusted.add(r);
            else {
                IdeFoldRegions.Region touched=new IdeFoldRegions.Region(r.start,r.column,Math.max(r.start,r.end+delta),r.comment);
                adjusted.add(touched); // Editing a delimiter or hidden range expands it before the next scan.
            }
        }
        regions=adjusted;hidden=new BitSet();
        if(enabled)for(IdeFoldRegions.Region r:regions)if(r.collapsed)hidden.set(r.start+1,r.end+1);
        revision++;
    }
    void draw(Canvas canvas){
        if(!enabled)return;
        paint.setColor(editor.getColorScheme().getColor(EditorColorScheme.LINE_NUMBER));
        paint.setStrokeWidth(editor.getResources().getDisplayMetrics().density*1.3f);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeCap(Paint.Cap.ROUND);
        Set<Integer> drawn=new HashSet<>();float width=width();
        int first=editor.getFirstVisibleLine(),last=editor.getLastVisibleLine();
        float x=editor.foldingGutterStart()+width/2-(editor.isLineNumberPinned()?0:editor.getOffsetX());
        for(IdeFoldRegions.Region r:regions){
            if(r.start>last)break;
            if(r.start<first)continue;
            if(r.start>=editor.getText().getLineCount()||hidden(r.start)||!drawn.add(r.start))continue;
            float y=editor.getCharOffsetY(r.start,0)-editor.getRowHeight()/2f;
            if(y < -editor.getRowHeight()||y>editor.getHeight()+editor.getRowHeight())continue;
            float d=width*.18f;
            if(r.collapsed){canvas.drawLine(x-d/2,y-d,x+d/2,y,paint);canvas.drawLine(x+d/2,y,x-d/2,y+d,paint);}
            else {canvas.drawLine(x-d,y-d/2,x,y+d/2,paint);canvas.drawLine(x,y+d/2,x+d,y-d/2,paint);}
            if(r.collapsed){
                float end=editor.getCharOffsetX(r.start,editor.getText().getColumnCount(r.start))+8;
                float baseline=editor.getCharOffsetY(r.start,editor.getText().getColumnCount(r.start))-editor.getRowHeight()/2f;
                paint.setStyle(Paint.Style.FILL);paint.setTextSize(editor.getTextSizePx()*.85f);
                canvas.drawText(" …",end,baseline+editor.getTextSizePx()*.3f,paint);paint.setStyle(Paint.Style.STROKE);
            }
        }
    }
}
