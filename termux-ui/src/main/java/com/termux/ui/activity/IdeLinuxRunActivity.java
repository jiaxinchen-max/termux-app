package com.termux.ui.activity;

import android.content.Intent;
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
            startActivity(new Intent(this,IdeActivity.class).putExtra("ide.embedded.run",request)
                .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
        finish();
    }
}
