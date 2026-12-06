package com.termux.ui.ide;

import android.content.*;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedDialogBuilder;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Android-only editing surface. GTK/Qt libraries, project code and X11 are never loaded here. */
@androidx.annotation.RequiresApi(26)
public final class IdeLinuxUiDesigner {
    public static final class Pending {
        public final IdeDiagnosticsSnapshot receipt;
        public final IdeLinuxUiDocument model;
        public String sourceDraft;
        public int tab;
        public String propertyPath;
        public Map<String,String> propertyDraft;
        public Pending(IdeDiagnosticsSnapshot receipt)throws Exception {
            this.receipt=receipt;model=new IdeLinuxUiDocument(receipt.text);
        }
    }
    private static final class Drag {
        final String kind,path;
        Drag(String kind,String path){this.kind=kind;this.path=path;}
    }
    private interface Work { void run()throws Exception; }
    private final Context context;
    private final Pending pending;
    private final IdeLinuxUiDocument model;
    private final Consumer<String> apply;
    private final Runnable cancel;
    private final LinearLayout page,body;
    private final TextView status,selection;
    private final ImageButton undo,redo;
    private final Spinner palette;
    private final AlertDialog dialog;
    private AlertDialog child;
    private EditText source;
    private boolean dismissed;

    public IdeLinuxUiDesigner(Context context,Pending pending,Consumer<String> apply,Runnable cancel){
        this.context=context;this.pending=pending;model=pending.model;this.apply=apply;this.cancel=cancel;
        body=column();body.setBackgroundColor(color(R.color.local_games_dialog_surface));
        LinearLayout toolbar=row();
        icon(toolbar,android.R.string.cancel,R.drawable.ide_ic_close,this::close);
        undo=icon(toolbar,R.string.ide_undo,R.drawable.ide_ic_undo,()->run(model::undo));
        redo=icon(toolbar,R.string.ide_redo,R.drawable.ide_ic_redo,()->run(model::redo));
        TextView title=label(model.framework==IdeLinuxUiDocument.Framework.QT?"Qt Widgets":"GTK 3");toolbar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        ImageButton more=icon(toolbar,R.string.ide_designer_options,R.drawable.ide_ic_more_horizontal,null);more.setOnClickListener(this::options);
        icon(toolbar,R.string.ide_designer_apply,R.drawable.local_games_ic_check,this::apply);
        body.addView(toolbar);
        LinearLayout tabs=row();
        button(tabs,R.string.ide_linux_ui_design,()->tab(0));button(tabs,R.string.ide_designer_code_mode,()->tab(1));button(tabs,R.string.ide_designer_hierarchy,()->tab(2));
        body.addView(tabs);
        LinearLayout tools=row();palette=new Spinner(context);palette.setContentDescription(context.getString(R.string.ide_linux_ui_palette));
        palette.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,IdeLinuxUiDocument.PALETTE));
        tools.addView(palette,new LinearLayout.LayoutParams(0,dp(48),1));
        ImageButton add=icon(tools,R.string.ide_designer_add,R.drawable.local_games_ic_add,()->run(()->add(String.valueOf(palette.getSelectedItem()),parentForAdd(),Integer.MAX_VALUE)));
        add.setOnLongClickListener(v->{drag(v,new Drag(String.valueOf(palette.getSelectedItem()),null));return true;});
        icon(tools,R.string.ide_designer_properties,R.drawable.local_games_ic_edit,this::properties);
        body.addView(tools);
        selection=label("");selection.setTextSize(12);selection.setOnClickListener(v->properties());body.addView(selection);
        page=column();body.addView(page,new LinearLayout.LayoutParams(-1,0,1));
        status=label(context.getString(R.string.ide_linux_ui_approximate));status.setTextSize(11);status.setMaxLines(3);body.addView(status);
        dialog=builder().create();dialog.setCancelable(false);
        dialog.setOnKeyListener((d,key,event)->{if(key==KeyEvent.KEYCODE_BACK){if(event.getAction()==KeyEvent.ACTION_UP)close();return true;}return false;});
        dialog.setOnShowListener(d->{
            dialog.setContentView(body);Window window=dialog.getWindow();if(window!=null){window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);window.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(color(R.color.local_games_dialog_surface)));window.setLayout(-1,-1);window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);}
            refresh();if(pending.propertyDraft!=null)properties();
        });dialog.show();
    }
    private FrostedDialogBuilder builder(){return new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog);}
    private int color(int id){return context.getColor(id)|0xff000000;}
    private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout result=new LinearLayout(context);result.setOrientation(LinearLayout.VERTICAL);return result;}
    private LinearLayout row(){LinearLayout result=new LinearLayout(context);result.setOrientation(LinearLayout.HORIZONTAL);result.setGravity(Gravity.CENTER_VERTICAL);return result;}
    private TextView label(String text){TextView view=new TextView(context);view.setText(text);view.setTextColor(color(R.color.local_games_on_surface));view.setPadding(dp(8),dp(4),dp(8),dp(4));return view;}
    private ImageButton icon(LinearLayout row,int description,int drawable,Runnable action){
        ImageButton button=new ImageButton(context);button.setImageResource(drawable);button.setContentDescription(context.getString(description));
        button.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.local_games_on_surface)));button.setBackgroundColor(Color.TRANSPARENT);
        if(action!=null)button.setOnClickListener(v->action.run());row.addView(button,new LinearLayout.LayoutParams(dp(48),dp(48)));return button;
    }
    private void button(LinearLayout row,int text,Runnable action){Button button=new Button(context);button.setText(text);button.setTextSize(12);button.setOnClickListener(v->action.run());row.addView(button,new LinearLayout.LayoutParams(0,dp(48),1));}
    private void options(View anchor){
        PopupMenu menu=new PopupMenu(context,anchor);
        menu.getMenu().add(R.string.ide_linux_ui_move_up).setOnMenuItemClickListener(i->{run(()->model.reorder(model.selected(),-1));return true;});
        menu.getMenu().add(R.string.ide_linux_ui_move_down).setOnMenuItemClickListener(i->{run(()->model.reorder(model.selected(),1));return true;});
        menu.getMenu().add(R.string.ide_linux_ui_move_to).setOnMenuItemClickListener(i->{moveTo();return true;});
        menu.getMenu().add(R.string.ide_linux_ui_delete).setOnMenuItemClickListener(i->{remove();return true;});
        menu.show();
    }
    private boolean acceptSource(){
        if(pending.sourceDraft==null)return true;
        try{model.replace(pending.sourceDraft);pending.sourceDraft=null;return true;}
        catch(Exception error){error(error);return false;}
    }
    private void tab(int tab){
        if(tab!=1&&!acceptSource())return;
        pending.tab=tab;refresh();
    }
    private void run(Work work){
        if(!acceptSource())return;
        try{work.run();refresh();}catch(Exception error){error(error);}
    }
    private void error(Exception error){String message=error.getMessage();status.setText(message==null?error.getClass().getSimpleName():message);Toast.makeText(context,status.getText(),Toast.LENGTH_LONG).show();}
    private void refresh(){
        if(dismissed)return;page.removeAllViews();source=null;
        undo.setEnabled(model.canUndo());redo.setEnabled(model.canRedo());
        selection.setText(model.type(model.selected())+" · "+model.name(model.selected()));
        status.setText(R.string.ide_linux_ui_approximate);
        if(pending.tab==1){
            source=new EditText(context);source.setContentDescription(context.getString(R.string.ide_linux_ui_source));source.setGravity(Gravity.TOP|Gravity.START);source.setTextSize(12);source.setTypeface(android.graphics.Typeface.MONOSPACE);
            source.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            source.setHorizontallyScrolling(true);
            source.setFilters(new android.text.InputFilter[]{(input,start,end,dest,dstart,dend)->{
                if(dest.length()-(dend-dstart)+(end-start)<=IdeLinuxUiDocument.LIMIT)return null;
                status.setText(R.string.ide_linux_ui_too_large);Toast.makeText(context,R.string.ide_linux_ui_too_large,Toast.LENGTH_LONG).show();
                return dest.subSequence(dstart,dend);
            }});
            source.setText(pending.sourceDraft==null?model.xml():pending.sourceDraft);
            source.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){pending.sourceDraft=s.toString();}public void afterTextChanged(android.text.Editable value){}});
            page.addView(source,new LinearLayout.LayoutParams(-1,-1));return;
        }
        if(pending.tab==2){
            ScrollView scroll=new ScrollView(context);LinearLayout tree=column();
            for(IdeLinuxUiDocument.Item item:model.items()){
                TextView row=label(indent(item.depth)+item.type+" · "+item.name+(item.supported?"":" ⚠"));row.setMinHeight(dp(48));row.setSelected(item.path.equals(model.selected()));
                if(row.isSelected())row.setBackgroundColor(color(R.color.local_games_surface));
                row.setOnClickListener(v->{model.select(item.path);refresh();});row.setOnLongClickListener(v->{drag(v,new Drag(null,item.path));return true;});drop(row,item.path);tree.addView(row);
            }scroll.addView(tree);page.addView(scroll,new LinearLayout.LayoutParams(-1,-1));return;
        }
        HorizontalScrollView horizontal=new HorizontalScrollView(context);ScrollView vertical=new ScrollView(context);
        FrameLayout canvas=new FrameLayout(context);canvas.setPadding(dp(12),dp(12),dp(12),dp(12));canvas.setBackgroundColor(0xffe6e6e6);
        View form=render("");int rootHeight=number(model.properties("").get("height"),0);if(rootHeight>0)form.setMinimumHeight(dp(Math.min(rootHeight,900)));int width=number(model.properties("").get("width"),360);width=width<=0?360:Math.min(width,900);
        canvas.addView(form,new FrameLayout.LayoutParams(dp(width),-2));vertical.addView(canvas);horizontal.addView(vertical);page.addView(horizontal,new LinearLayout.LayoutParams(-1,-1));
    }
    private String indent(int depth){StringBuilder text=new StringBuilder();for(int i=0;i<depth;i++)text.append("  ");return text.toString();}
    private View render(String path){
        boolean container=model.container(path);FrameLayout tile=container?new FrameLayout(context):new FrameLayout(context){@Override public boolean onInterceptTouchEvent(android.view.MotionEvent event){return true;}};
        tile.setContentDescription("ui:"+model.name(path));tile.setPadding(dp(3),dp(3),dp(3),dp(3));
        GradientDrawable border=new GradientDrawable();border.setColor(Color.WHITE);border.setCornerRadius(dp(3));border.setStroke(dp(path.equals(model.selected())?2:1),path.equals(model.selected())?0xff1976d2:0xffbbbbbb);tile.setBackground(border);
        tile.setOnClickListener(v->select(path));tile.setOnLongClickListener(v->{drag(v,new Drag(null,path));return true;});drop(tile,path);
        Map<String,String> values=model.properties(path);String type=model.type(path),text=values.getOrDefault("text",type);
        if(container){
            LinearLayout content=column();TextView header=previewLabel(type+" · "+model.name(path)+(values.getOrDefault("text","").isEmpty()?"":" · "+values.get("text")));header.setTextSize(10);header.setTextColor(0xff666666);
            header.setOnClickListener(v->select(path));header.setOnLongClickListener(v->{drag(v,new Drag(null,path));return true;});content.addView(header);
            LinearLayout layout=model.horizontal(path)?row():column();int margin=clamp(number(values.get("margin"),4),0,64);layout.setPadding(dp(margin),dp(margin),dp(margin),dp(margin));
            List<String> children=model.childPaths(path);int spacing=clamp(number(values.get("spacing"),6),0,64);
            for(String child:children){
                View preview=render(child);Map<String,String> props=model.properties(child);
                int width=number(props.get("width"),0),height=number(props.get("height"),0);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(width>0?dp(Math.min(width,900)):(model.horizontal(path)?-2:-1),height>0?dp(Math.min(height,700)):-2);
                if(model.horizontal(path))params.rightMargin=dp(spacing);else params.bottomMargin=dp(spacing);layout.addView(preview,params);
            }
            if(children.isEmpty()){TextView empty=previewLabel(context.getString(R.string.ide_linux_ui_drop));empty.setMinHeight(dp(48));layout.addView(empty);}
            content.addView(layout);tile.addView(content);
        }else{
            View widget;
            if(!model.supported(path)){TextView unknown=previewLabel(context.getString(R.string.ide_linux_ui_unsupported,type));unknown.setMinHeight(dp(48));widget=unknown;}
            else if(type.equals("QPushButton")||type.equals("GtkButton")){Button button=new Button(context);button.setText(text);button.setTextColor(Color.BLACK);widget=button;}
            else if(type.equals("QLineEdit")||type.equals("GtkEntry")){EditText entry=new EditText(context);entry.setText(text);entry.setHint(values.getOrDefault("placeholder",""));entry.setTextColor(Color.BLACK);entry.setHintTextColor(0xff777777);entry.setFocusable(false);widget=entry;}
            else if(type.equals("QCheckBox")||type.equals("GtkCheckButton")){CheckBox check=new CheckBox(context);check.setText(text);check.setTextColor(Color.BLACK);check.setChecked(truth(values.get("checked")));widget=check;}
            else if(type.equals("QRadioButton")||type.equals("GtkRadioButton")){RadioButton radio=new RadioButton(context);radio.setText(text);radio.setTextColor(Color.BLACK);radio.setChecked(truth(values.get("checked")));widget=radio;}
            else if(type.equals("QProgressBar")||type.equals("GtkProgressBar")){ProgressBar progress=new ProgressBar(context,null,android.R.attr.progressBarStyleHorizontal);progress.setMax(100);try{progress.setProgress((int)(Double.parseDouble(values.getOrDefault("value","0"))*(model.framework==IdeLinuxUiDocument.Framework.GTK?100:1)));}catch(NumberFormatException ignored){}widget=progress;}
            else {TextView label=previewLabel(type.contains("Combo")?"▾ "+values.getOrDefault("items",type).split("\n",-1)[0]:text);String alignment=values.getOrDefault("alignment","");if(alignment.equals("Qt::AlignCenter")||alignment.equals("Qt::AlignHCenter")||alignment.equals("0.5"))label.setGravity(Gravity.CENTER);else if(alignment.equals("Qt::AlignRight")||alignment.equals("1"))label.setGravity(Gravity.END);widget=label;}
            widget.setEnabled(!"false".equalsIgnoreCase(values.get("enabled")));widget.setClickable(false);widget.setLongClickable(false);widget.setFocusable(false);
            tile.addView(widget,new FrameLayout.LayoutParams(-1,-2));
        }
        return tile;
    }
    private static boolean truth(String value){return "true".equalsIgnoreCase(value)||"1".equals(value);}
    private TextView previewLabel(String text){TextView label=label(text);label.setTextColor(Color.BLACK);return label;}
    private int number(String value,int fallback){try{return Integer.parseInt(value);}catch(Exception ignored){return fallback;}}
    private static int clamp(int n,int min,int max){return Math.max(min,Math.min(n,max));}
    private void select(String path){model.select(path);refresh();}
    private void drag(View view,Drag data){view.startDragAndDrop(ClipData.newPlainText("Linux UI",""),new View.DragShadowBuilder(view),data,0);}
    private void drop(View view,String path){view.setOnDragListener((v,event)->{
        if(!(event.getLocalState() instanceof Drag))return false;
        if(event.getAction()==DragEvent.ACTION_DROP){
            Drag data=(Drag)event.getLocalState();run(()->{
                String parent=path;int at=Integer.MAX_VALUE;
                if(!model.container(parent)){parent=parentPath(path);at=model.childPaths(parent).indexOf(path)+1;}
                if(data.kind!=null)add(data.kind,parent,at);else {
                    // Drop-after indices are computed before removing the dragged sibling.
                    String oldParent=parentPath(data.path);if(oldParent.equals(parent)&&model.childPaths(parent).indexOf(data.path)<at)at--;
                    model.move(data.path,parent,at);
                }
            });return true;
        }return true;
    });}
    private String parentForAdd(){String path=model.selected();while(!model.container(path)&&!path.isEmpty())path=parentPath(path);return path;}
    private static String parentPath(String path){int slash=path.lastIndexOf('/');return slash<0?"":path.substring(0,slash);}
    private void add(String kind,String parent,int at)throws Exception {model.add(parent,kind,at);pending.tab=0;}
    private void remove(){
        if(!acceptSource())return;
        child=builder().setTitle(R.string.ide_linux_ui_delete).setMessage(model.name(model.selected())).setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->run(()->model.remove(model.selected()))).show();
    }
    private void moveTo(){
        if(!acceptSource())return;
        List<String> paths=new ArrayList<>(),labels=new ArrayList<>();for(IdeLinuxUiDocument.Item item:model.items())if(model.container(item.path)&&!item.path.equals(model.selected())){paths.add(item.path);labels.add(item.type+" · "+item.name);}
        child=builder().setTitle(R.string.ide_linux_ui_move_to).setItems(labels.toArray(new String[0]),(d,w)->run(()->model.move(model.selected(),paths.get(w),Integer.MAX_VALUE))).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void properties(){
        if(!acceptSource())return;
        String path=pending.propertyPath==null?model.selected():pending.propertyPath;Map<String,String> values=pending.propertyDraft==null?model.properties(path):pending.propertyDraft;if(values.isEmpty()){status.setText(R.string.ide_linux_ui_source_only);return;}
        pending.propertyPath=path;pending.propertyDraft=new LinkedHashMap<>(values);
        LinearLayout fields=column();Map<String,Supplier<String>> readers=new LinkedHashMap<>();
        for(Map.Entry<String,String> entry:values.entrySet()){
            String key=entry.getKey(),value=entry.getValue();fields.addView(label(propertyLabel(key)));
            if(key.equals("enabled")||key.equals("checked")){
                CheckBox check=new CheckBox(context);check.setChecked(truth(value));check.setContentDescription(propertyLabel(key));fields.addView(check);readers.put(key,()->truth(value)==check.isChecked()?value:Boolean.toString(check.isChecked()));
                check.setOnCheckedChangeListener((button,checked)->pending.propertyDraft.put(key,truth(value)==checked?value:Boolean.toString(checked)));
            }else if(key.equals("orientation")){
                Spinner orientation=new Spinner(context);List<String> options=Arrays.asList("vertical","horizontal");orientation.setAdapter(new ArrayAdapter<>(context,android.R.layout.simple_spinner_dropdown_item,options));orientation.setSelection(Math.max(0,options.indexOf(value)));orientation.setContentDescription(propertyLabel(key));fields.addView(orientation);readers.put(key,()->String.valueOf(orientation.getSelectedItem()));
                orientation.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){public void onNothingSelected(AdapterView<?> parent){}public void onItemSelected(AdapterView<?> parent,View view,int position,long id){if(pending.propertyDraft!=null)pending.propertyDraft.put(key,options.get(position));}});
            }else{
                EditText input=new EditText(context);input.setContentDescription(propertyLabel(key));input.setText(value);input.setTextSize(14);input.setSingleLine(!key.equals("text")&&!key.equals("items"));
                if(Arrays.asList("width","height","spacing","margin","value").contains(key))input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL|android.text.InputType.TYPE_NUMBER_FLAG_SIGNED);
                fields.addView(input);readers.put(key,()->input.getText().toString());
                input.addTextChangedListener(new android.text.TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(pending.propertyDraft!=null)pending.propertyDraft.put(key,s.toString());}public void afterTextChanged(android.text.Editable value){}});
            }
        }
        ScrollView scroll=new ScrollView(context);scroll.addView(fields);
        child=builder().setTitle(R.string.ide_designer_properties).setView(scroll).setNegativeButton(android.R.string.cancel,(d,w)->clearPropertyDraft()).setPositiveButton(android.R.string.ok,null).create();
        child.setOnCancelListener(d->clearPropertyDraft());
        child.setOnShowListener(d->child.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            Map<String,String> updated=new LinkedHashMap<>();for(Map.Entry<String,Supplier<String>> entry:readers.entrySet())updated.put(entry.getKey(),entry.getValue().get());
            try{model.properties(path,updated);clearPropertyDraft();child.dismiss();refresh();}catch(Exception error){error(error);}
        }));child.show();
    }
    private void clearPropertyDraft(){pending.propertyDraft=null;pending.propertyPath=null;}
    private String propertyLabel(String key){
        switch(key){
            case "name":return context.getString(R.string.ide_linux_ui_property_name);
            case "text":return context.getString(R.string.ide_linux_ui_property_text);
            case "width":return context.getString(R.string.ide_linux_ui_property_width);
            case "height":return context.getString(R.string.ide_linux_ui_property_height);
            case "spacing":return context.getString(R.string.ide_linux_ui_property_spacing);
            case "margin":return context.getString(R.string.ide_linux_ui_property_margin);
            case "orientation":return context.getString(R.string.ide_linux_ui_property_orientation);
            case "alignment":return context.getString(R.string.ide_linux_ui_property_alignment);
            case "enabled":return context.getString(R.string.ide_linux_ui_property_enabled);
            case "checked":return context.getString(R.string.ide_linux_ui_property_checked);
            case "value":return context.getString(R.string.ide_linux_ui_property_value);
            case "placeholder":return context.getString(R.string.ide_linux_ui_property_placeholder);
            case "items":return context.getString(R.string.ide_linux_ui_property_items);
            default:return key;
        }
    }
    private void apply(){if(acceptSource())apply.accept(model.xml());}
    private void close(){
        if(model.changed()||pending.sourceDraft!=null&&!pending.sourceDraft.equals(model.xml()))
            child=builder().setTitle(R.string.ide_linux_ui_discard).setNegativeButton(android.R.string.cancel,null).setPositiveButton(R.string.ide_linux_ui_discard,(d,w)->cancel.run()).show();
        else cancel.run();
    }
    /** Detach Views only; the retained Pending owns the draft and history across recreation. */
    public void dismiss(){if(dismissed)return;dismissed=true;if(child!=null)child.dismiss();dialog.dismiss();}
}
