package com.termux.ui.activity;

import android.os.Bundle;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

/** Compatibility entry; all presentation and request handling belongs to the IDE workspace. */
public final class IdeLinuxRunActivity extends AppCompatActivity {
    @Override protected void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        Bundle request=state==null?null:state.getBundle("ide.linux.run.request");
        if(request==null&&getIntent()!=null)request=getIntent().getExtras();
        if(request!=null&&request.getString("project")!=null&&request.getString("request")!=null
                &&request.getString("request").matches("[0-9a-f-]{36}"))
            startActivity(IdeWorkspaceActivity.open(this, request.getString("project"))
                .putExtra(IdeActivity.EXTRA_EMBEDDED_RUN, request));
        finish();
    }
}
