package com.itsaky.androidide.inflater.drawable;

import android.content.Context;
import android.graphics.drawable.Drawable;
import com.termux.ide.designer.drawables.LiteralDrawableValues;
import java.io.IOException;
import org.xmlpull.v1.XmlPullParser;

/** Explicit access to upstream constructors; resource lookup is scoped to this parse. */
public final class CompositePluginEntry {
    public static Drawable parse(Context context,XmlPullParser parser,LiteralDrawableValues.Lookup lookup)throws Exception {
        IDrawableParser source;
        switch(parser.getName()){
            case "selector":source=new StateListParser(parser,parser.getDepth());break;
            case "layer-list":source=new LayerListParser(parser,parser.getDepth());break;
            case "clip":source=new ClipDrawableParser(parser,parser.getDepth());break;
            case "scale":source=new ScaleDrawableParser(parser,parser.getDepth());break;
            case "inset":source=new InsetDrawableParser(parser,parser.getDepth());break;
            default:throw new IOException("Unsupported composite drawable");
        }
        source.useLookup(lookup);return source.parse(context);
    }
    private CompositePluginEntry(){ }
}
