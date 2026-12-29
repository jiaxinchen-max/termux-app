package com.termux.ui.activity;

import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.*;
import android.view.*;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.*;
import androidx.activity.result.contract.ActivityResultContracts;
import com.termux.ui.ide.agent.*;
import java.util.*;

/** View binding only: draft and outstanding picker work belong to the conversation. */
final class IdeAgentAttachmentComposer implements AutoCloseable {
    private final Context context;private final EditText prompt;private final LinearLayout entries;
    private IdeAgentAttachments.Draft draft;private androidx.appcompat.app.AlertDialog pdfDialog;
    private ActivityResultLauncher<Intent> picker;
    private final Runnable observer=this::render;private boolean changing,closed;
    IdeAgentAttachmentComposer(Context context,EditText prompt,LinearLayout parent){
        this.context=context;this.prompt=prompt;entries=new LinearLayout(context);entries.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll=new ScrollView(context){@Override protected void onMeasure(int width,int height){super.onMeasure(width,MeasureSpec.makeMeasureSpec(dp(130),MeasureSpec.AT_MOST));}};scroll.setFillViewport(false);scroll.addView(entries);parent.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
        prompt.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){if(!changing&&draft!=null)draft.prompt=s.toString();}public void afterTextChanged(Editable e){}});
    }
    void bind(IdeAgentClient client){try{IdeAgentAttachments.Draft next=IdeAgentAttachments.draft(client.transcriptDirectory());if(next==draft)return;if(draft!=null)draft.unlisten(observer);if(picker!=null){picker.unregister();picker=null;}if(pdfDialog!=null){pdfDialog.dismiss();pdfDialog=null;}draft=next;draft.listen(observer);registerPicker();changing=true;prompt.setText(draft.prompt);changing=false;render();}catch(Exception error){Toast.makeText(context,error.getMessage(),Toast.LENGTH_LONG).show();}}
    boolean hasAttachments(){return draft!=null&&!draft.entries().isEmpty();}
    boolean importing(){return draft!=null&&(draft.busy||draft.pdf!=null);}
    IdeAgentAttachments.Message message(String text)throws Exception{if(importing())throw new java.io.IOException("附件仍在导入，请稍候");return IdeAgentAttachments.message(draft.conversation,text,draft.entries());}
    void sent(){draft.sent();}
    void discard(){if(draft!=null)draft.discardDraft();}
    private void registerPicker(){
        Activity activity=activity(context);if(!(activity instanceof ComponentActivity))return;
        IdeAgentAttachments.Draft target=draft;Context app=context.getApplicationContext();
        picker=((ComponentActivity)activity).getActivityResultRegistry().register("agent-attachment-"+target.conversation.getName(),new ActivityResultContracts.StartActivityForResult(),result->{
            target.returning=false;
            if(result.getResultCode()==Activity.RESULT_OK&&result.getData()!=null){Intent data=result.getData();List<Uri> selected=new ArrayList<>();if(data.getClipData()!=null){for(int i=0;i<data.getClipData().getItemCount()&&i<9;i++)selected.add(data.getClipData().getItemAt(i).getUri());}else if(data.getData()!=null)selected.add(data.getData());target.add(app,selected);}
            target.refresh();
        });
    }
    void choose(boolean images){
        IdeAgentAttachments.Draft target=draft;if(target==null||target.deleted||importing())return;
        if(picker==null){Toast.makeText(context,"当前页面不支持系统文件选择器",Toast.LENGTH_LONG).show();return;}
        try{target.returning=true;Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType(images?"image/*":"*/*").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_ALLOW_MULTIPLE,true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);picker.launch(intent);}
        catch(Exception error){target.returning=false;Toast.makeText(context,error.getMessage(),Toast.LENGTH_LONG).show();}
    }
    private void render(){
        if(closed||draft==null)return;entries.removeAllViews();
        for(IdeAgentAttachments.Entry entry:draft.entries()){
            LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);
            if(!entry.images.isEmpty()){
                ImageView thumbnail=new ImageView(context);thumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);thumbnail.setContentDescription(entry.name);row.addView(thumbnail,new LinearLayout.LayoutParams(dp(40),dp(40)));
                // Derived previews are at most 2048px; decode thumbnails away from the UI thread.
                java.util.concurrent.CompletableFuture.supplyAsync(()->{android.graphics.BitmapFactory.Options options=new android.graphics.BitmapFactory.Options();options.inSampleSize=16;return android.graphics.BitmapFactory.decodeFile(entry.images.get(0).getPath(),options);}).thenAccept(bitmap->new Handler(Looper.getMainLooper()).post(()->{if(!closed&&thumbnail.isAttachedToWindow())thumbnail.setImageBitmap(bitmap);else if(bitmap!=null)bitmap.recycle();}));
            }
            TextView label=new TextView(context);label.setText(entry.name+" · "+Math.max(1,entry.bytes/1024)+" KB");label.setTextSize(12);label.setMaxLines(2);label.setEllipsize(TextUtils.TruncateAt.MIDDLE);row.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            String note=entry.note.isEmpty()?"发送到当前模型作为用户附件":entry.note;androidx.appcompat.widget.TooltipCompat.setTooltipText(label,note);label.setOnClickListener(v->new FrostedDialogBuilder(context).setTitle(entry.name).setMessage(note).setPositiveButton(android.R.string.ok,null).show());
            ImageButton remove=new ImageButton(context);remove.setImageResource(android.R.drawable.ic_menu_close_clear_cancel);remove.setBackgroundColor(android.graphics.Color.TRANSPARENT);remove.setContentDescription("移除附件 "+entry.name);remove.setOnClickListener(v->draft.remove(entry));row.addView(remove,new LinearLayout.LayoutParams(dp(36),dp(36)));entries.addView(row);
        }
        if(draft.busy){TextView status=new TextView(context);status.setText("正在导入附件…");status.setTextSize(12);entries.addView(status);}
        if(!draft.error.isEmpty()){TextView error=new TextView(context);error.setText(draft.error);error.setTextSize(12);error.setTextColor(0xffb3261e);entries.addView(error);}
        entries.setVisibility(entries.getChildCount()==0?View.GONE:View.VISIBLE);
        if(draft.pdf!=null&&pdfDialog==null){
            IdeAgentAttachments.Draft target=draft;IdeAgentAttachments.Prepared pdf=target.pdf;EditText range=new EditText(context);range.setSingleLine();range.setHint("例如 1-3,5，最多 20 页");if(pdf.pages<=20)range.setText(pdf.pages==1?"1":"1-"+pdf.pages);
            pdfDialog=new FrostedDialogBuilder(context).setTitle(pdf.name+" · 共 "+pdf.pages+" 页").setView(range).setPositiveButton("附加所选页",null).setNegativeButton(android.R.string.cancel,(d,w)->target.cancelPdf(context)).create();
            pdfDialog.setOnCancelListener(d->target.cancelPdf(context));pdfDialog.setOnDismissListener(d->pdfDialog=null);pdfDialog.setOnShowListener(d->pdfDialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{try{IdeAgentAttachments.pages(range.getText().toString(),pdf.pages);pdfDialog.dismiss();target.pages(context,range.getText().toString());}catch(Exception error){range.setError(error.getMessage());}}));pdfDialog.show();
        }
    }
    static Activity activity(Context context){while(context instanceof ContextWrapper){if(context instanceof Activity)return (Activity)context;Context next=((ContextWrapper)context).getBaseContext();if(next==context)break;context=next;}return context instanceof Activity?(Activity)context:null;}
    private int dp(int value){return Math.round(value*context.getResources().getDisplayMetrics().density);}
    @Override public void close(){closed=true;if(picker!=null){picker.unregister();picker=null;}if(draft!=null){draft.prompt=prompt.getText().toString();draft.unlisten(observer);}if(pdfDialog!=null){pdfDialog.setOnCancelListener(null);pdfDialog.dismiss();pdfDialog=null;}}
}
