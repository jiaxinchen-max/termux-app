package com.termux.ui.activity;

import android.content.Context;
import android.view.Gravity;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import com.termux.ui.R;
import com.termux.ui.ide.agent.*;

/** The Settings-only entry point for connection CRUD and global activation. */
final class IdeAgentConnectionsDialog {
    static AlertDialog show(Context context,Runnable changed){
        LinearLayout rows=new LinearLayout(context);rows.setOrientation(LinearLayout.VERTICAL);rows.setPadding(16,8,16,8);rows.setId(R.id.ui_agent_connections);
        ScrollView scroll=new ScrollView(context);scroll.addView(rows);
        AlertDialog dialog=new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque()
            .setTitle(R.string.ui_agent_connections).setView(scroll).setPositiveButton(R.string.ui_agent_add_connection,null).setNegativeButton(android.R.string.ok,null).create();
        Runnable[] refresh=new Runnable[1];
        refresh[0]=()->{try{
            IdeAgentConnections config=IdeAgentConnections.load(context);rows.removeAllViews();
            if(config.entries.isEmpty()){TextView empty=new TextView(context);empty.setText(R.string.ui_agent_connections_empty);rows.addView(empty);}
            for(IdeAgentConnections.Entry entry:config.entries){
                LinearLayout row=new LinearLayout(context);row.setGravity(Gravity.CENTER_VERTICAL);
                RadioButton active=new RadioButton(context);active.setText(entry.name+"\n"+entry.settings.model);active.setTextSize(13);active.setChecked(entry.id.equals(config.activeId));active.setContentDescription(context.getString(R.string.ui_agent_use_connection,entry.name));
                active.setOnClickListener(v->{if(entry.id.equals(config.activeId))return;
                    new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque().setTitle(R.string.ui_agent_switch_connection).setMessage(context.getString(R.string.ui_agent_switch_notice,entry.name))
                        .setPositiveButton(android.R.string.ok,(d,w)->{try{IdeAgentConnections.select(context,entry.id);}catch(Exception e){error(context,e);}refresh[0].run();})
                        .setNegativeButton(android.R.string.cancel,(d,w)->refresh[0].run()).setOnCancelListener(d->refresh[0].run()).show();
                });row.addView(active,new LinearLayout.LayoutParams(0,-2,1));
                ImageButton edit=button(context,R.drawable.local_games_ic_edit,R.string.ui_agent_edit_connection);edit.setOnClickListener(v->IdeAgentSettingsDialog.edit(context,entry,refresh[0]));row.addView(edit);
                ImageButton remove=button(context,R.drawable.local_games_ic_delete,R.string.ui_agent_delete_connection);remove.setOnClickListener(v->new FrostedDialogBuilder(context,R.style.ThemeOverlay_TermuxLocalGames_Dialog).opaque().setTitle(R.string.ui_agent_delete_connection).setMessage(context.getString(R.string.ui_agent_delete_notice,entry.name))
                    .setPositiveButton(android.R.string.ok,(d,w)->{try{IdeAgentConnections.remove(context,entry.id);}catch(Exception e){error(context,e);}refresh[0].run();}).setNegativeButton(android.R.string.cancel,null).show());row.addView(remove);
                rows.addView(row);
            }
        }catch(Exception error){error(context,error);}};
        dialog.show();dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->IdeAgentSettingsDialog.edit(context,null,refresh[0]));dialog.setOnDismissListener(d->changed.run());refresh[0].run();return dialog;
    }
    private static ImageButton button(Context context,int icon,int label){ImageButton button=new ImageButton(context);button.setImageResource(icon);button.setImageTintList(android.content.res.ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(context,R.color.local_games_on_surface)));button.setBackgroundColor(android.graphics.Color.TRANSPARENT);button.setContentDescription(context.getString(label));androidx.appcompat.widget.TooltipCompat.setTooltipText(button,button.getContentDescription());int size=Math.round(40*context.getResources().getDisplayMetrics().density);button.setLayoutParams(new LinearLayout.LayoutParams(size,size));return button;}
    private static void error(Context context,Exception error){Toast.makeText(context,String.valueOf(error.getMessage()),Toast.LENGTH_LONG).show();}
}
