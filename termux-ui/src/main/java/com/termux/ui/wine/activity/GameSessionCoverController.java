package com.termux.ui.wine.activity;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import com.termux.ui.R;
import com.termux.ui.activity.FrostedMenuRow;
import com.termux.ui.activity.WindowInsetsPadding;
import com.termux.ui.data.GameStoragePaths;
import com.termux.ui.wine.artwork.ArtworkCropView;
import com.termux.ui.wine.artwork.GameArtworkEditor;
import com.termux.ui.wine.artwork.GameArtworkPresentation;
import com.termux.ui.wine.artwork.GameArtworkStore;
import com.termux.ui.wine.data.FileGameRepository;
import com.termux.x11.X11SessionView;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;

/** One bounded cover edit. Game process ownership stays with the existing orchestrator. */
final class GameSessionCoverController {
    private static final String STATE = "game-cover-draft";
    private final AppCompatActivity activity;
    private final FrameLayout root;
    private final X11SessionView display;
    private final String taskId, gameId;
    private final Runnable closeDrawer;
    private final BooleanSupplier live;
    private final File directory;
    private final FileGameRepository games;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> new Thread(r, "GameCoverIo"));
    private final View entry;
    private boolean connected, recordExists, saving;
    private volatile boolean closed;
    private int generation;
    private LinearLayout overlay, ratios;
    private FrameLayout preview;
    private Button cancel, reset, save;
    private ArtworkCropView crop;
    private Bitmap image;
    private File draft;
    private CompletableFuture<Bitmap> capture;

    GameSessionCoverController(AppCompatActivity activity, FrameLayout root, LinearLayout menu,
            X11SessionView display, String taskId, String gameId, Runnable closeDrawer,
            BooleanSupplier live, Bundle state) {
        this.activity=activity; this.root=root; this.display=display;
        this.taskId=taskId; this.gameId=gameId; this.closeDrawer=closeDrawer; this.live=live;
        directory=new File(activity.getCacheDir(), "game-cover-drafts");
        games=new FileGameRepository(new GameStoragePaths(activity.getFilesDir()).getLibraryDirectory());
        entry=FrostedMenuRow.add(activity,menu,activity.getString(R.string.game_cover_capture),null,1,true,v->capture());
        entry.setId(R.id.game_cover_capture);
        entry.setTooltipText(activity.getString(R.string.game_cover_capture_hint));
        updateEntry();
        worker.execute(()->{
            boolean exists=false;
            try { exists=games.find(gameId).isPresent(); } catch(IOException ignored) { }
            File[] old=directory.listFiles();
            if(old!=null) for(File file:old)
                if(file.lastModified()<System.currentTimeMillis()-24*60*60*1000L) file.delete();
            boolean found=exists;
            activity.runOnUiThread(()->{if(!closed){recordExists=found;updateEntry();}});
        });
        Bundle saved=state==null?null:state.getBundle(STATE);
        if(saved!=null && taskId.equals(saved.getString("task")) && gameId.equals(saved.getString("game"))) {
            String name=saved.getString("file", "");
            if(name.matches(java.util.regex.Pattern.quote(taskId)+"-[a-f0-9-]{36}\\.png")) {
                File source=new File(directory,name);
                if(source.isFile()) {
                    draft=source;
                    showOverlay();
                    int token=++generation;
                    worker.execute(()->{
                        Bitmap restored=null;
                        try { restored=decode(source); } catch(IOException | RuntimeException | OutOfMemoryError ignored) { }
                        Bitmap loaded=restored;
                        activity.runOnUiThread(()->{
                            if(!current(token)){if(loaded!=null)loaded.recycle();return;}
                            if(loaded==null){fail(R.string.game_cover_capture_failed);return;}
                            openImage(loaded,saved.getInt("mode"),saved.getFloatArray("selection"));
                        });
                    });
                }
            }
        }
    }

    void connection(boolean value) { connected=value; updateEntry(); }

    private void updateEntry() {
        boolean enabled=connected && recordExists && overlay==null && live.getAsBoolean() && !closed;
        entry.setEnabled(enabled);
        entry.setAlpha(enabled?1f:.5f);
    }

    private void capture() {
        if(!entry.isEnabled() || overlay!=null) return;
        closeDrawer.run();
        InputMethodManager keyboard=(InputMethodManager)activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if(keyboard!=null) keyboard.hideSoftInputFromWindow(display.getWindowToken(),0);
        showOverlay();
        int token=++generation;
        display.postOnAnimation(()->{
            if(!current(token)) return;
            capture=display.captureFrame(1600);
            capture.whenComplete((bitmap,error)->activity.runOnUiThread(()->{
                if(!current(token) || !connected) {
                    if(bitmap!=null)bitmap.recycle();
                    if(current(token))fail(R.string.game_cover_capture_failed);
                    return;
                }
                if(error!=null || bitmap==null) {fail(R.string.game_cover_capture_failed);return;}
                // Persist the bounded source before editing so recreation never parcels a Bitmap.
                worker.execute(()->{
                    File source=new File(directory,taskId+"-"+UUID.randomUUID()+".png");
                    boolean written=false;
                    try { write(bitmap,source); written=true; } catch(IOException | RuntimeException | OutOfMemoryError ignored) { }
                    boolean success=written;
                    activity.runOnUiThread(()->{
                        if(!current(token)) {bitmap.recycle();source.delete();return;}
                        if(!success){bitmap.recycle();source.delete();fail(R.string.game_cover_capture_failed);return;}
                        draft=source;
                        openImage(bitmap,0,null);
                    });
                });
            }));
        });
    }

    private void showOverlay() {
        overlay=new LinearLayout(activity);
        overlay.setId(R.id.game_cover_editor);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setBackgroundColor(ContextCompat.getColor(activity,R.color.local_games_surface) | 0xff000000);
        overlay.setClickable(true); overlay.setFocusableInTouchMode(true);
        overlay.setOnKeyListener((view,key,event) -> key != android.view.KeyEvent.KEYCODE_BACK);
        LinearLayout toolbar=new LinearLayout(activity);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        cancel=button(toolbar,android.R.string.cancel, v->cancel());
        TextView title=new TextView(activity); title.setText(R.string.game_cover_crop_title);
        title.setTextColor(ContextCompat.getColor(activity,R.color.local_games_on_surface));
        title.setSingleLine(); title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        toolbar.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1));
        reset=button(toolbar,R.string.game_cover_reset,v->{if(crop!=null)crop.reset();});
        save=button(toolbar,R.string.game_cover_save,v->save());save.setId(R.id.game_cover_save);
        overlay.addView(toolbar);
        preview=new FrameLayout(activity); preview.setBackgroundColor(Color.BLACK);
        overlay.addView(preview,new LinearLayout.LayoutParams(-1,0,1));
        ProgressBar progress=new ProgressBar(activity);
        preview.addView(progress,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER));
        ratios=new LinearLayout(activity);
        int[] labels={R.string.game_cover_ratio_card,R.string.game_cover_ratio_original,R.string.game_cover_ratio_free};
        for(int i=0;i<labels.length;i++) {
            final int mode=i;
            Button b=button(ratios,labels[i],v->{if(crop!=null){crop.setMode(mode);selectRatio();}});
            b.setLayoutParams(new LinearLayout.LayoutParams(0,dp(48),1));
        }
        overlay.addView(ratios);
        reset.setEnabled(false);save.setEnabled(false);ratios.setVisibility(View.GONE);
        root.addView(overlay,new FrameLayout.LayoutParams(-1,-1));
        WindowInsetsPadding.apply(overlay,true,true,true,true);
        overlay.requestFocus(); updateEntry();
    }

    private Button button(LinearLayout parent,int text,View.OnClickListener action) {
        Button button=new androidx.appcompat.widget.AppCompatButton(activity,null,androidx.appcompat.R.attr.borderlessButtonStyle);
        button.setText(text);button.setTextSize(13);button.setAllCaps(false);
        button.setMinWidth(0);button.setMinimumWidth(0);button.setPadding(dp(12),0,dp(12),0);
        button.setTextColor(ContextCompat.getColor(activity,R.color.local_games_primary_text));
        button.setOnClickListener(action);parent.addView(button,new LinearLayout.LayoutParams(-2,dp(48)));
        return button;
    }

    private void openImage(Bitmap bitmap,int mode,float[] selection) {
        image=bitmap;
        preview.removeAllViews();
        crop=new ArtworkCropView(activity,bitmap,GameArtworkPresentation.cardAspect(activity));
        crop.setId(R.id.game_cover_crop_preview);
        crop.restore(mode,selection);
        preview.addView(crop,new FrameLayout.LayoutParams(-1,-1));
        reset.setEnabled(true);save.setEnabled(true);ratios.setVisibility(View.VISIBLE);selectRatio();
    }

    private void selectRatio() {
        for(int i=0;i<ratios.getChildCount();i++) {
            View button=ratios.getChildAt(i);
            button.setSelected(crop.mode()==i);
            button.setAlpha(crop.mode()==i?1f:.55f);
        }
    }

    private void save() {
        if(crop==null || crop.getWidth()==0 || draft==null || saving || !live.getAsBoolean()) return;
        int[] pixels=crop.pixels();
        File source=draft;
        saving=true;cancel.setEnabled(false);reset.setEnabled(false);save.setEnabled(false);
        save.setText(R.string.game_cover_saving);crop.setEnabled(false);
        for(int i=0;i<ratios.getChildCount();i++)ratios.getChildAt(i).setEnabled(false);
        int token=generation;
        worker.execute(()->{
            Bitmap full=null,cut=null;
            File output=null;
            boolean success=false;
            try {
                full=decode(source);
                cut=Bitmap.createBitmap(full,pixels[0],pixels[1],pixels[2]-pixels[0],pixels[3]-pixels[1]);
                output=File.createTempFile("cover-save-",".png",directory);
                write(cut,output);
                try(FileInputStream input=new FileInputStream(output)) {
                    new GameArtworkEditor(games,new GameArtworkStore(activity.getFilesDir())).replace(gameId,input);
                }
                success=true;
            } catch(IOException | RuntimeException | OutOfMemoryError ignored) { }
            finally {
                if(cut!=null && cut!=full)cut.recycle();
                if(full!=null)full.recycle();
                if(output!=null)output.delete();
                source.delete();
            }
            boolean saved=success;
            activity.runOnUiThread(()->{
                if(closed || generation!=token)return;
                saving=false;
                dismiss();
                toast(saved?R.string.game_cover_saved:R.string.game_cover_save_failed);
            });
        });
    }

    boolean isEditing() { return overlay != null; }

    boolean back() {
        if(overlay==null)return false;
        if(!saving)cancel();
        return true;
    }

    void taskEnded() { if(!saving)cancel(); }

    private void cancel() {
        if(saving)return;
        ++generation;
        if(capture!=null)capture.cancel(false);
        if(draft!=null)draft.delete();
        dismiss();
    }

    private void fail(int message) { cancel(); toast(message); }

    private void dismiss() {
        if(overlay!=null)root.removeView(overlay);
        overlay=null;crop=null;draft=null;
        if(!closed && display!=null)display.requestFocus();
        if(image!=null){image.recycle();image=null;}
        updateEntry();
    }

    void saveState(Bundle state) {
        if(draft==null || crop==null || saving)return;
        Bundle saved=new Bundle();
        saved.putString("task",taskId);saved.putString("game",gameId);saved.putString("file",draft.getName());
        saved.putInt("mode",crop.mode());saved.putFloatArray("selection",crop.selection());
        state.putBundle(STATE,saved);
    }

    void close(boolean changingConfigurations) {
        closed=true;++generation;
        boolean preserveDraft=changingConfigurations && crop!=null && draft!=null && !saving;
        if(capture!=null)capture.cancel(false);
        if(draft!=null && !preserveDraft && !saving)draft.delete();
        dismiss();
        worker.shutdown(); // An explicitly started save must commit or roll back even after destroy.
    }

    private boolean current(int token) { return !closed && generation==token && overlay!=null && live.getAsBoolean(); }
    private void toast(int text) { if(!closed)Toast.makeText(activity,text,Toast.LENGTH_LONG).show(); }
    private int dp(int value) { return Math.round(value*activity.getResources().getDisplayMetrics().density); }

    private static void write(Bitmap bitmap,File file) throws IOException {
        File parent=file.getParentFile();
        if(!parent.isDirectory() && !parent.mkdirs())throw new IOException("cover_cache_unavailable");
        try(FileOutputStream output=new FileOutputStream(file)) {
            if(!bitmap.compress(Bitmap.CompressFormat.PNG,100,output))throw new IOException("cover_encode_failed");
        }
    }

    private static Bitmap decode(File source) throws IOException {
        if(source.length()>GameArtworkStore.MAX_SOURCE_BYTES)throw new IOException("cover_too_large");
        BitmapFactory.Options bounds=new BitmapFactory.Options();bounds.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(source.getAbsolutePath(),bounds);
        if(bounds.outWidth<1 || bounds.outHeight<1 || bounds.outWidth>1600 || bounds.outHeight>1600)
            throw new IOException("cover_dimensions_invalid");
        Bitmap image=BitmapFactory.decodeFile(source.getAbsolutePath());
        if(image==null)throw new IOException("cover_decode_failed");
        return image;
    }
}
