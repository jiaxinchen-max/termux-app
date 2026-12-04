package com.termux.ui.ide;

import android.content.*;
import android.net.Uri;
import androidx.core.content.FileProvider;
import java.io.*;

/** AndroidIDE OpenWithAction adaptation: only explicitly selected saved project files. */
public final class IdeOpenWith {
    private IdeOpenWith() {}
    public static File checked(IdeWorkspace workspace,File project,File input)throws IOException {
        File root=workspace.checked(project),file=workspace.checked(input);
        if(!root.isDirectory()||!root.getParentFile().equals(workspace.root))throw new IOException("Not a project");
        if(!file.getPath().startsWith(root.getPath()+File.separator)||!file.isFile()||!file.canRead())throw new IOException("Not a readable project file");
        return file;
    }
    public static Intent chooser(Context context,IdeWorkspace workspace,File project,File file,CharSequence title)throws IOException {
        File selected=checked(workspace,project,file);
        Uri uri=FileProvider.getUriForFile(context,context.getPackageName()+".ide-open",selected);
        Intent view=new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        view.setClipData(ClipData.newRawUri(selected.getName(),uri));
        Intent chooser=Intent.createChooser(view,title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        chooser.setClipData(view.getClipData());return chooser;
    }
}
